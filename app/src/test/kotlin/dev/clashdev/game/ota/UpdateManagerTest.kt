package dev.clashdev.game.ota

import com.google.crypto.tink.subtle.Ed25519Sign
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

class UpdateManagerTest {

    @TempDir
    lateinit var tempDir: File

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun manualCheckRetriesAfterFailedAutoBundleInstall() = runBlocking {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)

        val gameConfigBytes = """{"schema_version":1}""".toByteArray(StandardCharsets.UTF_8)
        val campaignBytes = """{"levels":[]}""".toByteArray(StandardCharsets.UTF_8)
        val hashA = sha256Hex(gameConfigBytes)
        val hashB = sha256Hex(campaignBytes)

        val manifestJson = """
            {
              "manifest_version": 1,
              "app_version_code": 1,
              "app_version_name": "1.0.0",
              "min_app_version_code": 1,
              "schema_version": 1,
              "data_patch_version": 4,
              "engine_version": 1,
              "data_files": [
                {"path": "configs/game_config.json", "sha256": "$hashA"},
                {"path": "configs/campaign_levels.json", "sha256": "$hashB"}
              ],
              "asset_packs": []
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val sigBytes = Base64.getEncoder().encodeToString(Ed25519Sign(kp.privateKey).sign(manifestJson))
            .toByteArray(StandardCharsets.UTF_8)

        val manifestUrl = "https://example.invalid/clashdev/manifest.json"
        var allowDownloads = false

        val manager = UpdateManager(
            filesDir = tempDir,
            manifestUrl = manifestUrl,
            publicKeyB64 = pubB64,
            currentAppVersionCode = 1,
            supportedSchemaVersion = 1,
            supportedEngineVersion = 1,
            supportsInAppApkInstall = false,
            installApkAction = { ApkInstallResult.Launched },
            bytesFetcher = { url, _ ->
                when (url) {
                    manifestUrl -> manifestJson
                    "$manifestUrl.sig" -> sigBytes
                    else -> null
                }
            },
            bundleDownloader = BundleInstaller.FileDownloader { url, destFile, _ ->
                if (!allowDownloads) return@FileDownloader false
                when {
                    url.endsWith("configs/game_config.json") -> {
                        destFile.writeBytes(gameConfigBytes)
                        true
                    }
                    url.endsWith("configs/campaign_levels.json") -> {
                        destFile.writeBytes(campaignBytes)
                        true
                    }
                    else -> false
                }
            },
        )

        // 1. Background check fails transient bundle download -> remains Idle, does NOT permanently skip patch 4
        manager.checkForUpdates(currentPatchVersion = 0, manual = false)
        assertEquals(OtaStatus.Idle, manager.status.value)

        // 2. Restore downloads and run manual retry -> succeeds and stages patch 4 for next restart
        allowDownloads = true
        manager.checkForUpdates(currentPatchVersion = 0, manual = true)
        assertEquals(OtaStatus.BundleReadyNextRestart(4), manager.status.value)
        assertTrue(File(tempDir, "dlc_cache/current/configs/game_config.json").exists())

        // 3. Subsequent manual check does not clobber BundleReadyNextRestart with UpToDate
        manager.checkForUpdates(currentPatchVersion = 0, manual = true)
        assertEquals(OtaStatus.BundleReadyNextRestart(4), manager.status.value)
    }
}
