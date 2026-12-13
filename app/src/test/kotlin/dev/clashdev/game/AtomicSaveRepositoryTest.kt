package dev.clashdev.game

import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.SaveReadResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class AtomicSaveRepositoryTest {
    private fun makeSignedSave(chiefName: String): String {
        val raw = """{"meta":{"save_version":1,"chief_name":"$chiefName","last_saved_epoch_ms":100,"last_elapsed_realtime_ms":50,"boot_count":1,"checksum":"${"0".repeat(64)}"},"town_hall_level":1}"""
        return AtomicSaveRepository.stampMetaFields(raw, 100L, 50L, 1)
    }

    @Test
    fun missingSaveReturnsMissing(@TempDir tempDir: Path) {
        val repo = AtomicSaveRepository(tempDir.toFile())
        assertNull(repo.read())
        assertInstanceOf(SaveReadResult.Missing::class.java, repo.readDetailed())
    }

    @Test
    fun atomicWriteCreatesBackupAndRecoversWhenMainCorrupted(@TempDir tempDir: Path) {
        val dir = tempDir.toFile()
        val repo = AtomicSaveRepository(dir)

        val save1 = makeSignedSave("Chief_One")
        val save2 = makeSignedSave("Chief_Two")

        repo.write(save1)
        assertFalse(File(dir, AtomicSaveRepository.BAK_FILE_NAME).exists())

        repo.write(save2)
        assertTrue(File(dir, AtomicSaveRepository.MAIN_FILE_NAME).exists())
        assertTrue(File(dir, AtomicSaveRepository.BAK_FILE_NAME).exists())

        // Corrupt main file JSON -> should automatically recover save1 from .bak
        File(dir, AtomicSaveRepository.MAIN_FILE_NAME).writeText("{corrupted json")
        val recovered = repo.readDetailed()
        val ok = assertInstanceOf(SaveReadResult.Ok::class.java, recovered)
        assertTrue(ok.recoveredFromBackup)
        assertEquals(save1, ok.json)
    }

    @Test
    fun checksumMismatchOnMainFallsBackToBackup(@TempDir tempDir: Path) {
        val dir = tempDir.toFile()
        val repo = AtomicSaveRepository(dir)

        val save1 = makeSignedSave("Chief_Alpha")
        val save2 = makeSignedSave("Chief_Bravo")
        repo.write(save1)
        repo.write(save2)

        // Tamper 1 character in main without updating SHA-256 checksum
        val tampered = save2.replace("Chief_Bravo", "Chief_Xravo")
        File(dir, AtomicSaveRepository.MAIN_FILE_NAME).writeText(tampered)

        val res = repo.readDetailed()
        val ok = assertInstanceOf(SaveReadResult.Ok::class.java, res)
        assertTrue(ok.recoveredFromBackup)
        assertEquals(save1, ok.json)
    }

    @Test
    fun bothMainAndBackupCorruptReturnsCorrupt(@TempDir tempDir: Path) {
        val dir = tempDir.toFile()
        val repo = AtomicSaveRepository(dir)

        File(dir, AtomicSaveRepository.MAIN_FILE_NAME).writeText("bad")
        File(dir, AtomicSaveRepository.BAK_FILE_NAME).writeText("also bad")

        assertNull(repo.read())
        assertInstanceOf(SaveReadResult.Corrupt::class.java, repo.readDetailed())
    }
}
