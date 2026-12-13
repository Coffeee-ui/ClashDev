package dev.clashdev.game.ota

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * GitHub sideload APK installer: downloads APK over HTTPS, checks SHA-256, and launches
 * Android's package installer via FileProvider (SPEC §15.2 rule 3, §16.3, §27.3).
 */
class ApkInstaller(private val context: Context) {
    val supportsInAppApkInstall: Boolean = true

    fun installOrOpenStore(update: AvailableAppUpdate): ApkInstallResult {
        val url = update.apkUrl
        val expectedSha = update.apkSha256
        if (url.isNullOrBlank() || expectedSha.isNullOrBlank()) {
            return ApkInstallResult.Failed("Missing APK URL or SHA-256")
        }

        val updatesDir = File(context.filesDir, "updates")
        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return ApkInstallResult.Failed("Cannot create updates directory")
        }
        val tmpApk = File(updatesDir, "clashdev-update.apk.tmp")
        val finalApk = File(updatesDir, "clashdev-update.apk")
        tmpApk.delete()

        val downloaded = BundleInstaller.Companion.HttpsFileDownloader.downloadToFile(
            url = url,
            destFile = tmpApk,
            maxBytes = MAX_APK_BYTES,
        )
        if (!downloaded || !tmpApk.exists()) {
            tmpApk.delete()
            return ApkInstallResult.Failed("APK download failed")
        }

        val actualSha = try {
            ManifestVerifier.sha256Hex(tmpApk)
        } catch (_: Exception) {
            ""
        }
        if (!actualSha.equals(expectedSha, ignoreCase = true)) {
            tmpApk.delete()
            return ApkInstallResult.Failed("APK SHA-256 verification failed")
        }

        if (finalApk.exists()) {
            finalApk.delete()
        }
        if (!tmpApk.renameTo(finalApk)) {
            tmpApk.delete()
            return ApkInstallResult.Failed("Failed finalizing downloaded APK")
        }

        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                finalApk,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ApkInstallResult.Launched
        } catch (e: Exception) {
            ApkInstallResult.Failed(e.message ?: "Unable to launch package installer")
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 128L * 1024L * 1024L
    }
}
