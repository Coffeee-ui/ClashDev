package dev.clashdev.game.ota

import com.google.crypto.tink.subtle.Ed25519Verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64

/**
 * Verifies detached Ed25519 signatures and structural bounds on OTA manifests (SPEC §15.2, §27.2).
 */
object ManifestVerifier {
    private const val ED25519_PUBLIC_KEY_BYTES = 32
    private const val ED25519_SIGNATURE_BYTES = 64
    private const val SUPPORTED_MANIFEST_VERSION = 1
    private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun verifyAndParse(
        manifestBytes: ByteArray,
        signatureB64: String,
        publicKeyB64: String,
        supportedSchemaVersion: Int,
        currentAppVersionCode: Int,
        supportedEngineVersion: Int = 1,
    ): ManifestVerifyResult {
        val pubBytes = decodeBase64Exact(publicKeyB64.trim(), ED25519_PUBLIC_KEY_BYTES)
            ?: return ManifestVerifyResult.InvalidSignature("Invalid Ed25519 public key length")
        val sigBytes = decodeBase64Exact(signatureB64.trim(), ED25519_SIGNATURE_BYTES)
            ?: return ManifestVerifyResult.InvalidSignature("Invalid Ed25519 signature length")

        val sigOk = try {
            Ed25519Verify(pubBytes).verify(sigBytes, manifestBytes)
            true
        } catch (_: GeneralSecurityException) {
            false
        }
        if (!sigOk) {
            return ManifestVerifyResult.InvalidSignature("Ed25519 manifest signature verification failed")
        }

        val manifestText = try {
            String(manifestBytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            return ManifestVerifyResult.InvalidManifest("Manifest is not valid UTF-8")
        }

        val root: JsonObject = try {
            Json.parseToJsonElement(manifestText).jsonObject
        } catch (_: Exception) {
            return ManifestVerifyResult.InvalidManifest("Malformed manifest JSON")
        }

        val manifestVersion = root.intField("manifest_version")
            ?: return ManifestVerifyResult.InvalidManifest("Missing manifest_version")
        if (manifestVersion != SUPPORTED_MANIFEST_VERSION) {
            return ManifestVerifyResult.InvalidManifest("Unsupported manifest_version: $manifestVersion")
        }

        val schemaVersion = root.intField("schema_version")
            ?: return ManifestVerifyResult.InvalidManifest("Missing schema_version")
        if (schemaVersion != supportedSchemaVersion) {
            return ManifestVerifyResult.UnsupportedSchema("Unsupported schema_version: $schemaVersion")
        }

        val engineVersion = root.intField("engine_version")
            ?: return ManifestVerifyResult.InvalidManifest("Missing engine_version")
        if (engineVersion != supportedEngineVersion) {
            return ManifestVerifyResult.UnsupportedEngine("Unsupported engine_version: $engineVersion")
        }

        val minAppVersionCode = root.intField("min_app_version_code")
            ?: return ManifestVerifyResult.InvalidManifest("Missing min_app_version_code")
        if (minAppVersionCode > currentAppVersionCode) {
            return ManifestVerifyResult.AppTooOld("Requires app version code >= $minAppVersionCode")
        }

        val appVersionCode = root.intField("app_version_code")
            ?: return ManifestVerifyResult.InvalidManifest("Missing app_version_code")
        val appVersionName = root.stringField("app_version_name")?.trim()
            ?: return ManifestVerifyResult.InvalidManifest("Missing app_version_name")
        val dataPatchVersion = root.intField("data_patch_version")
            ?: return ManifestVerifyResult.InvalidManifest("Missing data_patch_version")

        if (appVersionCode < 1 || appVersionName.isEmpty() || dataPatchVersion < 0 || minAppVersionCode < 1) {
            return ManifestVerifyResult.InvalidManifest("Invalid version counters in manifest")
        }

        val apkUrl = root.stringField("apk_url")?.trim()?.ifEmpty { null }
        val apkSha256 = root.stringField("apk_sha256")?.trim()?.ifEmpty { null }
        if (apkUrl != null) {
            if (!apkUrl.startsWith("https://")) {
                return ManifestVerifyResult.InvalidManifest("apk_url must use https")
            }
            if (apkSha256 == null || !HEX_64_REGEX.matches(apkSha256)) {
                return ManifestVerifyResult.InvalidManifest("apk_sha256 missing or invalid hex")
            }
        } else if (apkSha256 != null && !HEX_64_REGEX.matches(apkSha256)) {
            return ManifestVerifyResult.InvalidManifest("apk_sha256 invalid hex")
        }

        val dataFiles = parseEntries(root["data_files"])
            ?: return ManifestVerifyResult.InvalidManifest("Invalid data_files entries")
        val assetPacks = if (root.containsKey("asset_packs")) {
            parseEntries(root["asset_packs"])
                ?: return ManifestVerifyResult.InvalidManifest("Invalid asset_packs entries")
        } else {
            emptyList()
        }

        val allPaths = HashSet<String>()
        for (entry in dataFiles + assetPacks) {
            if (!allPaths.add(entry.path)) {
                return ManifestVerifyResult.InvalidManifest("Duplicate entry path: ${entry.path}")
            }
        }

        return ManifestVerifyResult.Accepted(
            OtaManifest(
                manifestVersion = manifestVersion,
                appVersionCode = appVersionCode,
                appVersionName = appVersionName,
                minAppVersionCode = minAppVersionCode,
                schemaVersion = schemaVersion,
                dataPatchVersion = dataPatchVersion,
                engineVersion = engineVersion,
                apkUrl = apkUrl,
                apkSha256 = apkSha256?.lowercase(),
                dataFiles = dataFiles,
                assetPacks = assetPacks,
            ),
        )
    }

    fun isSafeRelativePath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith('/') || path.startsWith('\\')) return false
        if (path.contains('\\') || path.contains('\u0000') || path.contains(':')) return false
        val segments = path.split('/')
        return segments.all { seg -> seg.isNotEmpty() && seg != "." && seg != ".." }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return toHexLower(digest)
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return toHexLower(md.digest())
    }

    private fun decodeBase64Exact(b64: String, expectedLen: Int): ByteArray? {
        if (b64.isEmpty()) return null
        return try {
            val decoded = Base64.getDecoder().decode(b64)
            if (decoded.size == expectedLen) decoded else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseEntries(element: kotlinx.serialization.json.JsonElement?): List<OtaFileEntry>? {
        val arr = element as? JsonArray ?: return null
        val out = ArrayList<OtaFileEntry>(arr.size)
        for (item in arr) {
            val obj = item as? JsonObject ?: return null
            val path = obj.stringField("path")?.trim() ?: return null
            val sha = obj.stringField("sha256")?.trim() ?: return null
            if (!isSafeRelativePath(path) || !HEX_64_REGEX.matches(sha)) {
                return null
            }
            out.add(OtaFileEntry(path = path, sha256 = sha.lowercase()))
        }
        return out
    }

    private fun JsonObject.intField(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.let { if (it.isString) it.contentOrNull else null }

    private fun toHexLower(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        val hex = "0123456789abcdef"
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}
