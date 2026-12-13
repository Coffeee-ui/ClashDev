package dev.clashdev.game

import android.media.AudioManager as AndroidAudioManager
import dev.clashdev.game.audio.AudioBackend
import dev.clashdev.game.audio.AudioManager
import dev.clashdev.game.audio.MusicTrack
import dev.clashdev.game.audio.SfxEvent
import dev.clashdev.game.data.AtomicSaveRepository
import dev.clashdev.game.data.SaveReadResult
import dev.clashdev.game.ui.settings.SettingsInputRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class SettingsAndAudioTest {

    private class FakeAudioBackend(
        private val rawMap: Map<String, Int> = emptyMap(),
    ) : AudioBackend {
        val playedSounds = mutableListOf<Pair<Int, Float>>()
        val startedMusic = mutableListOf<Pair<Int, Float>>()
        val updatedMusicVolumes = mutableListOf<Float>()
        var pauseCalls = 0
        var resumeCalls = 0
        var stopCalls = 0
        val hapticDurations = mutableListOf<Long>()
        var released = false

        override fun resolveRawId(rawName: String): Int = rawMap[rawName] ?: 0
        override fun playSound(resId: Int, volume: Float) {
            playedSounds += resId to volume
        }
        override fun playMusic(resId: Int, volume: Float) {
            startedMusic += resId to volume
        }
        override fun updateMusicVolume(volume: Float) {
            updatedMusicVolumes += volume
        }
        override fun pauseMusic() {
            pauseCalls++
        }
        override fun resumeMusic() {
            resumeCalls++
        }
        override fun stopMusic() {
            stopCalls++
        }
        override fun triggerHaptic(durationMs: Long) {
            hapticDurations += durationMs
        }
        override fun release() {
            released = true
        }
    }

    @Test
    fun `audio manager silently no-ops across all 19 SFX and 3 music tracks when res raw is absent`() {
        val backend = FakeAudioBackend(emptyMap())
        val audio = AudioManager(backend)
        audio.updateSettings(sfxVolume = 80, musicVolume = 60, haptics = false)

        for (sfx in SfxEvent.entries) {
            audio.playSfx(sfx)
        }
        for (track in MusicTrack.entries) {
            audio.playMusic(track)
        }
        audio.hapticTap()
        audio.onPause()
        audio.onResume()
        audio.release()

        assertEquals(19, SfxEvent.entries.size)
        assertEquals(3, MusicTrack.entries.size)
        assertTrue(backend.playedSounds.isEmpty())
        assertTrue(backend.startedMusic.isEmpty())
        assertTrue(backend.hapticDurations.isEmpty())
        assertTrue(backend.released)
    }

    @Test
    fun `audio manager ducks volume on transient duck focus and pauses music in onPause`() {
        val backend = FakeAudioBackend(
            mapOf(
                "sfx_ui_tap" to 101,
                "music_base" to 201,
            ),
        )
        val audio = AudioManager(backend)
        audio.updateSettings(sfxVolume = 50, musicVolume = 80, haptics = true)

        audio.playSfx(SfxEvent.UI_TAP)
        assertEquals(listOf(101 to 0.5f), backend.playedSounds)

        audio.playMusic(MusicTrack.BASE)
        assertEquals(listOf(201 to 0.8f), backend.startedMusic)
        assertEquals(0.8f, audio.currentMusicVolumeScale, 0.001f)

        audio.onAudioFocusChange(AndroidAudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0.24f, audio.currentMusicVolumeScale, 0.001f)
        assertEquals(0.24f, backend.updatedMusicVolumes.last(), 0.001f)

        audio.onAudioFocusChange(AndroidAudioManager.AUDIOFOCUS_GAIN)
        assertEquals(0.8f, audio.currentMusicVolumeScale, 0.001f)
        assertEquals(1, backend.resumeCalls)

        audio.onPause()
        assertEquals(1, backend.pauseCalls)
        audio.onResume()
        assertEquals(2, backend.resumeCalls)

        audio.hapticTap(15L)
        assertEquals(listOf(15L), backend.hapticDurations)
    }

    @Test
    fun `settings input rules enforce SPEC 30_6 and SPEC 11_1 bounds`() {
        assertTrue(SettingsInputRules.isValidVolume(0))
        assertTrue(SettingsInputRules.isValidVolume(100))
        assertFalse(SettingsInputRules.isValidVolume(-1))
        assertFalse(SettingsInputRules.isValidVolume(101))

        assertTrue(SettingsInputRules.isValidTextScale(100))
        assertTrue(SettingsInputRules.isValidTextScale(115))
        assertTrue(SettingsInputRules.isValidTextScale(130))
        assertFalse(SettingsInputRules.isValidTextScale(120))

        assertTrue(SettingsInputRules.isValidChiefName("Chief_One"))
        assertFalse(SettingsInputRules.isValidChiefName("Ab"))
        assertFalse(SettingsInputRules.isValidChiefName("12345678901234567"))

        assertTrue(SettingsInputRules.isValidVillageName("Oakridge"))
        assertFalse(SettingsInputRules.isValidVillageName("  xy  "))
    }

    @Test
    fun `reset village deleteAll removes main save, backup, temp, and checkpoint files`(@TempDir dir: Path) {
        val repoDir = dir.toFile()
        val repo = AtomicSaveRepository(repoDir)
        val saveV1 = AtomicSaveRepository.stampMetaFields(
            """{"meta":{"save_version":1,"checksum":"${"0".repeat(64)}"},"resources":{"wood_milli":1000}}""",
            wallEpochMs = 1_700_000_000_000L,
            elapsedRealtimeMs = 10_000L,
            bootCount = 1,
        )
        val saveV2 = AtomicSaveRepository.stampMetaFields(
            """{"meta":{"save_version":1,"checksum":"${"0".repeat(64)}"},"resources":{"wood_milli":2000}}""",
            wallEpochMs = 1_700_000_060_000L,
            elapsedRealtimeMs = 70_000L,
            bootCount = 1,
        )
        repo.write(saveV1)
        repo.write(saveV2)
        repo.writeBattleCheckpoint("""{"battle_id":"b1","mode":"campaign"}""")

        assertTrue(File(repoDir, AtomicSaveRepository.MAIN_FILE_NAME).exists())
        assertTrue(File(repoDir, AtomicSaveRepository.BAK_FILE_NAME).exists())
        assertTrue(File(repoDir, AtomicSaveRepository.CHECKPOINT_FILE_NAME).exists())

        repo.deleteAll()

        assertFalse(File(repoDir, AtomicSaveRepository.MAIN_FILE_NAME).exists())
        assertFalse(File(repoDir, AtomicSaveRepository.BAK_FILE_NAME).exists())
        assertFalse(File(repoDir, AtomicSaveRepository.TMP_FILE_NAME).exists())
        assertFalse(File(repoDir, AtomicSaveRepository.CHECKPOINT_FILE_NAME).exists())
        assertEquals(SaveReadResult.Missing, repo.readDetailed())
    }
}
