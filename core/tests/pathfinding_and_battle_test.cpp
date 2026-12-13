#include <gtest/gtest.h>

#include <clashdev/battle.h>
#include <clashdev/config.h>
#include <clashdev/math.h>
#include <clashdev/pathfinding.h>

#include <algorithm>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

namespace clashdev {
namespace {

std::string readTextFile(const std::string& path) {
    std::ifstream in(path, std::ios::in | std::ios::binary);
    if (!in.is_open()) {
        return "";
    }
    std::ostringstream ss;
    ss << in.rdbuf();
    return ss.str();
}

GameConfig loadTestConfig() {
    const std::string assetsDir = CLASHDEV_ASSETS_DIR;
    return GameConfig::load(
        readTextFile(assetsDir + "/game_config.json"),
        readTextFile(assetsDir + "/campaign_levels.json"));
}

BattleBuildingInput makeBld(const std::string& id, const std::string& type, int32_t lv, int32_t x, int32_t y, const GameConfig& cfg) {
    BattleBuildingInput b;
    b.id = id;
    b.type = type;
    b.level = lv;
    b.grid_x = x;
    b.grid_y = y;
    b.max_hp = cfg.scaledHp(type, lv);
    b.current_hp = b.max_hp;
    return b;
}

TEST(PathfindingTest, EightDirectionNoCornerCuttingAndTwoPassWallBreaking) {
    Occupancy occ;
    // Block corner orthogonal neighbors around (10,10) -> (11,10) and (10,11) blocked
    occ.set(11, 10, 1);
    occ.set(10, 11, 1);

    TargetSpec target;
    target.x0 = 11;
    target.y0 = 11;
    target.w = 1;
    target.h = 1;
    target.range_mt = 500;  // must step onto (11,11) center to be <= 0.5 tiles

    const Path p = GridPathfinder::find(Tile{10, 10}, target, occ, false);
    ASSERT_TRUE(p.found);
    EXPECT_FALSE(p.hits_wall);
    // Must not step directly from (10,10) to (11,11) because (11,10) and (10,11) are blocked!
    for (size_t i = 1; i < p.steps.size(); ++i) {
        EXPECT_FALSE(p.steps[i - 1].x == 10 && p.steps[i - 1].y == 10 &&
                     p.steps[i].x == 11 && p.steps[i].y == 11);
    }

    // Fully enclose (20,20) in a 3x3 wall ring
    Occupancy walled;
    for (int32_t wy = 19; wy <= 21; ++wy) {
        for (int32_t wx = 19; wx <= 21; ++wx) {
            if (wx == 20 && wy == 20) {
                walled.set(wx, wy, 1);  // interior structure
            } else {
                walled.set(wx, wy, 2);  // wall
            }
        }
    }
    TargetSpec walledTarget;
    walledTarget.x0 = 20;
    walledTarget.y0 = 20;
    walledTarget.w = 1;
    walledTarget.h = 1;
    walledTarget.range_mt = 1000;

    // Pass 1 fails (completely blocked)
    const Path pass1 = GridPathfinder::find(Tile{15, 20}, walledTarget, walled, false);
    EXPECT_FALSE(pass1.found);

    // Pass 2 succeeds and identifies first wall tile on route (+60 wall cost)
    const Path pass2 = GridPathfinder::find(Tile{15, 20}, walledTarget, walled, true);
    ASSERT_TRUE(pass2.found);
    EXPECT_TRUE(pass2.hits_wall);
    EXPECT_EQ(pass2.first_wall, (Tile{19, 20}));
}

TEST(BattleTest, ClassMultipliersPierceSpartanShieldAndMortarRules) {
    const GameConfig cfg = loadTestConfig();

    // 1) Spearman (base_dmg 20) vs Light Cavalry (armor 0.15) -> 1.5x cavalry bonus = 30 -> 85% = 25.5 -> 26
    // Verify via a 1v1 controlled skirmish setup
    {
        BattleSetup setup;
        setup.battle_id = "test_spearman_vs_cav";
        setup.mode = BattleMode::LanAttack;
        setup.seed = 100;
        setup.has_terrain_blocks = false;
        setup.defender_buildings.push_back(makeBld("bld_th", "town_hall", 1, 18, 18, cfg));

        TroopState cav;
        cav.id = "u_def_1";
        cav.type = "light_cavalry";
        cav.level = 1;
        cav.current_hp = cfg.scaledUnitHp("light_cavalry", 1);
        setup.defender_troops.push_back(cav);

        TroopState sp;
        sp.id = "u_atk_1";
        sp.type = "spearman";
        sp.level = 1;
        sp.current_hp = cfg.scaledUnitHp("spearman", 1);
        setup.attacker_troops.push_back(sp);

        BattleSim sim = BattleSim::create(cfg, setup);
        // Drop Spearman adjacent to defender's home tile (let defender step 1 tick or check home tile)
        const auto homeTiles = BattleSim::computeHomeTiles(cfg, setup.defender_buildings, 1);
        ASSERT_EQ(homeTiles.size(), 1u);
        sim.command(BattleCommand{
            BattleCommand::Type::DeployUnit,
            "u_atk_1",
            (homeTiles[0].x - 1) * 1000 + 500,
            homeTiles[0].y * 1000 + 500,
            0});

        int32_t minCavHp = cav.current_hp;
        for (int i = 0; i < 30; ++i) {
            sim.step();
            for (const auto& u : sim.units()) {
                if (u.source_id == "u_def_1") {
                    minCavHp = std::min(minCavHp, u.hp);
                }
            }
            if (minCavHp < cav.current_hp) break;
        }
        // Expected single spearman hit = mul_bp(mul_bp(20, 15000), 10000 - 1500) = mul_bp(30, 8500) = 26
        EXPECT_EQ(cav.current_hp - minCavHp, 26);
    }

    // 2) Crossbowman armor pierce (2500 bp) vs Knight (4000 bp armor) -> eff_armor = 1500 bp -> 36 * 0.85 = 31
    {
        BattleSetup setup;
        setup.battle_id = "test_xbow_pierce";
        setup.mode = BattleMode::LanAttack;
        setup.seed = 101;
        setup.has_terrain_blocks = false;
        setup.defender_buildings.push_back(makeBld("bld_th", "town_hall", 1, 18, 18, cfg));

        TroopState kn;
        kn.id = "u_def_1";
        kn.type = "knight";
        kn.level = 1;
        kn.current_hp = cfg.scaledUnitHp("knight", 1);
        setup.defender_troops.push_back(kn);

        TroopState xb;
        xb.id = "u_atk_1";
        xb.type = "crossbowman";
        xb.level = 1;
        xb.current_hp = cfg.scaledUnitHp("crossbowman", 1);
        setup.attacker_troops.push_back(xb);

        BattleSim sim = BattleSim::create(cfg, setup);
        const auto homeTiles = BattleSim::computeHomeTiles(cfg, setup.defender_buildings, 1);
        // Place within 6 tiles range
        sim.command(BattleCommand{
            BattleCommand::Type::DeployUnit,
            "u_atk_1",
            (homeTiles[0].x - 4) * 1000 + 500,
            homeTiles[0].y * 1000 + 500,
            0});

        int32_t minKnHp = kn.current_hp;
        for (int i = 0; i < 40; ++i) {
            sim.step();
            for (const auto& u : sim.units()) {
                if (u.source_id == "u_def_1") minKnHp = std::min(minKnHp, u.hp);
            }
            if (minKnHp < kn.current_hp) break;
        }
        EXPECT_EQ(kn.current_hp - minKnHp, 31);
    }

    // 3) Spartan 180-deg frontal shield block (6500 bp on ranged projectile from front)
    // Archer (18 dmg) vs Spartan (3000 bp armor -> 18*0.7 = 13 dmg normal; frontal block -> mul_bp(13, 6500) = 8 dmg)
    {
        BattleSetup setup;
        setup.battle_id = "test_spartan_shield";
        setup.mode = BattleMode::LanAttack;
        setup.seed = 102;
        setup.has_terrain_blocks = false;
        setup.defender_buildings.push_back(makeBld("bld_th", "town_hall", 1, 18, 18, cfg));

        TroopState spt;
        spt.id = "u_def_1";
        spt.type = "spartan";
        spt.level = 1;
        spt.current_hp = cfg.scaledUnitHp("spartan", 1);
        setup.defender_troops.push_back(spt);

        TroopState arc;
        arc.id = "u_atk_1";
        arc.type = "archer";
        arc.level = 1;
        arc.current_hp = cfg.scaledUnitHp("archer", 1);
        setup.attacker_troops.push_back(arc);

        BattleSim sim = BattleSim::create(cfg, setup);
        const auto homeTiles = BattleSim::computeHomeTiles(cfg, setup.defender_buildings, 1);
        sim.command(BattleCommand{
            BattleCommand::Type::DeployUnit,
            "u_atk_1",
            (homeTiles[0].x - 4) * 1000 + 500,
            homeTiles[0].y * 1000 + 500,
            0});

        int32_t firstHitDmg = 0;
        for (int i = 0; i < 40; ++i) {
            sim.step();
            for (const auto& u : sim.units()) {
                if (u.source_id == "u_def_1" && u.hp < spt.current_hp) {
                    firstHitDmg = spt.current_hp - u.hp;
                    break;
                }
            }
            if (firstHitDmg > 0) break;
        }
        EXPECT_EQ(firstHitDmg, 8);
    }

    // 4) Mortar 4.0-tile blind spot + splash + knockback on low-armor units (Goblin Raider) vs immunity (Orc Brute)
    {
        BattleSetup setup;
        setup.battle_id = "test_mortar_blindspot";
        setup.mode = BattleMode::Raid;
        setup.seed = 103;
        setup.has_terrain_blocks = false;
        setup.defender_buildings.push_back(makeBld("bld_th", "town_hall", 3, 2, 2, cfg));
        setup.defender_buildings.push_back(makeBld("bld_mortar", "mortar", 1, 18, 18, cfg));  // center ~19.5, 19.5
        // Anchor goblin_raider onto a nearby resource building so it does not sprint out of shell splash
        setup.defender_buildings.push_back(makeBld("bld_farm_bait", "farm", 3, 28, 18, cfg));

        // Spawn 1 monster inside blind spot (< 4.0 tiles, say at 21, 19) -> Mortar MUST ignore it
        BattleMonsterSpawn closeMonster;
        closeMonster.id = "m_close";
        closeMonster.type = "goblin_raider";
        closeMonster.level = 1;
        closeMonster.x_mt = 21500;
        closeMonster.y_mt = 19500;
        closeMonster.spawn_tick = 0;
        setup.monster_spawns.push_back(closeMonster);

        // Spawn goblin_raider (armor 0 -> knockback) and orc_brute (heavy + armor 3500 -> no knockback) at ~6 tiles away
        BattleMonsterSpawn farGob;
        farGob.id = "m_gob";
        farGob.type = "goblin_raider";
        farGob.level = 1;
        farGob.x_mt = 27500;
        farGob.y_mt = 19500;
        farGob.spawn_tick = 0;
        setup.monster_spawns.push_back(farGob);

        BattleMonsterSpawn farOrc = farGob;
        farOrc.id = "m_orc";
        farOrc.type = "orc_brute";
        farOrc.x_mt = 28200;  // within 1.0 tile of farGob -> takes 100% splash (65 -> 35% armor = 42 dmg), NO knockback
        setup.monster_spawns.push_back(farOrc);

        BattleSim sim = BattleSim::create(cfg, setup);
        bool sawKnockbackOnGob = false;
        bool sawKnockbackOnOrc = false;
        for (int i = 0; i < 100; ++i) {
            sim.step();
            for (const auto& u : sim.units()) {
                if (u.source_id == "m_gob" && u.knockback_ticks > 0) sawKnockbackOnGob = true;
                if (u.source_id == "m_orc" && u.knockback_ticks > 0) sawKnockbackOnOrc = true;
            }
            if (sawKnockbackOnGob) break;
        }
        EXPECT_TRUE(sawKnockbackOnGob);
        EXPECT_FALSE(sawKnockbackOnOrc);
        // Also ensure mortar never targeted m_close directly on tick 1
        EXPECT_NE(sim.buildings()[1].target_entity_id, sim.units()[0].entity_id);
    }
}

TEST(BattleTest, HomeTileOrderAndGoldenDeterminismSeed42) {
    const GameConfig cfg = loadTestConfig();

    // HomeTile(i) ordering check around TH (18,18) 4x4: Chebyshev distance 3..6, y asc, x asc
    std::vector<BattleBuildingInput> thOnly{makeBld("bld_th", "town_hall", 2, 18, 18, cfg)};
    const auto tiles = BattleSim::computeHomeTiles(cfg, thOnly, 5);
    ASSERT_EQ(tiles.size(), 5u);
    EXPECT_EQ(tiles[0], (Tile{15, 15}));
    EXPECT_EQ(tiles[1], (Tile{16, 15}));
    EXPECT_EQ(tiles[2], (Tile{17, 15}));

    // Determinism Golden Battle (seed=42, repeated runs must match byte-for-byte / exact hash)
    auto runGolden = [&]() -> BattleResult {
        BattleSetup setup;
        setup.battle_id = "golden_seed_42";
        setup.mode = BattleMode::Campaign;
        setup.seed = 42ULL;
        setup.difficulty_tier = 2;
        setup.duration_cap_sec = 180;
        setup.town_hall_level = 3;
        setup.has_terrain_blocks = false;

        setup.defender_buildings.push_back(makeBld("e_tent", "command_tent", 1, 18, 18, cfg));
        setup.defender_buildings.push_back(makeBld("e_twr_1", "archer_tower", 2, 15, 17, cfg));
        setup.defender_buildings.push_back(makeBld("e_can_1", "cannon", 2, 22, 18, cfg));
        setup.defender_buildings.push_back(makeBld("e_hut_1", "hut", 1, 14, 21, cfg));
        for (int wx = 17; wx <= 21; ++wx) {
            setup.defender_buildings.push_back(makeBld("e_w_" + std::to_string(wx), "wall", 2, wx, 16, cfg));
        }

        // Garrison monsters
        setup.monster_spawns.push_back(BattleMonsterSpawn{"g_1", "orc_brute", 2, 19500, 14500, 0, true});
        setup.monster_spawns.push_back(BattleMonsterSpawn{"g_2", "goblin_slinger", 2, 16500, 15500, 0, true});

        setup.include_attacker_hero = true;
        setup.attacker_hero.id = "hero_01";
        setup.attacker_hero.level = 3;
        setup.attacker_hero.current_hp = cfg.scaledHeroHp(3);

        for (int i = 0; i < 4; ++i) {
            TroopState t;
            t.id = "u_" + std::to_string(101 + i);
            t.type = (i < 2) ? "spartan" : "crossbowman";
            t.level = 2;
            t.current_hp = cfg.scaledUnitHp(t.type, t.level);
            setup.attacker_troops.push_back(t);
        }

        BattleSim sim = BattleSim::create(cfg, setup);
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "hero_01", 1500, 18500, 0});
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_101", 1500, 17500, 2});
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_102", 1500, 19500, 4});
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_103", 500, 17500, 6});
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_104", 500, 19500, 8});
        sim.command(BattleCommand{BattleCommand::Type::UseHeroRally, "", 0, 0, 120});

