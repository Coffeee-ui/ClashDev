package dev.clashdev.game.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class EngineResult(
    val ok: Boolean,
    val code: String,
    val dataJson: String = "{}",
)

/**
 * Typed command surface mapping 1:1 to SPEC §28.1.
 */
sealed class EngineCommand {
    abstract fun toJsonString(): String

    data class NewGame(
        val chiefName: String,
        val villageName: String,
        val crestId: String,
        val lanEnabled: Boolean = false,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "NEW_GAME")
            put("chief_name", chiefName)
            put("village_name", villageName)
            put("crest_id", crestId)
            put("lan_enabled", lanEnabled)
        }.toString()
    }

    data class PlaceBuilding(
        val type: String,
        val x: Int,
        val y: Int,
        val desiredBuilders: Int = 1,
        val requiresProjectId: String? = null,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "PLACE_BUILDING")
            put("type", type)
            put("x", x)
            put("y", y)
            put("desired_builders", desiredBuilders)
            if (!requiresProjectId.isNullOrEmpty()) {
                put("requires_project_id", requiresProjectId)
            }
        }.toString()
    }

    data class PlaceWallLine(
        val tiles: List<Pair<Int, Int>>,
        val desiredBuilders: Int = 1,
        val requiresProjectId: String? = null,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "PLACE_WALL_LINE")
            put(
                "tiles",
                buildJsonArray {
                    for ((tx, ty) in tiles) {
                        add(JsonArray(listOf(JsonPrimitive(tx), JsonPrimitive(ty))))
                    }
                },
            )
            put("desired_builders", desiredBuilders)
            if (!requiresProjectId.isNullOrEmpty()) {
                put("requires_project_id", requiresProjectId)
            }
        }.toString()
    }

    data class MoveBuilding(
        val id: String,
        val x: Int,
        val y: Int,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "MOVE_BUILDING")
            put("id", id)
            put("x", x)
            put("y", y)
        }.toString()
    }

    data class UpgradeBuilding(
        val id: String,
        val desiredBuilders: Int = 1,
        val requiresProjectId: String? = null,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "UPGRADE_BUILDING")
            put("id", id)
            put("desired_builders", desiredBuilders)
            if (!requiresProjectId.isNullOrEmpty()) {
                put("requires_project_id", requiresProjectId)
            }
        }.toString()
    }

    data class UpgradeWallBatch(
        val ids: List<String>,
        val desiredBuilders: Int = 1,
        val requiresProjectId: String? = null,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "UPGRADE_WALL_BATCH")
            put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
            put("desired_builders", desiredBuilders)
            if (!requiresProjectId.isNullOrEmpty()) {
                put("requires_project_id", requiresProjectId)
            }
        }.toString()
    }

    data class RebuildGoldMine(
        val desiredBuilders: Int = 1,
        val requiresProjectId: String? = null,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "REBUILD_GOLD_MINE")
            put("desired_builders", desiredBuilders)
            if (!requiresProjectId.isNullOrEmpty()) {
                put("requires_project_id", requiresProjectId)
            }
        }.toString()
    }

    data class CancelProject(val projectId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "CANCEL_PROJECT")
            put("project_id", projectId)
        }.toString()
    }

    data class SetDesiredBuilders(val projectId: String, val n: Int) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "SET_DESIRED_BUILDERS")
            put("project_id", projectId)
            put("n", n)
        }.toString()
    }

    data class AddBuilder(val projectId: String, val builderId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "ADD_BUILDER")
            put("project_id", projectId)
            put("builder_id", builderId)
        }.toString()
    }

    data class RemoveBuilder(val projectId: String, val builderId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "REMOVE_BUILDER")
            put("project_id", projectId)
            put("builder_id", builderId)
        }.toString()
    }

    data class ReorderQueue(val queueId: String, val newIndex: Int) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "REORDER_QUEUE")
            put("queue_id", queueId)
            put("new_index", newIndex)
        }.toString()
    }

    data class FinishNow(val target: String, val id: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "FINISH_NOW")
            put("target", target)
            put("id", id)
        }.toString()
    }

    data class HireWorker(val kind: String, val buildingId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "HIRE_WORKER")
            put("kind", kind)
            put("building_id", buildingId)
        }.toString()
    }

    data class AssignWorker(val workerId: String, val buildingId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "ASSIGN_WORKER")
            put("worker_id", workerId)
            put("building_id", buildingId)
        }.toString()
    }

    data class UpgradeWorker(val workerId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "UPGRADE_WORKER")
            put("worker_id", workerId)
        }.toString()
    }

    data class SetSetting(val key: String, val value: Any) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "SET_SETTING")
            put("key", key)
            when (value) {
                is Boolean -> put("value", value)
                is Int -> put("value", value)
                is Long -> put("value", value)
                else -> put("value", value.toString())
            }
        }.toString()
    }

    data class TutorialAdvance(val step: Int, val completed: Boolean = false) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "TUTORIAL_ADVANCE")
            put("step", step)
            put("completed", completed)
        }.toString()
    }

    data class TrainUnit(val type: String, val count: Int) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "TRAIN_UNIT")
            put("type", type)
            put("count", count)
        }.toString()
    }

    data class CancelTrain(val queueId: String) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "CANCEL_TRAIN")
            put("queue_id", queueId)
        }.toString()
    }

    data class TrainHeroGold(val gold: Long) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "TRAIN_HERO_GOLD")
            put("gold", gold)
        }.toString()
    }

    data object CallRaidEarly : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "CALL_RAID_EARLY")
        }.toString()
    }

    data object StartRaid : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "START_RAID")
        }.toString()
    }

    data class BattleBeginCampaign(val levelId: Int, val epochMs: Long = 0L) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "BATTLE_BEGIN_CAMPAIGN")
            put("level_id", levelId)
            if (epochMs > 0L) {
                put("epoch_ms", epochMs)
            }
        }.toString()
    }

    data class DeployUnit(val unitId: String, val xMt: Int, val yMt: Int) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "DEPLOY_UNIT")
            put("unit_id", unitId)
            put("x_mt", xMt)
            put("y_mt", yMt)
        }.toString()
    }

    data object UseHeroRally : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "USE_HERO_RALLY")
        }.toString()
    }

    data object Retreat : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "RETREAT")
        }.toString()
    }

    data class CommitBattle(val epochMs: Long = 0L) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "COMMIT_BATTLE")
            if (epochMs > 0L) {
                put("epoch_ms", epochMs)
            }
        }.toString()
    }

    data class BattleBeginLan(
        val snapshotJson: String,
        val seed: String,
        val epochMs: Long = 0L,
        val battleId: String = "",
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "BATTLE_BEGIN_LAN")
            put("snapshot", snapshotJson)
            put("seed", seed)
            if (epochMs > 0L) {
                put("epoch_ms", epochMs)
            }
            if (battleId.isNotEmpty()) {
                put("battle_id", battleId)
            }
        }.toString()
    }

    data class LanResultApplied(
        val accepted: Boolean,
        val battleId: String,
        val shieldUntilEpochMs: Long = 0L,
        val role: String = "attacker",
        val defenderId: String = "",
        val stars: Int = 0,
        val epochMs: Long = 0L,
    ) : EngineCommand() {
        override fun toJsonString(): String = buildJsonObject {
            put("cmd", "LAN_RESULT_APPLIED")
            put("accepted", accepted)
            put("battle_id", battleId)
            put("shield_until_epoch_ms", shieldUntilEpochMs)
            put("role", role)
            if (defenderId.isNotEmpty()) {
                put("defender_id", defenderId)
            }
            if (role != "defender") {
                put("stars", stars)
            }
            if (epochMs > 0L) {
                put("epoch_ms", epochMs)
            }
        }.toString()
    }
}
