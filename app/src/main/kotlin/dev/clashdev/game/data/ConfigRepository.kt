package dev.clashdev.game.data

import android.content.Context
import dev.clashdev.game.BuildConfig
import dev.clashdev.game.ota.ManifestVerifier
import dev.clashdev.game.ota.ManifestVerifyResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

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

data class ResolvedBundle(
    val configJson: String,
    val campaignJson: String,
    val patchVersion: Int,
    val fromCache: Boolean,
    val spriteOverridesDir: File?,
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
    val spriteOverridesDir: File? = null,
) {
    fun findSpriteOverride(kind: Int, typeId: Int): File? =
        ConfigRepository.findSpriteOverrideInDir(spriteOverridesDir, kind, typeId)
}

/**
 * Resolves the cold-boot configuration bundle (`dlc_cache/current` -> `assets/`)
 * without mixing files across sources (SPEC §15.2, §27.3, §29.2).
 */
class ConfigRepository(private val context: Context) {
    fun load(): LoadedConfigs {
        val bundledConfig = context.assets.open("game_config.json").bufferedReader().use { it.readText() }
        val bundledCampaign = context.assets.open("campaign_levels.json").bufferedReader().use { it.readText() }

        val resolved = resolveBundle(
            dlcCacheDir = File(context.filesDir, "dlc_cache"),
            bundledConfigJson = bundledConfig,
            bundledCampaignJson = bundledCampaign,
            publicKeyB64 = BuildConfig.OTA_PUBLIC_KEY_B64,
            supportedSchemaVersion = BuildConfig.SUPPORTED_SCHEMA_VERSION,
            currentAppVersionCode = BuildConfig.VERSION_CODE,
            supportedEngineVersion = BuildConfig.SUPPORTED_ENGINE_VERSION,
        )

        return try {
            parseLoadedConfigs(resolved)
        } catch (_: Exception) {
            parseLoadedConfigs(
                ResolvedBundle(
                    configJson = bundledConfig,
                    campaignJson = bundledCampaign,
                    patchVersion = extractPatchVersion(bundledConfig) ?: 0,
                    fromCache = false,
                    spriteOverridesDir = null,
                ),
            )
        }
    }

    private fun parseLoadedConfigs(bundle: ResolvedBundle): LoadedConfigs {
        val root = Json.parseToJsonElement(bundle.configJson).jsonObject
        val schemaVersion = root["schema_version"]?.jsonPrimitive?.int ?: 1
        val patchVersion = root["data_patch_version"]?.jsonPrimitive?.int ?: bundle.patchVersion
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
            configJson = bundle.configJson,
            campaignJson = bundle.campaignJson,
            schemaVersion = schemaVersion,
            patchVersion = patchVersion,
            offlineMaxProcessSec = offlineMax,
            terrain = terrain,
            lan = lanCfg,
            emotes = emotes,
            spriteOverridesDir = bundle.spriteOverridesDir,
        )
    }

    companion object {
        internal fun resolveBundle(
            dlcCacheDir: File,
            bundledConfigJson: String,
            bundledCampaignJson: String,
            publicKeyB64: String,
            supportedSchemaVersion: Int,
            currentAppVersionCode: Int,
            supportedEngineVersion: Int = 1,
        ): ResolvedBundle {
            val bundledPatch = extractPatchVersion(bundledConfigJson) ?: 0
            val fallback = ResolvedBundle(
                configJson = bundledConfigJson,
                campaignJson = bundledCampaignJson,
                patchVersion = bundledPatch,
                fromCache = false,
                spriteOverridesDir = null,
            )

            val currentDir = File(dlcCacheDir, "current")
            val manifestFile = File(currentDir, "manifest.json")
            val sigFile = File(currentDir, "manifest.json.sig")
            if (!manifestFile.isFile || !sigFile.isFile) {
                return fallback
            }

            val manifestBytes = try {
                manifestFile.readBytes()
            } catch (_: Exception) {
                return fallback
            }
            val sigB64 = try {
                sigFile.readText(Charsets.UTF_8).trim()
            } catch (_: Exception) {
                return fallback
            }

            val verified = ManifestVerifier.verifyAndParse(
                manifestBytes = manifestBytes,
                signatureB64 = sigB64,
                publicKeyB64 = publicKeyB64,
                supportedSchemaVersion = supportedSchemaVersion,
                currentAppVersionCode = currentAppVersionCode,
                supportedEngineVersion = supportedEngineVersion,
            )
            if (verified !is ManifestVerifyResult.Accepted) {
                return fallback
            }
            val manifest = verified.manifest
            if (manifest.dataPatchVersion <= bundledPatch) {
                return fallback
            }

            val currentCanonical = currentDir.canonicalPath
            val currentPrefix =
                if (currentCanonical.endsWith(File.separator)) currentCanonical else currentCanonical + File.separator
            for (entry in manifest.dataFiles + manifest.assetPacks) {
                if (!ManifestVerifier.isSafeRelativePath(entry.path)) return fallback
                val f = File(currentDir, entry.path)
                if (!f.isFile || !f.canonicalPath.startsWith(currentPrefix)) return fallback
                val actualSha = try {
                    ManifestVerifier.sha256Hex(f)
                } catch (_: Exception) {
                    return fallback
                }
                if (!actualSha.equals(entry.sha256, ignoreCase = true)) {
                    return fallback
                }
            }

            val cachedCfgFile = File(currentDir, "configs/game_config.json")
            val cachedCampFile = File(currentDir, "configs/campaign_levels.json")
            if (!cachedCfgFile.isFile || !cachedCampFile.isFile) {
                return fallback
            }
            val cachedCfg = try {
                cachedCfgFile.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                return fallback
            }
            val cachedCamp = try {
                cachedCampFile.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                return fallback
            }

            if (extractSchemaVersion(cachedCfg) != supportedSchemaVersion ||
                extractSchemaVersion(cachedCamp) != supportedSchemaVersion ||
                extractPatchVersion(cachedCfg) != manifest.dataPatchVersion ||
                extractPatchVersion(cachedCamp) != manifest.dataPatchVersion
            ) {
                return fallback
            }

            val unpackedDir = File(currentDir, "unpacked").takeIf { it.isDirectory }
            return ResolvedBundle(
                configJson = cachedCfg,
                campaignJson = cachedCamp,
                patchVersion = manifest.dataPatchVersion,
                fromCache = true,
                spriteOverridesDir = unpackedDir,
            )
        }

        fun findSpriteOverrideInDir(spriteOverridesDir: File?, kind: Int, typeId: Int): File? {
            if (spriteOverridesDir == null || !spriteOverridesDir.isDirectory) return null
            val name = "${kind}_${typeId}.png"
            val underAssets = File(spriteOverridesDir, "assets/sprites/$name")
            if (underAssets.isFile) return underAssets
            val underSprites = File(spriteOverridesDir, "sprites/$name")
            return underSprites.takeIf { it.isFile }
        }

        private fun extractPatchVersion(jsonText: String): Int? = try {
            Json.parseToJsonElement(jsonText).jsonObject["data_patch_version"]?.jsonPrimitive?.intOrNull
        } catch (_: Exception) {
            null
        }

        private fun extractSchemaVersion(jsonText: String): Int? = try {
            Json.parseToJsonElement(jsonText).jsonObject["schema_version"]?.jsonPrimitive?.intOrNull
        } catch (_: Exception) {
            null
        }
    }
}
