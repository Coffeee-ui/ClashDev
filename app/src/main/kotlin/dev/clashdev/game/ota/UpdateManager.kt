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
class UpdateManager(
    context: Context,
    private val filesDir: File = context.filesDir,
    private val manifestUrl: String = BuildConfig.OTA_MANIFEST_URL,
    private val publicKeyB64: String = BuildConfig.OTA_PUBLIC_KEY_B64,
    private val currentAppVersionCode: Int = BuildConfig.VERSION_CODE,
    private val supportedSchemaVersion: Int = BuildConfig.SUPPORTED_SCHEMA_VERSION,
    private val supportedEngineVersion: Int = BuildConfig.SUPPORTED_ENGINE_VERSION,
    private val apkInstaller: ApkInstaller = ApkInstaller(context.applicationContext),
) {
    private val _availableAppUpdate = MutableStateFlow<AvailableAppUpdate?>(null)
    val availableAppUpdate: StateFlow<AvailableAppUpdate?> = _availableAppUpdate.asStateFlow()

    private val _status = MutableStateFlow<OtaStatus>(OtaStatus.Idle)
    val status: StateFlow<OtaStatus> = _status.asStateFlow()

    private val checkInFlight = AtomicBoolean(false)
    @Volatile
    private var lastAttemptedPatch: Int = -1

    suspend fun checkForUpdates(currentPatchVersion: Int, manual: Boolean) {
        if (!checkInFlight.compareAndSet(false, true)) {
            return
        }
        try {
            if (manual) {
                _status.value = OtaStatus.Checking
            }
            withContext(Dispatchers.IO) {
                val manifestBytes = fetchBytesHttps(manifestUrl, MAX_MANIFEST_BYTES)
                val sigBytes = fetchBytesHttps("$manifestUrl.sig", MAX_SIG_BYTES)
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
                    val hasInstallTarget = !apkInstaller.supportsInAppApkInstall ||
                        (!manifest.apkUrl.isNullOrBlank() && !manifest.apkSha256.isNullOrBlank())
                    if (hasInstallTarget) {
                        _availableAppUpdate.value = AvailableAppUpdate(
                            versionCode = manifest.appVersionCode,
                            versionName = manifest.appVersionName,
                            apkUrl = manifest.apkUrl,
                            apkSha256 = manifest.apkSha256,
                            supportsInAppInstall = apkInstaller.supportsInAppApkInstall,
                        )
                        foundAnyUpdate = true
                    }
                }

                if (manifest.dataPatchVersion > currentPatchVersion &&
                    manifest.dataPatchVersion > lastAttemptedPatch
                ) {
                    lastAttemptedPatch = manifest.dataPatchVersion
                    val dlcCacheDir = File(filesDir, "dlc_cache")
                    val installResult = BundleInstaller(dlcCacheDir).installBundle(
                        manifestBytes = manifestBytes,
                        signatureB64 = sigB64,
                        manifest = manifest,
                        manifestBaseUrl = manifestUrl,
                    )
                    if (installResult is BundleInstallResult.Success) {
                        _status.value = OtaStatus.BundleReadyNextRestart(installResult.patchVersion)
                        return@withContext
                    }
                }

                if (manual) {
                    _status.value = if (foundAnyUpdate) OtaStatus.Idle else OtaStatus.UpToDate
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
            apkInstaller.installOrOpenStore(update)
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
