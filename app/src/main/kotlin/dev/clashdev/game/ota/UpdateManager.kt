package dev.clashdev.game.ota

import android.content.Context
import dev.clashdev.game.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

/**
 * Coordinates background/manual Ed25519 manifest checks, atomic bundle staging (for next cold boot),
 * and flavor-appropriate app updates (SPEC §15.2, §27.2–27.3, §29.2, §30.6).
 */
class UpdateManager internal constructor(
    private val filesDir: File,
    private val manifestUrl: String,
    private val publicKeyB64: String,
    private val currentAppVersionCode: Int,
    private val supportedSchemaVersion: Int,
    private val supportedEngineVersion: Int,
    private val supportsInAppApkInstall: Boolean,
    private val installApkAction: suspend (AvailableAppUpdate) -> ApkInstallResult,
    private val bytesFetcher: ((String, Int) -> ByteArray?)? = null,
    private val bundleDownloader: BundleInstaller.FileDownloader? = null,
) {
    constructor(
        context: Context,
        filesDir: File = context.filesDir,
        manifestUrl: String = BuildConfig.OTA_MANIFEST_URL,
        publicKeyB64: String = BuildConfig.OTA_PUBLIC_KEY_B64,
        currentAppVersionCode: Int = BuildConfig.VERSION_CODE,
        supportedSchemaVersion: Int = BuildConfig.SUPPORTED_SCHEMA_VERSION,
        supportedEngineVersion: Int = BuildConfig.SUPPORTED_ENGINE_VERSION,
        apkInstaller: ApkInstaller = ApkInstaller(context.applicationContext),
    ) : this(
        filesDir = filesDir,
        manifestUrl = manifestUrl,
        publicKeyB64 = publicKeyB64,
        currentAppVersionCode = currentAppVersionCode,
        supportedSchemaVersion = supportedSchemaVersion,
        supportedEngineVersion = supportedEngineVersion,
        supportsInAppApkInstall = apkInstaller.supportsInAppApkInstall,
        installApkAction = { apkInstaller.installOrOpenStore(it) },
    )

    private val _availableAppUpdate = MutableStateFlow<AvailableAppUpdate?>(null)
    val availableAppUpdate: StateFlow<AvailableAppUpdate?> = _availableAppUpdate.asStateFlow()

    private val _status = MutableStateFlow<OtaStatus>(OtaStatus.Idle)
    val status: StateFlow<OtaStatus> = _status.asStateFlow()

    private val checkInFlight = AtomicBoolean(false)
    @Volatile
    private var stagedPatchVersion: Int = -1
    @Volatile
    private var failedAutoPatch: Int = -1

    suspend fun checkForUpdates(currentPatchVersion: Int, manual: Boolean) {
        if (!checkInFlight.compareAndSet(false, true)) {
            return
        }
        try {
            if (manual) {
                _status.value = OtaStatus.Checking
            }
            withContext(Dispatchers.IO) {
                val manifestBytes = if (bytesFetcher != null) {
                    bytesFetcher.invoke(manifestUrl, MAX_MANIFEST_BYTES)
                } else {
                    fetchBytesHttps(manifestUrl, MAX_MANIFEST_BYTES)
                }
                val sigBytes = if (bytesFetcher != null) {
                    bytesFetcher.invoke("$manifestUrl.sig", MAX_SIG_BYTES)
                } else {
                    fetchBytesHttps("$manifestUrl.sig", MAX_SIG_BYTES)
                }
                if (manifestBytes == null || sigBytes == null) {
                    if (manual) {
                        _status.value = OtaStatus.OfflineOrUnavailable
                    }
                    return@withContext
                }

                val sigB64 = String(sigBytes, StandardCharsets.UTF_8).trim()
                val verifyResult = ManifestVerifier.verifyAndParse(
                    manifestBytes = manifestBytes,
                    signatureB64 = sigB64,
                    publicKeyB64 = publicKeyB64,
                    supportedSchemaVersion = supportedSchemaVersion,
                    currentAppVersionCode = currentAppVersionCode,
                    supportedEngineVersion = supportedEngineVersion,
                )
                if (verifyResult !is ManifestVerifyResult.Accepted) {
                    if (manual) {
                        _status.value = OtaStatus.OfflineOrUnavailable
                    }
                    return@withContext
                }

                val manifest = verifyResult.manifest
                var foundAnyUpdate = false
                if (manifest.appVersionCode > currentAppVersionCode) {
                    val hasInstallTarget = !supportsInAppApkInstall ||
                        (!manifest.apkUrl.isNullOrBlank() && !manifest.apkSha256.isNullOrBlank())
                    if (hasInstallTarget) {
                        _availableAppUpdate.value = AvailableAppUpdate(
                            versionCode = manifest.appVersionCode,
                            versionName = manifest.appVersionName,
                            apkUrl = manifest.apkUrl,
                            apkSha256 = manifest.apkSha256,
                            supportsInAppInstall = supportsInAppApkInstall,
                        )
                        foundAnyUpdate = true
                    }
                }

                if (manifest.dataPatchVersion > currentPatchVersion) {
                    if (stagedPatchVersion >= manifest.dataPatchVersion &&
                        stagedPatchVersion > currentPatchVersion
                    ) {
                        _status.value = OtaStatus.BundleReadyNextRestart(stagedPatchVersion)
                        return@withContext
                    }
                    if (manual || manifest.dataPatchVersion != failedAutoPatch) {
                        val dlcCacheDir = File(filesDir, "dlc_cache")
                        val installer = if (bundleDownloader != null) {
                            BundleInstaller(dlcCacheDir, bundleDownloader)
                        } else {
                            BundleInstaller(dlcCacheDir)
                        }
                        val installResult = installer.installBundle(
                            manifestBytes = manifestBytes,
                            signatureB64 = sigB64,
                            manifest = manifest,
                            manifestBaseUrl = manifestUrl,
                        )
                        when (installResult) {
                            is BundleInstallResult.Success -> {
                                stagedPatchVersion = installResult.patchVersion
                                failedAutoPatch = -1
                                _status.value = OtaStatus.BundleReadyNextRestart(installResult.patchVersion)
                                return@withContext
                            }
                            is BundleInstallResult.Failure -> {
                                if (manual) {
                                    _status.value = OtaStatus.InstallError(installResult.reason)
                                    return@withContext
                                }
                                failedAutoPatch = manifest.dataPatchVersion
                            }
                        }
                    }
                }

                if (manual) {
                    _status.value = when {
                        stagedPatchVersion > currentPatchVersion ->
                            OtaStatus.BundleReadyNextRestart(stagedPatchVersion)
                        foundAnyUpdate -> OtaStatus.Idle
                        else -> OtaStatus.UpToDate
                    }
                }
            }
        } finally {
            checkInFlight.set(false)
        }
    }

    suspend fun startAppUpdate() {
        val update = _availableAppUpdate.value ?: return
        _status.value = OtaStatus.DownloadingApk
        val result = withContext(Dispatchers.IO) {
            installApkAction(update)
        }
        when (result) {
            ApkInstallResult.Launched -> {
                _availableAppUpdate.value = null
                _status.value = OtaStatus.Idle
            }
            is ApkInstallResult.Failed -> {
                _status.value = OtaStatus.InstallError(result.reason)
            }
        }
    }

    fun dismissAppUpdate() {
        _availableAppUpdate.value = null
        if (_status.value is OtaStatus.InstallError) {
            _status.value = OtaStatus.Idle
        }
    }

    private fun fetchBytesHttps(url: String, maxBytes: Int): ByteArray? {
        var currentUrl = url
        for (hop in 0..MAX_HTTPS_REDIRECTS) {
            if (!currentUrl.startsWith("https://")) return null
            val conn = try {
                (URL(currentUrl).openConnection() as? HttpsURLConnection)
            } catch (_: Exception) {
                null
            } ?: return null

            var redirectTarget: String? = null
            try {
                conn.connectTimeout = MANIFEST_TIMEOUT_MS
                conn.readTimeout = MANIFEST_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.connect()
                val code = conn.responseCode
                if (code in listOf(
                        HttpURLConnection.HTTP_MOVED_PERM,
                        HttpURLConnection.HTTP_MOVED_TEMP,
                        307,
                        308,
                    )
                ) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    redirectTarget = URI(currentUrl).resolve(loc).toString()
                } else if (code == HttpURLConnection.HTTP_OK) {
                    conn.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(2048)
                        var total = 0
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) return null
                            out.write(buf, 0, n)
                        }
                        return out.toByteArray()
                    }
                } else {
                    return null
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn.disconnect()
            }
            currentUrl = redirectTarget
        }
        return null
    }

    private companion object {
        const val MANIFEST_TIMEOUT_MS = 3_000
        const val MAX_MANIFEST_BYTES = 65_536
        const val MAX_SIG_BYTES = 512
        const val MAX_HTTPS_REDIRECTS = 5
    }
}
