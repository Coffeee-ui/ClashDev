package dev.clashdev.game.ota

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/**
 * Google Play distribution updater: redirects to the Play Store listing without declaring
 * REQUEST_INSTALL_PACKAGES or downloading APKs (SPEC §16.3, AGENTS.md §7.6).
 */
class ApkInstaller(private val context: Context) {
    val supportsInAppApkInstall: Boolean = false

    fun installOrOpenStore(update: AvailableAppUpdate): ApkInstallResult {
        val pkg = context.packageName
        val marketIntent = Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(marketIntent)
            ApkInstallResult.Launched
        } catch (_: ActivityNotFoundException) {
            try {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    "https://play.google.com/store/apps/details?id=$pkg".toUri(),
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
                ApkInstallResult.Launched
            } catch (e: Exception) {
                ApkInstallResult.Failed(e.message ?: "Cannot open store listing for v${update.versionName}")
            }
        } catch (e: Exception) {
            ApkInstallResult.Failed(e.message ?: "Cannot open store listing for v${update.versionName}")
        }
    }
}