        while (!sim.isEnded()) {
            sim.step();
        }
        GameState dummy;
        dummy.town_hall_level = 3;
        return sim.buildResult(dummy, cfg);
    };

    const BattleResult r1 = runGolden();
    const BattleResult r2 = runGolden();
    EXPECT_EQ(r1.state_hash, 0x32de43873ba02236ULL);  // 3665441394826158646
    EXPECT_EQ(r1.state_hash, r2.state_hash);
    EXPECT_EQ(r1.ticks, 455);
    EXPECT_EQ(r1.destruction_pct, 100);
    EXPECT_EQ(r1.stars, 3);
    EXPECT_EQ(r1.stars, r2.stars);
}

TEST(BattleTest, MortarProjectileRespectsSpartanFrontalShield) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    auto runMortarVsSpartan = [&](bool decoyEastMortar) -> int32_t {
        BattleSetup setup;
        setup.mode = BattleMode::Campaign;
        setup.seed = 99ULL;
        setup.duration_cap_sec = 20;
        setup.town_hall_level = 3;
        setup.has_terrain_blocks = false;
        setup.defender_buildings = {
            makeBld("m_1", "mortar", 1, 12, 15, cfg)
        };
        if (decoyEastMortar) {
            // Closer defense east of Spartan inside decoy's 4.0-tile blind spot -> Spartan walks East (back to m_1)
            setup.defender_buildings.push_back(makeBld("m_2", "mortar", 1, 21, 15, cfg));
        }
        TroopState sp;
        sp.id = "u_spartan";
        sp.type = "spartan";
        sp.level = 1;
        sp.current_hp = cfg.scaledUnitHp("spartan", 1);
        setup.attacker_troops.push_back(sp);

        BattleSim sim = BattleSim::create(cfg, setup);
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_spartan", 19500, 15500, 0});

        for (int i = 0; i < 45 && !sim.isEnded(); ++i) {
            sim.step();
        }
        for (const auto& u : sim.units()) {
            if (u.type == "spartan") {
                return u.max_hp - u.hp;
            }
        }
        return -1;
    };

    const int32_t dmgFacingMortar = runMortarVsSpartan(false);
    const int32_t dmgBackToMortar = runMortarVsSpartan(true);
    EXPECT_GT(dmgFacingMortar, 0);
    EXPECT_GT(dmgBackToMortar, dmgFacingMortar);
}

}  // namespace
}  // namespace clashdev
