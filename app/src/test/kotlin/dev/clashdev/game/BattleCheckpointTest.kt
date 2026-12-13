package dev.clashdev.game

import dev.clashdev.game.data.AtomicSaveRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BattleCheckpointTest {

    @Test
    fun `atomic battle checkpoint write read overwrite and delete`(@TempDir dir: File) {
        val repo = AtomicSaveRepository(dir)
        assertNull(repo.readBattleCheckpoint())

        val cp1 = """{"battle_id":"b_1","mode":"raid","seed":"42","wave_number":2,"call_early":false,"rally_ticks":[120],"checkpoint_tick":300,"started_epoch_ms":1000,"deployed_unit_ids":[]}"""
        repo.writeBattleCheckpoint(cp1)
        assertEquals(cp1, repo.readBattleCheckpoint())

        val cp2 = """{"battle_id":"b_1","mode":"raid","seed":"42","wave_number":2,"call_early":false,"rally_ticks":[120],"checkpoint_tick":400,"started_epoch_ms":1000,"deployed_unit_ids":[]}"""
        repo.writeBattleCheckpoint(cp2)
        assertEquals(cp2, repo.readBattleCheckpoint())

        repo.deleteBattleCheckpoint()
        assertNull(repo.readBattleCheckpoint())
    }

    @Test
    fun `corrupt battle checkpoint returns null`(@TempDir dir: File) {
        val repo = AtomicSaveRepository(dir)
        File(dir, AtomicSaveRepository.CHECKPOINT_FILE_NAME).writeText("{corrupt json")
        assertNull(repo.readBattleCheckpoint())
    }
}
