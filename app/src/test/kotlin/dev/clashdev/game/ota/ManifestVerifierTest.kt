package dev.clashdev.game.ota

import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class ManifestVerifierTest {

    private fun validManifestJson(
        schemaVersion: Int = 1,
        engineVersion: Int = 1,
        minAppVersionCode: Int = 1,
        dataPath: String = "configs/game_config.json",
    ): String {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val hashApk = "c".repeat(64)
        return """
            {
              "manifest_version": 1,
              "app_version_code": 2,
              "app_version_name": "1.1.0",
              "min_app_version_code": $minAppVersionCode,
              "schema_version": $schemaVersion,
              "data_patch_version": 4,
              "engine_version": $engineVersion,
              "apk_url": "https://github.com/clashdev-game/clashdev-cloud/releases/download/v1.1.0/app-release.apk",
              "apk_sha256": "$hashApk",
              "data_files": [
                {"path": "$dataPath", "sha256": "$hashA"},
                {"path": "configs/campaign_levels.json", "sha256": "$hashB"}
              ],
              "asset_packs": []
            }
        """.trimIndent()
    }

    private fun signBytes(privateKey: ByteArray, data: ByteArray): String =
        Base64.getEncoder().encodeToString(Ed25519Sign(privateKey).sign(data))

    @Test
    fun `valid signed SPEC 27_2 manifest passes verification`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        val manifestBytes = validManifestJson().toByteArray(StandardCharsets.UTF_8)
        val sigB64 = signBytes(kp.privateKey, manifestBytes)

        val result = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = sigB64,
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
            supportedEngineVersion = 1,
        )

        assertTrue(result is ManifestVerifyResult.Accepted)
        val manifest = (result as ManifestVerifyResult.Accepted).manifest
        assertEquals(2, manifest.appVersionCode)
        assertEquals("1.1.0", manifest.appVersionName)
        assertEquals(4, manifest.dataPatchVersion)
        assertEquals(2, manifest.dataFiles.size)
    }

    @Test
    fun `tampered manifest byte is rejected with InvalidSignature`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        val original = validManifestJson().toByteArray(StandardCharsets.UTF_8)
        val sigB64 = signBytes(kp.privateKey, original)

        val tampered = original.copyOf()
        val idx = tampered.indexOf('4'.code.toByte())
        tampered[idx] = '5'.code.toByte()

        val result = ManifestVerifier.verifyAndParse(
            manifestBytes = tampered,
            signatureB64 = sigB64,
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )

        assertTrue(result is ManifestVerifyResult.InvalidSignature)
    }

    @Test
    fun `corrupted or wrong-length signature is rejected with InvalidSignature`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        val manifestBytes = validManifestJson().toByteArray(StandardCharsets.UTF_8)
        val sigBytes = Ed25519Sign(kp.privateKey).sign(manifestBytes)
        sigBytes[0] = (sigBytes[0].toInt() xor 0xFF).toByte()

        val corrupted = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = Base64.getEncoder().encodeToString(sigBytes),
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertTrue(corrupted is ManifestVerifyResult.InvalidSignature)

        val shortSig = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = Base64.getEncoder().encodeToString(ByteArray(32)),
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )
        assertTrue(shortSig is ManifestVerifyResult.InvalidSignature)
    }

    @Test
    fun `wrong public key is rejected with InvalidSignature`() {
        val signerKp = Ed25519Sign.KeyPair.newKeyPair()
        val otherKp = Ed25519Sign.KeyPair.newKeyPair()
        val wrongPubB64 = Base64.getEncoder().encodeToString(otherKp.publicKey)
        val manifestBytes = validManifestJson().toByteArray(StandardCharsets.UTF_8)
        val sigB64 = signBytes(signerKp.privateKey, manifestBytes)

        val result = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = sigB64,
            publicKeyB64 = wrongPubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )

        assertTrue(result is ManifestVerifyResult.InvalidSignature)
    }

    @Test
    fun `mismatched schema_version is rejected with UnsupportedSchema`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        val manifestBytes = validManifestJson(schemaVersion = 2).toByteArray(StandardCharsets.UTF_8)
        val sigB64 = signBytes(kp.privateKey, manifestBytes)

        val result = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = sigB64,
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 1,
        )

        assertTrue(result is ManifestVerifyResult.UnsupportedSchema)
    }

    @Test
    fun `min_app_version_code above currentAppVersionCode is rejected with AppTooOld`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)
        val manifestBytes = validManifestJson(minAppVersionCode = 5).toByteArray(StandardCharsets.UTF_8)
        val sigB64 = signBytes(kp.privateKey, manifestBytes)

        val result = ManifestVerifier.verifyAndParse(
            manifestBytes = manifestBytes,
            signatureB64 = sigB64,
            publicKeyB64 = pubB64,
            supportedSchemaVersion = 1,
            currentAppVersionCode = 2,
        )

        assertTrue(result is ManifestVerifyResult.AppTooOld)
    }

    @Test
    fun `unsafe data_files paths are rejected with InvalidManifest`() {
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.publicKey)

        for (badPath in listOf("../configs/game_config.json", "/etc/passwd")) {
            val manifestBytes = validManifestJson(dataPath = badPath).toByteArray(StandardCharsets.UTF_8)
            val sigB64 = signBytes(kp.privateKey, manifestBytes)
            val result = ManifestVerifier.verifyAndParse(
                manifestBytes = manifestBytes,
                signatureB64 = sigB64,
                publicKeyB64 = pubB64,
                supportedSchemaVersion = 1,
                currentAppVersionCode = 1,
            )
            assertTrue(result is ManifestVerifyResult.InvalidManifest)
        }
    }
}
