package dev.clashdev.game.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

data class SaveClockMeta(
    val lastSavedEpochMs: Long,
    val lastElapsedRealtimeMs: Long,
    val bootCount: Int,
)

sealed interface SaveReadResult {
    data class Ok(val json: String, val recoveredFromBackup: Boolean) : SaveReadResult
    data object Missing : SaveReadResult
    data object Corrupt : SaveReadResult
}

/**
 * Atomic save persistence with .tmp + fd.sync() + .bak fallback and SHA-256 verification (SPEC §26.2).
 */
class AtomicSaveRepository(private val dir: File) {
    private val mainFile = File(dir, MAIN_FILE_NAME)
    private val bakFile = File(dir, BAK_FILE_NAME)
    private val tmpFile = File(dir, TMP_FILE_NAME)
    private val checkpointFile = File(dir, CHECKPOINT_FILE_NAME)
    private val checkpointTmpFile = File(dir, CHECKPOINT_TMP_FILE_NAME)

    fun read(): String? = when (val res = readDetailed()) {
        is SaveReadResult.Ok -> res.json
        else -> null
    }

    fun readDetailed(): SaveReadResult {
        val mainExists = mainFile.exists()
        if (mainExists) {
            val content = runCatching { mainFile.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (content != null && isSaveValid(content)) {
                return SaveReadResult.Ok(content, recoveredFromBackup = false)
            }
        }
        val bakExists = bakFile.exists()
        if (bakExists) {
            val bakContent = runCatching { bakFile.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (bakContent != null && isSaveValid(bakContent)) {
                return SaveReadResult.Ok(bakContent, recoveredFromBackup = true)
            }
        }
        return if (!mainExists && !bakExists) SaveReadResult.Missing else SaveReadResult.Corrupt
    }

    fun hasBackup(): Boolean = bakFile.exists()

    fun write(json: String) {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        FileOutputStream(tmpFile).use { fos ->
            fos.write(json.toByteArray(StandardCharsets.UTF_8))
            fos.flush()
            fos.fd.sync()
        }
        if (mainFile.exists()) {
            val existing = runCatching { mainFile.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (existing != null && isSaveValid(existing)) {
                val bakTmp = File(dir, "$BAK_FILE_NAME.tmp")
                FileOutputStream(bakTmp).use { fos ->
                    fos.write(existing.toByteArray(StandardCharsets.UTF_8))
                    fos.flush()
                    fos.fd.sync()
                }
                moveAtomicOrReplace(bakTmp, bakFile)
            }
        }
        moveAtomicOrReplace(tmpFile, mainFile)
    }

    fun stampClockAndWrite(
        serializedJson: String,
        wallEpochMs: Long,
        elapsedRealtimeMs: Long,
        bootCount: Int,
    ): String {
        val stamped = stampMetaFields(serializedJson, wallEpochMs, elapsedRealtimeMs, bootCount)
        write(stamped)
        return stamped
    }

    fun deleteAll() {
        tmpFile.delete()
        mainFile.delete()
        bakFile.delete()
        deleteBattleCheckpoint()
    }

    fun readBattleCheckpoint(): String? {
        if (!checkpointFile.exists()) return null
        val content = runCatching { checkpointFile.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return null
        val valid = runCatching { Json.parseToJsonElement(content).jsonObject.containsKey("battle_id") }.getOrDefault(false)
        return if (valid) content else null
    }

    fun writeBattleCheckpoint(json: String) {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        FileOutputStream(checkpointTmpFile).use { fos ->
            fos.write(json.toByteArray(StandardCharsets.UTF_8))
            fos.flush()
            fos.fd.sync()
        }
        moveAtomicOrReplace(checkpointTmpFile, checkpointFile)
    }

    fun deleteBattleCheckpoint() {
        checkpointTmpFile.delete()
        checkpointFile.delete()
    }

    fun extractClockMeta(json: String): SaveClockMeta? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val meta = root["meta"]?.jsonObject ?: return null
        val epoch = meta["last_saved_epoch_ms"]?.jsonPrimitive?.longOrNull ?: 0L
        val elapsed = meta["last_elapsed_realtime_ms"]?.jsonPrimitive?.longOrNull ?: 0L
        val boot = meta["boot_count"]?.jsonPrimitive?.intOrNull ?: -1
        return SaveClockMeta(epoch, elapsed, boot)
    }

    private fun moveAtomicOrReplace(src: File, dst: File) {
        try {
            Files.move(
                src.toPath(),
                dst.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        const val MAIN_FILE_NAME = "player_save.json"
        const val BAK_FILE_NAME = "player_save.json.bak"
        const val TMP_FILE_NAME = "player_save.json.tmp"
        const val CHECKPOINT_FILE_NAME = "battle_checkpoint.json"
        const val CHECKPOINT_TMP_FILE_NAME = "battle_checkpoint.json.tmp"
        private val ZERO_64 = "0".repeat(64)

        fun isSaveValid(rawJson: String): Boolean {
            val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return false
            val meta = root["meta"]?.jsonObject ?: return false
            val ver = meta["save_version"]?.jsonPrimitive?.intOrNull ?: return false
            if (ver == 0) {
                return true
            }
            if (ver != 1) {
                return false
            }
            val checksum = meta["checksum"]?.jsonPrimitive?.content ?: return false
            if (checksum.length != 64 || !checksum.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                return false
            }
            val masked = replaceJsonStringField(rawJson, "checksum", checksum, ZERO_64) ?: return false
            val actual = sha256Hex(masked)
            return actual.equals(checksum, ignoreCase = true)
        }

        fun stampMetaFields(
            rawJson: String,
            wallEpochMs: Long,
            elapsedRealtimeMs: Long,
            bootCount: Int,
        ): String {
            var updated = rawJson
            updated = replaceJsonNumberField(updated, "last_saved_epoch_ms", wallEpochMs.toString()) ?: updated
            updated = replaceJsonNumberField(updated, "last_elapsed_realtime_ms", elapsedRealtimeMs.toString()) ?: updated
            updated = replaceJsonNumberField(updated, "boot_count", bootCount.toString()) ?: updated
            val root = Json.parseToJsonElement(updated).jsonObject
            val existingChecksum = root["meta"]?.jsonObject?.get("checksum")?.jsonPrimitive?.content ?: ZERO_64
            val zeroed = replaceJsonStringField(updated, "checksum", existingChecksum, ZERO_64) ?: return updated
            val digest = sha256Hex(zeroed)
            return replaceJsonStringField(zeroed, "checksum", ZERO_64, digest) ?: updated
        }

        private fun replaceJsonStringField(
            text: String,
            key: String,
            expectedVal: String,
            replacement: String,
        ): String? {
            val token = "\"$key\""
            var searchFrom = 0
            while (true) {
                val keyIdx = text.indexOf(token, searchFrom)
                if (keyIdx < 0) return null
                var i = keyIdx + token.length
                while (i < text.length && text[i].isWhitespace()) i++
                if (i >= text.length || text[i] != ':') {
                    searchFrom = keyIdx + token.length
                    continue
                }
                i++
                while (i < text.length && text[i].isWhitespace()) i++
                if (i >= text.length || text[i] != '"') {
                    searchFrom = keyIdx + token.length
                    continue
                }
                val start = i + 1
                val end = text.indexOf('"', start)
                if (end < 0) return null
                val found = text.substring(start, end)
                if (!found.equals(expectedVal, ignoreCase = true)) {
                    searchFrom = keyIdx + token.length
                    continue
                }
                return text.substring(0, start) + replacement + text.substring(end)
            }
        }

        private fun replaceJsonNumberField(
            text: String,
            key: String,
            newValue: String,
        ): String? {
            val token = "\"$key\""
            val keyIdx = text.indexOf(token)
            if (keyIdx < 0) return null
            var i = keyIdx + token.length
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length || text[i] != ':') return null
            i++
            while (i < text.length && text[i].isWhitespace()) i++
            val start = i
            if (i < text.length && text[i] == '-') i++
            while (i < text.length && text[i].isDigit()) i++
            if (i == start) return null
            return text.substring(0, start) + newValue + text.substring(i)
        }

        fun sha256Hex(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(StandardCharsets.UTF_8))
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                hex.append("0123456789abcdef"[v ushr 4])
                hex.append("0123456789abcdef"[v and 0x0F])
            }
            return hex.toString()
        }
    }
}
