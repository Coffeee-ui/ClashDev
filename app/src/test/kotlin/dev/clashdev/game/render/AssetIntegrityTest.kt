package dev.clashdev.game.render

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.security.MessageDigest

class AssetIntegrityTest {
    private fun locateRepoRoot(): File {
        var dir = File(".").canonicalFile
        repeat(6) {
            if (File(dir, "app/src/main/assets/game_config.json").isFile) {
                return dir
            }
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not locate ClashDev repo root from ${File(".").canonicalPath}")
    }

    @Test
    fun `atlases meet size padding and premultiplied constraints`() {
        val root = locateRepoRoot()
        val atlasesDir = File(root, "app/src/main/assets/atlases")
        for (name in listOf("atlas_world", "atlas_units")) {
            val jsonFile = File(atlasesDir, "$name.json")
            val pngFile = File(atlasesDir, "$name.png")
            assertTrue(jsonFile.isFile, "Missing $jsonFile")
            assertTrue(pngFile.isFile, "Missing $pngFile")
            val manifest = AtlasManifest.parse(jsonFile.readText(Charsets.UTF_8))
            assertNotNull(manifest.atlas)
            val meta = manifest.atlas!!
            assertEquals("$name.png", meta.file)
            assertEquals(2, meta.padding)
            assertTrue(meta.premultiplied, "$name must be premultiplied")
            assertTrue(meta.width <= 2048 && meta.height <= 2048, "$name exceeds 2048x2048")
            assertTrue(manifest.regions.isNotEmpty(), "$name has no regions")
        }
    }

    @Test
    fun `all buildings units civilians monsters projectiles fx and ui assets resolve cleanly`() {
        val root = locateRepoRoot()
        val assetsDir = File(root, "app/src/main/assets")
        val worldManifest = AtlasManifest.parse(File(assetsDir, "atlases/atlas_world.json").readText())
        val unitsManifest = AtlasManifest.parse(File(assetsDir, "atlases/atlas_units.json").readText())
        val uiManifest = AtlasManifest.parse(File(assetsDir, "ui/ui_manifest.json").readText())

        // Terrain tiles & trees
        for (key in listOf(
            "terrain/grass_01", "terrain/grass_02", "terrain/grass_03",
            "terrain/coastline_water_0", "terrain/coastline_water_1", "terrain/coastline_shore",
            "terrain/forest_tile", "terrain/forest_tree_01", "terrain/forest_tree_02",
            "terrain/quarry_rock", "terrain/gold_vein_tile",
            "terrain/placement_valid", "terrain/placement_invalid", "terrain/deploy_perimeter_tile",
        )) {
            assertNotNull(worldManifest.resolve(key), "Missing world sprite: $key")
            assertTrue(File(assetsDir, "$key.png").isFile, "Missing PNG: $key.png")
        }

        // All 15 building types from game_config.json
        val cfgObj = Json.parseToJsonElement(File(assetsDir, "game_config.json").readText()).jsonObject
        val buildingsObj = cfgObj["buildings"]!!.jsonObject
        val seenTypeIds = HashSet<Int>()
        for ((typeKey, el) in buildingsObj) {
            val obj = el.jsonObject
            val typeId = obj["type_id"]!!.jsonPrimitive.content.toInt()
            val hasLevels = obj["has_levels"]?.jsonPrimitive?.booleanOrNull ?: true
            val fp = obj["footprint"]!!.jsonArray
            val w = fp[0].jsonPrimitive.content.toInt()
            val h = fp[1].jsonPrimitive.content.toInt()
            assertEquals(typeKey, EntitySpriteMapper.buildingName(typeId))
            seenTypeIds.add(typeId)

            val levels = if (hasLevels) (1..5) else (1..1)
            for (lv in levels) {
                val activeSpec = EntitySpriteMapper.buildingSprites(
                    typeId = typeId, level = lv, hpBp = 10000, wTiles = w, hTiles = h, flags = 0,
                )
                assertNotNull(activeSpec, "Null active spec for $typeKey lv=$lv")
                assertNotNull(worldManifest.resolve(activeSpec!!.baseKey), "Missing ${activeSpec.baseKey}")

                val dmgSpec = EntitySpriteMapper.buildingSprites(
                    typeId = typeId, level = lv, hpBp = 2500, wTiles = w, hTiles = h, flags = 0,
                )
                assertNotNull(dmgSpec)
                assertNotNull(worldManifest.resolve(dmgSpec!!.baseKey), "Missing ${dmgSpec.baseKey}")
                dmgSpec.damageOverlayKey?.let {
                    assertNotNull(worldManifest.resolve(it), "Missing damage overlay $it")
                }
            }

            if (typeKey == "wall") {
                for (lv in 1..5) {
                    for (hp in listOf(10000, 3000)) {
                        for (ax in listOf(true, false)) {
                            val connKey = EntitySpriteMapper.wallConnectorKey(lv, hp, ax)
                            assertNotNull(worldManifest.resolve(connKey), "Missing wall connector $connKey")
                        }
                    }
                }
            }
            if (typeKey == "ancient_gold_mine") {
                val ruined = EntitySpriteMapper.buildingSprites(
                    typeId = typeId, level = 0, hpBp = 0, wTiles = w, hTiles = h,
                    flags = EntitySpriteMapper.FLAG_RUINED, inBattle = false,
                )!!
                assertEquals("buildings/ancient_gold_mine/ruined", ruined.baseKey)
                assertNotNull(worldManifest.resolve(ruined.baseKey))
            }
            val rubble = EntitySpriteMapper.rubbleKey(w, h)
            assertNotNull(worldManifest.resolve(rubble), "Missing rubble $rubble")
            for (stage in 1..3) {
                val scaffold = EntitySpriteMapper.scaffoldKey(stage, w, h)
                assertNotNull(worldManifest.resolve(scaffold), "Missing scaffold $scaffold")
            }
        }
        assertEquals(15, seenTypeIds.size)

        // All 9 player combat units x 3 tiers x 4/3/2 keyframes
        for (unitTypeId in 1..9) {
            for (lv in listOf(1, 3, 5)) {
                for ((anim, frames) in listOf("walk" to 4, "attack" to 3, "knockback" to 2)) {
                    for (f in 0 until frames) {
                        val key = EntitySpriteMapper.unitAnimationKey(unitTypeId, lv, anim, f)!!
                        val reg = unitsManifest.resolve(key)
                        assertNotNull(reg, "Missing unit key $key")
                        assertEquals(frames, reg!!.frameCount, "Frame budget mismatch on $key")
                    }
                }
            }
        }

        // All 5 civilian classes (101..105) x 4/3/2 keyframes
        for (civId in 101..105) {
            for ((anim, frames) in listOf("walk" to 4, "work" to 3, "flee" to 2)) {
                for (f in 0 until frames) {
                    val key = EntitySpriteMapper.unitAnimationKey(civId, 1, anim, f)!!
                    val reg = unitsManifest.resolve(key)
                    assertNotNull(reg, "Missing civilian key $key")
                    assertEquals(frames, reg!!.frameCount, "Frame budget mismatch on $key")
                }
            }
        }

        // All 8 monsters/bosses (1..8) x 4/3/2 keyframes
        for (monId in 1..8) {
            for ((anim, frames) in listOf("walk" to 4, "attack" to 3, "knockback" to 2)) {
                for (f in 0 until frames) {
                    val key = EntitySpriteMapper.monsterAnimationKey(monId, anim, f)!!
                    val reg = unitsManifest.resolve(key)
                    assertNotNull(reg, "Missing monster key $key")
                    assertEquals(frames, reg!!.frameCount, "Frame budget mismatch on $key")
                }
            }
        }

        // Projectiles (1..5) and FX (1..5)
        for (pid in 1..5) {
            assertNotNull(worldManifest.resolve(EntitySpriteMapper.projectileKey(pid)!!))
        }
        for (fxId in 1..5) {
            assertNotNull(worldManifest.resolve(EntitySpriteMapper.fxKey(fxId)!!))
        }
        assertNotNull(worldManifest.resolve("projectiles_fx/fx_alert_bang"))
        assertNotNull(worldManifest.resolve("projectiles_fx/fx_repair_sparkle"))
        assertEquals("reserved", worldManifest.resolve("projectiles_fx/fx_campfire_0")!!.usage)
        assertEquals("reserved", worldManifest.resolve("projectiles_fx/fx_campfire_1")!!.usage)

        // UI icons, textures, crests, portraits, aliases & backgrounds
        for (unitId in 1..9) {
            val uName = EntitySpriteMapper.playerUnitName(unitId)!!
            assertNotNull(uiManifest.resolve(uName), "Missing UI portrait alias for $uName")
        }
        for (civId in 101..105) {
            val cName = EntitySpriteMapper.civilianName(civId)!!
            assertNotNull(uiManifest.resolve(cName), "Missing UI portrait alias for $cName")
        }
        for (monId in 1..8) {
            val mName = EntitySpriteMapper.monsterName(monId)!!
            assertNotNull(uiManifest.resolve(mName), "Missing UI portrait alias for $mName")
        }
        for (crest in listOf("shield_01", "axe_01", "crown_01", "wolf_01", "tower_01", "flame_01")) {
            assertNotNull(uiManifest.resolve("ui/crests/crest_$crest"))
        }
        for (bg in listOf("ui/backgrounds/splash_siege_bg", "ui/backgrounds/campaign_world_map_bg")) {
            val reg = uiManifest.resolve(bg)
            assertNotNull(reg, "Missing background $bg")
            assertTrue(File(assetsDir, reg!!.file!!).isFile)
        }
    }

    @Test
    fun `sha256 asset manifest matches all files on disk`() {
        val root = locateRepoRoot()
        val shaFile = File(root, "tools/asset_manifest.sha256")
        assertTrue(shaFile.isFile)
        val lines = shaFile.readLines().filter { it.isNotBlank() }
        assertTrue(lines.size > 500)
        val digest = MessageDigest.getInstance("SHA-256")
        for (line in lines) {
            val parts = line.split("  ", limit = 2)
            assertEquals(2, parts.size, "Invalid manifest line: $line")
            val expectedHash = parts[0]
            val target = File(root, parts[1])
            assertTrue(target.isFile, "Manifest file missing: ${parts[1]}")
            val actualHash = digest.digest(target.readBytes()).joinToString("") { "%02x".format(it) }
            assertEquals(expectedHash, actualHash, "Hash mismatch for ${parts[1]}")
        }
    }
}
