package dev.clashdev.game.render

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class AtlasMeta(
    val file: String,
    val width: Int,
    val height: Int,
    val padding: Int,
    val premultiplied: Boolean,
)

data class SpriteRegion(
    val key: String,
    val file: String?,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val srcW: Int,
    val srcH: Int,
    val trimX: Int,
    val trimY: Int,
    val pivotX: Int,
    val pivotY: Int,
    val footprintW: Int,
    val footprintH: Int,
    val kind: String,
    val sequence: String?,
    val frameCount: Int,
    val usage: String,
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
)

/**
 * Pure-Kotlin manifest parser for `atlas_world.json`, `atlas_units.json`, and `ui/ui_manifest.json`.
 */
class AtlasManifest(
    val version: Int,
    val atlas: AtlasMeta?,
    val regions: Map<String, SpriteRegion>,
    val aliases: Map<String, String>,
) {
    fun resolve(key: String): SpriteRegion? {
        regions[key]?.let { return it }
        val aliasTarget = aliases[key] ?: return null
        return regions[aliasTarget]
    }

    fun sequenceFrames(sequencePrefix: String): List<SpriteRegion> =
        regions.values
            .filter { it.sequence == sequencePrefix }
            .sortedBy { region ->
                region.key.substringAfterLast('_').toIntOrNull() ?: 0
            }

    companion object {
        fun parse(jsonText: String): AtlasManifest {
            val root = Json.parseToJsonElement(jsonText).jsonObject
            val version = root["version"]?.jsonPrimitive?.int ?: 1
            val atlasObj = root["atlas"]?.jsonObject
            val atlasMeta = if (atlasObj != null) {
                AtlasMeta(
                    file = atlasObj["file"]!!.jsonPrimitive.content,
                    width = atlasObj["width"]!!.jsonPrimitive.int,
                    height = atlasObj["height"]!!.jsonPrimitive.int,
                    padding = atlasObj["padding"]?.jsonPrimitive?.intOrNull ?: 2,
                    premultiplied = atlasObj["premultiplied"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
            } else {
                null
            }
            val aw = (atlasMeta?.width ?: 1).toFloat().coerceAtLeast(1f)
            val ah = (atlasMeta?.height ?: 1).toFloat().coerceAtLeast(1f)

            val spritesObj = root["sprites"]!!.jsonObject
            val map = LinkedHashMap<String, SpriteRegion>(spritesObj.size)
            for ((key, el) in spritesObj) {
                val obj = el.jsonObject
                val x = obj["x"]?.jsonPrimitive?.intOrNull ?: 0
                val y = obj["y"]?.jsonPrimitive?.intOrNull ?: 0
                val w = obj["w"]!!.jsonPrimitive.int
                val h = obj["h"]!!.jsonPrimitive.int
                val fp = obj["footprint"]?.jsonArray
                val fpW = fp?.getOrNull(0)?.jsonPrimitive?.intOrNull ?: 1
                val fpH = fp?.getOrNull(1)?.jsonPrimitive?.intOrNull ?: 1
                map[key] = SpriteRegion(
                    key = key,
                    file = obj["file"]?.jsonPrimitive?.content,
                    x = x,
                    y = y,
                    w = w,
                    h = h,
                    srcW = obj["srcW"]?.jsonPrimitive?.intOrNull ?: w,
                    srcH = obj["srcH"]?.jsonPrimitive?.intOrNull ?: h,
                    trimX = obj["trimX"]?.jsonPrimitive?.intOrNull ?: 0,
                    trimY = obj["trimY"]?.jsonPrimitive?.intOrNull ?: 0,
                    pivotX = obj["pivotX"]?.jsonPrimitive?.intOrNull ?: (w / 2),
                    pivotY = obj["pivotY"]?.jsonPrimitive?.intOrNull ?: (h / 2),
                    footprintW = fpW,
                    footprintH = fpH,
                    kind = obj["kind"]?.jsonPrimitive?.content ?: "static",
                    sequence = obj["sequence"]?.jsonPrimitive?.content,
                    frameCount = obj["frameCount"]?.jsonPrimitive?.intOrNull ?: 1,
                    usage = obj["usage"]?.jsonPrimitive?.content ?: "active",
                    u0 = x / aw,
                    v0 = y / ah,
                    u1 = (x + w) / aw,
                    v1 = (y + h) / ah,
                )
            }

            val aliasesObj = root["aliases"]?.jsonObject
            val aliasMap = LinkedHashMap<String, String>()
            if (aliasesObj != null) {
                for ((k, v) in aliasesObj) {
                    aliasMap[k] = v.jsonPrimitive.content
                }
            }
            return AtlasManifest(version, atlasMeta, map, aliasMap)
        }
    }
}
