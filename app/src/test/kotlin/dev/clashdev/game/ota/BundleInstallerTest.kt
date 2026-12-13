package dev.clashdev.game.ota

import com.google.crypto.tink.subtle.Ed25519Sign
import dev.clashdev.game.data.ConfigRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BundleInstallerTest {

    @TempDir
    lateinit var tempDir: Path

    private fun minimalConfigJson(patchVersion: Int, schemaVersion: Int = 1): ByteArray =
        """
        {
          "schema_version": $schemaVersion,
          "data_patch_version": $patchVersion,
          "version": "1.1.$patchVersion",
          "engine_min_version": 1
        }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    private fun minimalCampaignJson(patchVersion: Int, schemaVersion: Int = 1): ByteArray =
        """
        {
          "schema_version": $schemaVersion,
          "data_patch_version": $patchVersion,
          "levels": []
        }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

    private fun createZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun createSymlinkZipBytes(entryName: String, linkTarget: String): ByteArray {
        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
        val dataBytes = linkTarget.toByteArray(StandardCharsets.UTF_8)
        val crc = CRC32().apply { update(dataBytes) }.value.toInt()
        val baos = ByteArrayOutputStream()

        fun writeShortLe(v: Int) {
            baos.write(v and 0xFF)
            baos.write((v ushr 8) and 0xFF)
        }
        fun writeIntLe(v: Int) {
            val bb = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v)
            baos.write(bb.array())
        }

        // Local file header
        writeIntLe(0x04034B50)
        writeShortLe(20) // version needed
        writeShortLe(0)  // flags
        writeShortLe(0)  // stored
        writeShortLe(0)  // time
        writeShortLe(0)  // date
        writeIntLe(crc)
        writeIntLe(dataBytes.size)
        writeIntLe(dataBytes.size)
        writeShortLe(nameBytes.size)
        writeShortLe(0) // extra len
        baos.write(nameBytes)
        baos.write(dataBytes)

        val cdOffset = baos.size()
        // Central directory header with POSIX symlink mode 0120777 in upper 16 bits
        writeIntLe(0x02014B50)
        writeShortLe((3 shl 8) or 20) // version made by: Unix (3)
        writeShortLe(20)
        writeShortLe(0)
        writeShortLe(0)
        writeShortLe(0)
        writeShortLe(0)
        writeIntLe(crc)
        writeIntLe(dataBytes.size)
        writeIntLe(dataBytes.size)
        writeShortLe(nameBytes.size)
        writeShortLe(0)
        writeShortLe(0)
        writeShortLe(0)
        writeShortLe(0)
        writeIntLe((0xA1FF shl 16)) // POSIX S_IFLNK (0120000 = 0xA000) | 0777
        writeIntLe(0) // local header offset
        baos.write(nameBytes)

        val cdSize = baos.size() - cdOffset
        // End of central directory
        writeIntLe(0x06054B50)
        writeShortLe(0)
        writeShortLe(0)
        writeShortLe(1)
        writeShortLe(1)
        writeIntLe(cdSize)
        writeIntLe(cdOffset)
        writeShortLe(0)

        return baos.toByteArray()
    }

    private fun buildSignedManifest(
        kp: Ed25519Sign.KeyPair,
        patchVersion: Int,
        configBytes: ByteArray,
        campaignBytes: ByteArray,
        packEntries: Map<String, ByteArray> = emptyMap(),
        overrideConfigHash: String? = null,
    ): Pair<ByteArray, String> {
        val cfgHash = overrideConfigHash ?: ManifestVerifier.sha256Hex(configBytes)
        val campHash = ManifestVerifier.sha256Hex(campaignBytes)
        val packsJson = packEntries.entries.joinToString(",") { (path, bytes) ->
            """{"path":"$path","sha256":"${ManifestVerifier.sha256Hex(bytes)}"}"""
        }
        val manifestBytes = """
            {
              "manifest_version": 1,
              "app_version_code": 1,
              "app_version_name": "1.0.0",
              "min_app_version_code": 1,
              "schema_version": 1,
              "data_patch_version": $patchVersion,
              "engine_version": 1,
              "data_files": [
                {"path": "configs/game_config.json", "sha256": "$cfgHash"},
                {"path": "configs/campaign_levels.json", "sha256": "$campHash"}
              ],
              "asset_packs": [$packsJson]
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val sigB64 = Base64.getEncoder().encodeToString(Ed25519Sign(kp.privateKey).sign(manifestBytes))
        return manifestBytes to sigB64
    }

    @Test
    fun `atomic staging and swap installs configs, unpacks asset zip, and cleans staging`() {
        val dlcCache = tempDir.resolve("dlc_cache").toFile()
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)

        val cfgBytes = minimalConfigJson(patchVersion = 2)
        val campBytes = minimalCampaignJson(patchVersion = 2)
        val spriteBytes = byteArrayOf(1, 2, 3, 4)
        val packZip = createZipBytes(mapOf("assets/sprites/1_1.png" to spriteBytes))

        val (manifestBytes, sigB64) = buildSignedManifest(
            kp = kp,
            patchVersion = 2,
            configBytes = cfgBytes,
            campaignBytes = campBytes,
            packEntries = mapOf("asset_packs/pack_v2.zip" to packZip),
        )
        val manifest = (ManifestVerifier.verifyAndParse(manifestBytes, sigB64, pubB64, 1, 1) as ManifestVerifyResult.Accepted).manifest

        val filesByUrl = mapOf(
            "https://example.com/ota/configs/game_config.json" to cfgBytes,
            "https://example.com/ota/configs/campaign_levels.json" to campBytes,
            "https://example.com/ota/asset_packs/pack_v2.zip" to packZip,
        )
        val installer = BundleInstaller(dlcCache) { url, destFile, _ ->
            val data = filesByUrl[url] ?: return@BundleInstaller false
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(data)
            true
        }

        val res = installer.installBundle(
            manifestBytes = manifestBytes,
            signatureB64 = sigB64,
            manifest = manifest,
            manifestBaseUrl = "https://example.com/ota/manifest.json",
        )

        assertTrue(res is BundleInstallResult.Success)
        assertEquals(2, (res as BundleInstallResult.Success).patchVersion)
        assertTrue(File(dlcCache, "current/manifest.json").exists())
        assertTrue(File(dlcCache, "current/configs/game_config.json").exists())
        assertTrue(File(dlcCache, "current/unpacked/assets/sprites/1_1.png").exists())
        assertFalse(File(dlcCache, "staging/2").exists())

        val resolved = ConfigRepository.resolveBundle(
            dlcCacheDir = dlcCache,
            bundledConfigJson = String(minimalConfigJson(patchVersion = 0), StandardCharsets.UTF_8),
            bundledCampaignJson = String(minimalCampaignJson(patchVersion = 0), StandardCharsets.UTF_8),
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertTrue(resolved.fromCache)
        assertEquals(2, resolved.patchVersion)
        assertNotNull(ConfigRepository.findSpriteOverrideInDir(resolved.spriteOverridesDir, 1, 1))
    }

    @Test
    fun `sha256 mismatch leaves existing current bundle untouched`() {
        val dlcCache = tempDir.resolve("dlc_cache").toFile()
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)

        // First install valid patch 1
        val cfg1 = minimalConfigJson(patchVersion = 1)
        val camp1 = minimalCampaignJson(patchVersion = 1)
        val (m1Bytes, sig1) = buildSignedManifest(kp, 1, cfg1, camp1)
        val m1 = (ManifestVerifier.verifyAndParse(m1Bytes, sig1, pubB64, 1, 1) as ManifestVerifyResult.Accepted).manifest
        val installer1 = BundleInstaller(dlcCache) { url, dest, _ ->
            dest.parentFile?.mkdirs()
            dest.writeBytes(if (url.endsWith("game_config.json")) cfg1 else camp1)
            true
        }
        assertTrue(installer1.installBundle(m1Bytes, sig1, m1, "https://example.com/manifest.json") is BundleInstallResult.Success)

        // Now attempt patch 2 where downloaded game_config.json fails sha256
        val cfg2 = minimalConfigJson(patchVersion = 2)
        val camp2 = minimalCampaignJson(patchVersion = 2)
        val (m2Bytes, sig2) = buildSignedManifest(kp, 2, cfg2, camp2, overrideConfigHash = "0".repeat(64))
        val m2 = (ManifestVerifier.verifyAndParse(m2Bytes, sig2, pubB64, 1, 1) as ManifestVerifyResult.Accepted).manifest
        val installer2 = BundleInstaller(dlcCache) { url, dest, _ ->
            dest.parentFile?.mkdirs()
            dest.writeBytes(if (url.endsWith("game_config.json")) cfg2 else camp2)
            true
        }
        val res2 = installer2.installBundle(m2Bytes, sig2, m2, "https://example.com/manifest.json")
        assertTrue(res2 is BundleInstallResult.Failure)

        val resolved = ConfigRepository.resolveBundle(
            dlcCacheDir = dlcCache,
            bundledConfigJson = String(minimalConfigJson(patchVersion = 0), StandardCharsets.UTF_8),
            bundledCampaignJson = String(minimalCampaignJson(patchVersion = 0), StandardCharsets.UTF_8),
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertTrue(resolved.fromCache)
        assertEquals(1, resolved.patchVersion)
    }

    @Test
    fun `corrupt cache or lower patch version falls back completely to bundled assets`() {
        val dlcCache = tempDir.resolve("dlc_cache").toFile()
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)

        val cfg2 = minimalConfigJson(patchVersion = 2)
        val camp2 = minimalCampaignJson(patchVersion = 2)
        val (m2Bytes, sig2) = buildSignedManifest(kp, 2, cfg2, camp2)
        val m2 = (ManifestVerifier.verifyAndParse(m2Bytes, sig2, pubB64, 1, 1) as ManifestVerifyResult.Accepted).manifest
        val installer = BundleInstaller(dlcCache) { url, dest, _ ->
            dest.parentFile?.mkdirs()
            dest.writeBytes(if (url.endsWith("game_config.json")) cfg2 else camp2)
            true
        }
        assertTrue(installer.installBundle(m2Bytes, sig2, m2, "https://example.com/manifest.json") is BundleInstallResult.Success)

        // Tamper cached campaign_levels.json after install -> whole bundle must be ignored
        File(dlcCache, "current/configs/campaign_levels.json").appendText(" ")
        val bundledCfg = String(minimalConfigJson(patchVersion = 0), StandardCharsets.UTF_8)
        val bundledCamp = String(minimalCampaignJson(patchVersion = 0), StandardCharsets.UTF_8)
        val fallbackOnTamper = ConfigRepository.resolveBundle(
            dlcCacheDir = dlcCache,
            bundledConfigJson = bundledCfg,
            bundledCampaignJson = bundledCamp,
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertFalse(fallbackOnTamper.fromCache)
        assertEquals(0, fallbackOnTamper.patchVersion)
        assertEquals(bundledCfg, fallbackOnTamper.configJson)
        assertNull(fallbackOnTamper.spriteOverridesDir)

        // Also if bundled assets already have patchVersion >= cache patchVersion, use bundled assets
        File(dlcCache, "current/configs/campaign_levels.json").writeBytes(camp2)
        val bundledHigher = String(minimalConfigJson(patchVersion = 5), StandardCharsets.UTF_8)
        val fallbackOnNewerAsset = ConfigRepository.resolveBundle(
            dlcCacheDir = dlcCache,
            bundledConfigJson = bundledHigher,
            bundledCampaignJson = String(minimalCampaignJson(patchVersion = 5), StandardCharsets.UTF_8),
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertFalse(fallbackOnNewerAsset.fromCache)
        assertEquals(5, fallbackOnNewerAsset.patchVersion)
    }

    @Test
    fun `extractZipSafely rejects traversal, absolute paths, symlinks, and bombs over 64 MB`() {
        val target = tempDir.resolve("unpack_target").toFile()

        val traversalZip = tempDir.resolve("traversal.zip").toFile().apply {
            writeBytes(createZipBytes(mapOf("../evil.txt" to "bad".toByteArray())))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BundleInstaller.extractZipSafely(traversalZip, target)
        }

        val absZip = tempDir.resolve("abs.zip").toFile().apply {
            writeBytes(createZipBytes(mapOf("/abs/path.png" to "bad".toByteArray())))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BundleInstaller.extractZipSafely(absZip, target)
        }

        val symlinkZip = tempDir.resolve("symlink.zip").toFile().apply {
            writeBytes(createSymlinkZipBytes("assets/link.png", "../../secret"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BundleInstaller.extractZipSafely(symlinkZip, target)
        }

        val bombZip = tempDir.resolve("bomb.zip").toFile().apply {
            val oversized = ByteArray((BundleInstaller.MAX_UNPACKED_BYTES + 4096).toInt())
            writeBytes(createZipBytes(mapOf("assets/huge.bin" to oversized)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BundleInstaller.extractZipSafely(bombZip, target)
        }
    }
}
