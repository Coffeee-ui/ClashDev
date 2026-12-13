package dev.clashdev.game.render

/**
 * Pure-Kotlin lookup mapping verified CDRB records (SPEC §29.4, SRS §2.1–2.2)
 * cleanly to atlas sprite keys without per-frame allocations where avoidable.
 */
object EntitySpriteMapper {
    const val KIND_BUILDING = 1
    const val KIND_UNIT = 2
    const val KIND_MONSTER = 3
    const val KIND_PROJECTILE = 4
    const val KIND_FX = 5

    const val FLAG_SELECTED = 1
    const val FLAG_CONSTRUCTING = 2
    const val FLAG_RUINED = 4
    const val FLAG_BOSS = 16
    const val FLAG_ENRAGED = 32
    const val FLAG_RALLY_ACTIVE = 64

    const val ANCIENT_GOLD_MINE_TYPE_ID = 9
    const val WALL_TYPE_ID = 3
    const val ARCHER_TOWER_TYPE_ID = 10
    const val CANNON_TYPE_ID = 11
    const val MORTAR_TYPE_ID = 12
    const val FARM_TYPE_ID = 5
    const val FISHING_PORT_TYPE_ID = 6
    const val WOODCUTTER_TYPE_ID = 7
    const val MINER_TYPE_ID = 8

    fun unitTier(level: Int): Int = when {
        level <= 2 -> 1
        level <= 4 -> 2
        else -> 3
    }

    fun playerUnitName(typeId: Int): String? = when (typeId) {
        1 -> "hero"
        2 -> "swordsman"
        3 -> "knight"
        4 -> "spearman"
        5 -> "spartan"
        6 -> "archer"
        7 -> "crossbowman"
        8 -> "light_cavalry"
        9 -> "heavy_cavalry"
        else -> null
    }

    fun isRangedUnit(typeId: Int): Boolean = typeId == 6 || typeId == 7

    fun civilianName(typeId: Int): String? = when (typeId) {
        101 -> "chief"
        102 -> "builder"
        103 -> "farmer"
        104 -> "fisherman"
        105 -> "gold_miner"
        else -> null
    }

    fun isCivilian(kind: Int, typeId: Int): Boolean = kind == KIND_UNIT && typeId >= 100

    fun monsterName(typeId: Int): String? = when (typeId) {
        1 -> "goblin_raider"
        2 -> "goblin_slinger"
        3 -> "dire_wolf"
        4 -> "orc_brute"
        5 -> "siege_troll"
        6 -> "armored_siege_troll"
        7 -> "flame_siege_troll"
        8 -> "siege_titan"
        else -> null
    }

    fun projectileKey(typeId: Int): String? = when (typeId) {
        1 -> "projectiles_fx/proj_arrow"
        2 -> "projectiles_fx/proj_bolt"
        3 -> "projectiles_fx/proj_sling_stone"
        4 -> "projectiles_fx/proj_cannonball"
        5 -> "projectiles_fx/proj_mortar_shell"
        else -> null
    }

    fun fxKey(typeId: Int, flags: Int = 0, animFrame: Int = 0): String? = when (typeId) {
        1 -> "projectiles_fx/fx_shield_block"
        2 -> "projectiles_fx/fx_hit_spark"
        3 -> if ((flags and FLAG_BOSS) != 0) {
            "projectiles_fx/fx_boss_slam"
        } else {
            "projectiles_fx/fx_explosion_${animFrame.coerceIn(0, 2)}"
        }
        4 -> "projectiles_fx/fx_rally_aura"
        5 -> "projectiles_fx/fx_level_up_chevron"
        else -> null
    }

    fun buildingName(typeId: Int): String? = when (typeId) {
        1 -> "town_hall"
        2 -> "builder_hut"
        3 -> "wall"
        4 -> "barracks"
        5 -> "farm"
        6 -> "fishing_port"
        7 -> "woodcutter"
        8 -> "miner"
        9 -> "ancient_gold_mine"
        10 -> "archer_tower"
        11 -> "cannon"
        12 -> "mortar"
        13 -> "hut"
        14 -> "command_tent"
        15 -> "fortress_tent"
        else -> null
    }

    fun rubbleKey(wTiles: Int, hTiles: Int): String =
        when {
            wTiles >= 4 || hTiles >= 4 -> "buildings/shared_states/rubble_4x4"
            wTiles == 3 && hTiles == 2 -> "buildings/shared_states/rubble_3x2"
            wTiles >= 3 || hTiles >= 3 -> "buildings/shared_states/rubble_3x3"
            wTiles >= 2 || hTiles >= 2 -> "buildings/shared_states/rubble_2x2"
            else -> "buildings/shared_states/rubble_1x1"
        }

    fun scaffoldKey(stage: Int, wTiles: Int, hTiles: Int): String {
        val s = stage.coerceIn(1, 3)
        return when {
            wTiles >= 4 || hTiles >= 4 -> "buildings/shared_states/scaffold_stage_${s}_4x4"
            wTiles == 3 && hTiles == 2 -> "buildings/shared_states/scaffold_stage_${s}_3x2"
            wTiles >= 3 || hTiles >= 3 -> "buildings/shared_states/scaffold_stage_${s}_3x3"
            wTiles >= 2 || hTiles >= 2 -> "buildings/shared_states/scaffold_stage_${s}_2x2"
            else -> "buildings/shared_states/scaffold_stage_${s}_1x1"
        }
    }

    data class BuildingSpriteSpec(
        val baseKey: String,
        val damageOverlayKey: String? = null,
        val propOverlayKey: String? = null,
        val turretKey: String? = null,
        val muzzleFlashKey: String? = null,
    )

