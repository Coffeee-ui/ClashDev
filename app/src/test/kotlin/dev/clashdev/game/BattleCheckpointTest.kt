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
    fun `campaign battle checkpoint preserves level_id deployments and rally ticks`(@TempDir dir: File) {
        val repo = AtomicSaveRepository(dir)
        val campaignCp = """{"battle_id":"b_camp","mode":"campaign","seed":"98765","wave_number":7,"call_early":false,"level_id":7,"deployments":[{"tick":0,"entity":"u_101","x_mt":1500,"y_mt":19500}],"rally_ticks":[310],"checkpoint_tick":900,"started_epoch_ms":1797100000000,"deployed_unit_ids":["u_101"]}"""
        repo.writeBattleCheckpoint(campaignCp)
        assertEquals(campaignCp, repo.readBattleCheckpoint())
    }

    @Test
    fun `lan_attack battle checkpoint preserves embedded snapshot and deployments`(@TempDir dir: File) {
        val repo = AtomicSaveRepository(dir)
        val lanCp = """{"battle_id":"b_lan","mode":"lan_attack","seed":"4242","wave_number":0,"call_early":false,"level_id":null,"snapshot":"{\"player_id\":\"p2\"}","deployments":[{"tick":0,"entity":"u_1","type_id":2,"level":1,"x_mt":1500,"y_mt":1500}],"rally_ticks":[],"checkpoint_tick":200,"started_epoch_ms":1797100000000,"deployed_unit_ids":["u_1"]}"""
        repo.writeBattleCheckpoint(lanCp)
        assertEquals(lanCp, repo.readBattleCheckpoint())
    }

    @Test
    fun `corrupt battle checkpoint returns null`(@TempDir dir: File) {
        val repo = AtomicSaveRepository(dir)
        File(dir, AtomicSaveRepository.CHECKPOINT_FILE_NAME).writeText("{corrupt json")
        assertNull(repo.readBattleCheckpoint())
    }
}
