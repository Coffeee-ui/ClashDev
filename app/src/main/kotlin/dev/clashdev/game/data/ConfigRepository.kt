package dev.clashdev.game.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

data class TerrainRect(
    val x0: Int,
    val y0: Int,
    val x1: Int,
    val y1: Int,
)

data class MapTerrainConfig(
    val width: Int,
    val height: Int,
    val forest: List<TerrainRect>,
    val rock: List<TerrainRect>,
    val water: List<TerrainRect>,
    val shore: List<TerrainRect>,
    val grass: TerrainRect,
    val goldVein: TerrainRect,
)

data class LanNetworkConfig(
    val snapshotMaxCompressedBytes: Int = 15360,
    val snapshotMaxRawBytes: Int = 65536,
    val shieldSec: Int = 900,
    val peerCooldownSec: Int = 3600,
    val chestDailyCap: Int = 5,
    val chestMinutesOfProduction: Int = 10,
    val chestGoldPerStar: Int = 2,
    val connectTimeoutMs: Int = 5000,
    val readTimeoutMs: Int = 5000,
    val resultAckTimeoutMs: Int = 5000,
)

data class LoadedConfigs(
    val configJson: String,
    val campaignJson: String,
    val schemaVersion: Int,
    val patchVersion: Int,
    val offlineMaxProcessSec: Long,
    val terrain: MapTerrainConfig,
    val lan: LanNetworkConfig,
    val emotes: List<String>,
)

class ConfigRepository(private val context: Context) {
    fun load(): LoadedConfigs {
        val configJson = context.assets.open("game_config.json").bufferedReader().use { it.readText() }
        val campaignJson = context.assets.open("campaign_levels.json").bufferedReader().use { it.readText() }
        val root = Json.parseToJsonElement(configJson).jsonObject
        val schemaVersion = root["schema_version"]?.jsonPrimitive?.int ?: 1
        val patchVersion = root["data_patch_version"]?.jsonPrimitive?.int ?: 0
        val constants = root["constants"]!!.jsonObject
        val mapW = constants["map_w"]!!.jsonPrimitive.int
        val mapH = constants["map_h"]!!.jsonPrimitive.int
        val offlineMax = constants["offline_max_process_sec"]!!.jsonPrimitive.long

        val lanObj = constants["lan"]!!.jsonObject
        val lanCfg = LanNetworkConfig(
            snapshotMaxCompressedBytes = lanObj["snapshot_max_compressed_bytes"]!!.jsonPrimitive.int,
            snapshotMaxRawBytes = lanObj["snapshot_max_raw_bytes"]!!.jsonPrimitive.int,
            shieldSec = lanObj["shield_sec"]!!.jsonPrimitive.int,
            peerCooldownSec = lanObj["peer_cooldown_sec"]!!.jsonPrimitive.int,
            chestDailyCap = lanObj["chest_daily_cap"]!!.jsonPrimitive.int,
            chestMinutesOfProduction = lanObj["chest_minutes_of_production"]!!.jsonPrimitive.int,
            chestGoldPerStar = lanObj["chest_gold_per_star"]!!.jsonPrimitive.int,
            connectTimeoutMs = lanObj["connect_timeout_ms"]!!.jsonPrimitive.int,
            readTimeoutMs = lanObj["read_timeout_ms"]!!.jsonPrimitive.int,
            resultAckTimeoutMs = lanObj["result_ack_timeout_ms"]!!.jsonPrimitive.int,
        )
        val emotes = root["emotes"]!!.jsonArray.map { it.jsonPrimitive.content }

        val terObj = root["terrain"]!!.jsonObject
        fun parseRect(el: kotlinx.serialization.json.JsonArray): TerrainRect =
            TerrainRect(
                el[0].jsonPrimitive.int,
                el[1].jsonPrimitive.int,
                el[2].jsonPrimitive.int,
                el[3].jsonPrimitive.int,
            )

        fun parseRectList(key: String): List<TerrainRect> =
            terObj[key]!!.jsonArray.map { parseRect(it.jsonArray) }

        val terrain = MapTerrainConfig(
            width = mapW,
            height = mapH,
            forest = parseRectList("forest"),
            rock = parseRectList("rock"),
            water = parseRectList("water"),
            shore = parseRectList("shore"),
            grass = parseRect(terObj["grass_buildable"]!!.jsonArray),
            goldVein = parseRect(terObj["gold_vein_reserved"]!!.jsonArray),
        )
        return LoadedConfigs(
            configJson = configJson,
            campaignJson = campaignJson,
            schemaVersion = schemaVersion,
            patchVersion = patchVersion,
            offlineMaxProcessSec = offlineMax,
            terrain = terrain,
            lan = lanCfg,
            emotes = emotes,
        )
    }
}
