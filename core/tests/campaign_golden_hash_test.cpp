#include <gtest/gtest.h>

#include <clashdev/battle.h>
#include <clashdev/config.h>

#include <fstream>
#include <sstream>
#include <string>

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

BattleSetup makeLevel10GoldenSetup(const GameConfig& cfg) {
    const CampaignLevelDef* lv10 = cfg.findCampaignLevel(10);
    EXPECT_NE(lv10, nullptr);

    BattleSetup setup;
    setup.battle_id = "golden_campaign_lv10_seed42";
    setup.mode = BattleMode::Campaign;
    setup.seed = 42ULL;
    setup.campaign_level_id = 10;
    setup.difficulty_tier = lv10 ? lv10->difficulty_tier : 2;
    setup.duration_cap_sec = cfg.constants().battle_duration_sec;
    setup.town_hall_level = 3;
    setup.has_terrain_blocks = false;

    if (lv10) {
        int32_t sIdx = 1;
        for (const auto& s : lv10->structures) {
            BattleBuildingInput bi;
            bi.id = "c_bld_" + std::to_string(sIdx++);
            bi.type = s.type;
            bi.level = s.level;
            bi.grid_x = s.x;
            bi.grid_y = s.y;
            bi.max_hp = cfg.scaledHp(s.type, s.level);
            bi.current_hp = bi.max_hp;
            setup.defender_buildings.push_back(bi);
        }
        int32_t wIdx = 1;
        for (const auto& wt : lv10->walls.tiles) {
            BattleBuildingInput bi;
            bi.id = "c_wall_" + std::to_string(wIdx++);
            bi.type = "wall";
            bi.level = lv10->walls.level;
            bi.grid_x = wt.first;
            bi.grid_y = wt.second;
            bi.max_hp = cfg.scaledHp("wall", lv10->walls.level);
            bi.current_hp = bi.max_hp;
            setup.defender_buildings.push_back(bi);
        }
        int32_t mIdx = 1;
        for (const auto& m : lv10->monsters) {
            BattleMonsterSpawn ms;
            ms.id = "c_mon_" + std::to_string(mIdx++);
            ms.type = m.type;
            ms.level = m.level;
            ms.x_mt = m.x * 1000 + 500;
            ms.y_mt = m.y * 1000 + 500;
            ms.spawn_tick = 0;
            ms.is_garrison = true;
            setup.monster_spawns.push_back(ms);
        }
    }

    setup.include_attacker_hero = true;
    setup.attacker_hero.id = "hero_01";
    setup.attacker_hero.level = 3;
    setup.attacker_hero.xp = cfg.cumulativeXpForLevel(3);
    setup.attacker_hero.current_hp = cfg.scaledHeroHp(3);
    setup.attacker_hero.state = "stationed";

    int32_t uId = 1;
    auto addTroops = [&](const std::string& type, int32_t lv, int32_t count) {
        for (int32_t i = 0; i < count; ++i) {
            TroopState t;
            t.id = "u_" + std::to_string(uId++);
            t.type = type;
            t.level = lv;
            t.xp = cfg.cumulativeXpForLevel(lv);
            t.current_hp = cfg.scaledUnitHp(type, lv);
            t.state = "stationed";
            setup.attacker_troops.push_back(t);
        }
    };
    addTroops("spartan", 3, 4);
    addTroops("swordsman", 3, 4);
    addTroops("crossbowman", 3, 4);
    addTroops("archer", 3, 4);

    return setup;
}

BattleResult runScriptedLevel10(const GameConfig& cfg) {
    BattleSim sim = BattleSim::create(cfg, makeLevel10GoldenSetup(cfg));
    // Scripted deployments across South & West deploy band + Hero Rally at tick 120
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "hero_01", 19500, 38500, 0});
    for (int32_t i = 1; i <= 16; ++i) {
        const std::string uid = "u_" + std::to_string(i);
        const int32_t xMt = (12 + (i % 10)) * 1000 + 500;
        const int32_t yMt = (i <= 8) ? 38500 : 39500;
        sim.command(BattleCommand{BattleCommand::Type::DeployUnit, uid, xMt, yMt, i * 2});
    }
    sim.command(BattleCommand{BattleCommand::Type::UseHeroRally, "", 0, 0, 120});

    while (!sim.isEnded()) {
        sim.step();
    }
    GameState dummyHome;
    dummyHome.town_hall_level = 3;
    return sim.buildResult(dummyHome, cfg);
}

TEST(CampaignGoldenHashTest, Level10Seed42ProducesIdenticalStateHashAcrossRuns) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    const BattleResult r1 = runScriptedLevel10(cfg);
    const BattleResult r2 = runScriptedLevel10(cfg);

    EXPECT_TRUE(r1.outcome == BattleOutcome::Victory || r1.outcome == BattleOutcome::Defeat);
    EXPECT_EQ(r1.state_hash, 0xb1718f7964857f25ULL);  // 12786158568621834021
    EXPECT_EQ(r1.state_hash, r2.state_hash);
    EXPECT_EQ(r1.ticks, 732);
    EXPECT_EQ(r1.ticks, r2.ticks);
    EXPECT_EQ(r1.destruction_pct, 100);
    EXPECT_EQ(r1.destruction_pct, r2.destruction_pct);
    EXPECT_EQ(r1.stars, 3);
    EXPECT_EQ(r1.stars, r2.stars);
    EXPECT_EQ(r1.unit_fates.size(), r2.unit_fates.size());
}

}  // namespace
}  // namespace clashdev