    fun buildingSprites(
        typeId: Int,
        level: Int,
        hpBp: Int,
        wTiles: Int,
        hTiles: Int,
        flags: Int,
        state: Int = 0,
        scaffoldStage: Int = 2,
        propFrame: Int = 0,
        turretDirIdx: Int = 0,
        turretFiring: Boolean = false,
        inBattle: Boolean = false,
    ): BuildingSpriteSpec? {
        val isConstructing = (flags and FLAG_CONSTRUCTING) != 0 || state == 1 || state == 2
        if (isConstructing) {
            return BuildingSpriteSpec(baseKey = scaffoldKey(scaffoldStage, wTiles, hTiles))
        }
        val isRuinedFlag = (flags and FLAG_RUINED) != 0 || state == 3
        if (typeId == ANCIENT_GOLD_MINE_TYPE_ID && (level <= 0 || (isRuinedFlag && !inBattle))) {
            return BuildingSpriteSpec(baseKey = "buildings/ancient_gold_mine/ruined")
        }
        if (hpBp <= 0 || isRuinedFlag) {
            return BuildingSpriteSpec(baseKey = rubbleKey(wTiles, hTiles))
        }

        val damaged = hpBp in 1..5000
        val lv = level.coerceIn(1, 5)
        val pf = propFrame and 1

        return when (typeId) {
            1 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/town_hall/damaged_lv$lv" else "buildings/town_hall/lv$lv",
                propOverlayKey = if (damaged) null else "buildings/town_hall/banner_$pf",
            )
            2 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/builder_hut/damaged_lv1" else "buildings/builder_hut/lv1",
            )
            3 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/wall/damaged_lv$lv" else "buildings/wall/lv$lv",
            )
            4 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/barracks/damaged_lv$lv" else "buildings/barracks/lv$lv",
            )
            5 -> BuildingSpriteSpec(
                baseKey = "buildings/farm/lv$lv",
                damageOverlayKey = if (damaged) "buildings/farm/damaged" else null,
                propOverlayKey = "buildings/farm/wheat_$pf",
            )
            6 -> BuildingSpriteSpec(
                baseKey = "buildings/fishing_port/lv$lv",
                damageOverlayKey = if (damaged) "buildings/fishing_port/damaged" else null,
                propOverlayKey = "buildings/fishing_port/skiff_$pf",
            )
            7 -> BuildingSpriteSpec(
                baseKey = "buildings/woodcutter/lv$lv",
                damageOverlayKey = if (damaged) "buildings/woodcutter/damaged" else null,
                propOverlayKey = "buildings/woodcutter/log_pile",
            )
            8 -> BuildingSpriteSpec(
                baseKey = "buildings/miner/lv$lv",
                damageOverlayKey = if (damaged) "buildings/miner/damaged" else null,
                propOverlayKey = "buildings/miner/stone_cart",
            )
            9 -> BuildingSpriteSpec(
                baseKey = "buildings/ancient_gold_mine/lv$lv",
                damageOverlayKey = if (damaged) "buildings/ancient_gold_mine/damaged" else null,
                propOverlayKey = "buildings/ancient_gold_mine/glint_$pf",
            )
            10 -> BuildingSpriteSpec(
                baseKey = "buildings/archer_tower/base_lv$lv",
                damageOverlayKey = if (damaged) "buildings/archer_tower/damaged" else null,
                turretKey = "buildings/archer_tower/turret_${if (turretFiring) 1 else 0}",
            )
            11 -> {
                val dir = ((turretDirIdx % 8) + 8) % 8
                BuildingSpriteSpec(
                    baseKey = "buildings/cannon/base_lv$lv",
                    damageOverlayKey = if (damaged) "buildings/cannon/damaged" else null,
                    turretKey = "buildings/cannon/barrel_dir$dir",
                    muzzleFlashKey = if (turretFiring) "buildings/cannon/barrel_fire_0" else null,
                )
            }
            12 -> BuildingSpriteSpec(
                baseKey = "buildings/mortar/base_lv$lv",
                damageOverlayKey = if (damaged) "buildings/mortar/damaged" else null,
                turretKey = "buildings/mortar/tube_${if (turretFiring) 1 else 0}",
            )
            13 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/campaign_enemy/damaged_hut" else "buildings/campaign_enemy/hut",
            )
            14 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/campaign_enemy/damaged_tent" else "buildings/campaign_enemy/command_tent",
            )
            15 -> BuildingSpriteSpec(
                baseKey = if (damaged) "buildings/campaign_enemy/damaged_tent" else "buildings/campaign_enemy/fortress_tent",
            )
            else -> null
        }
    }

    fun wallConnectorKey(level: Int, hpBp: Int, axisX: Boolean): String {
        val lv = level.coerceIn(1, 5)
        val dmg = if (hpBp in 1..5000) "damaged_" else ""
        val axis = if (axisX) "x" else "y"
        return "buildings/wall/${dmg}lv${lv}_seg_$axis"
    }

    fun unitAnimationKey(typeId: Int, level: Int, animState: String, frameIndex: Int): String? {
        val civ = civilianName(typeId)
        if (civ != null) {
            return "units_civilian/$civ/${animState}_$frameIndex"
        }
        val name = playerUnitName(typeId) ?: return null
        val tier = unitTier(level)
        return "units_player/$name/tier${tier}_${animState}_$frameIndex"
    }

    fun monsterAnimationKey(typeId: Int, animState: String, frameIndex: Int): String? {
        val name = monsterName(typeId) ?: return null
        return "units_monsters/$name/${animState}_$frameIndex"
    }
}
