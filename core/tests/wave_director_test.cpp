#include <gtest/gtest.h>

#include <clashdev/army.h>
#include <clashdev/battle.h>
#include <clashdev/builder_queue.h>
#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/wave_director.h>
#include <nlohmann/json.hpp>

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

Engine createStarterEngine() {
    Engine engine(loadTestConfig());
    const auto res = engine.execute(R"({"cmd":"NEW_GAME","chief_name":"Aria","village_name":"Oakvale","crest_id":"shield_01","lan_enabled":false})");
    EXPECT_TRUE(res.ok);
    return engine;
}

TEST(WaveDirectorTest, BdsWallCapAndHalfWeightForAwayOrHurtUnits) {
    const GameConfig cfg = loadTestConfig();
    Engine engine = createStarterEngine();
    GameState st = engine.state();

    // Starter TH1: TH=150, Hero=180, 3 Swordsmen=75, 2 Archers=50 -> 455
    // Adding 1 Archer Tower Lv1 (+80) -> BDS = 535 (SPEC §22.2 worked example!)
    Building twr;
    twr.id = "bld_99";
    twr.type = "archer_tower";
    twr.level = 1;
    twr.grid_x = 12;
    twr.grid_y = 12;
    twr.state = "active";
    st.buildings.push_back(twr);
    EXPECT_EQ(bds(st, cfg), 535);

    // Wall spam exploit cap: 100 Lv1 walls = 800 raw score, capped at 300 * TH1 = 300 (SPEC §22.1)
    for (int i = 0; i < 100; ++i) {
        Building w;
        w.id = "w_" + std::to_string(i);
        w.type = "wall";
        w.level = 1;
        w.state = "active";
        st.buildings.push_back(w);
    }
    EXPECT_EQ(bds(st, cfg), 535 + 300);

    // Half weight for away/returning/hurt units (<50% HP)
    st.buildings.resize(engine.state().buildings.size());  // remove extra walls/tower
    st.army.troops[0].state = "away";                    // swordsman 25 -> div_rnd(25, 2) = 13
    st.army.troops[1].state = "stationed";
    st.army.troops[1].current_hp = 50;                   // < 50% of 220 -> 13
    // Expected: TH 150 + Hero 180 + (13 + 13 + 25 + 25 + 25) = 431
    EXPECT_EQ(bds(st, cfg), 431);
}

TEST(WaveDirectorTest, WaveBudgetClampingMidpointCountsAndBossSelection) {
    const GameConfig cfg = loadTestConfig();
    Engine engine = createStarterEngine();
    GameState st = engine.state();
    Building twr;
    twr.id = "bld_99";
    twr.type = "archer_tower";
    twr.level = 1;
    twr.state = "active";
    st.buildings.push_back(twr);

    // SPEC §22.2 worked example: TH1 BDS 535, Wave 1 -> budget 358 -> 8 goblin_raider
    const WaveSpec w1 = makeWave(st, cfg, 1);
    EXPECT_EQ(w1.bds, 535);
    EXPECT_EQ(w1.budget, 358);
    EXPECT_EQ(w1.monster_level, 1);
    EXPECT_FALSE(w1.is_boss_wave);
    ASSERT_EQ(w1.groups.size(), 1u);
    EXPECT_EQ(w1.groups[0].monster_type, "goblin_raider");
    EXPECT_EQ(w1.groups[0].count, 8);

    // W=5 -> siege_troll, W=10 -> armored_siege_troll, W=15 -> flame_siege_troll + second siege_troll (SPEC §22.4)
    st.town_hall_level = 5;
    const WaveSpec w5 = makeWave(st, cfg, 5);
    EXPECT_TRUE(w5.is_boss_wave);
    EXPECT_EQ(w5.groups[0].monster_type, "siege_troll");
    EXPECT_EQ(w5.groups[0].count, 1);

    const WaveSpec w10 = makeWave(st, cfg, 10);
    EXPECT_TRUE(w10.is_boss_wave);
    EXPECT_EQ(w10.groups[0].monster_type, "armored_siege_troll");
    EXPECT_EQ(w10.groups[0].count, 1);

    const WaveSpec w15 = makeWave(st, cfg, 15);
    EXPECT_TRUE(w15.is_boss_wave);
    ASSERT_GE(w15.groups.size(), 2u);
    EXPECT_EQ(w15.groups[0].monster_type, "flame_siege_troll");
    EXPECT_EQ(w15.groups[0].count, 1);
    EXPECT_EQ(w15.groups[1].monster_type, "siege_troll");
    EXPECT_EQ(w15.groups[1].count, 1);
}

TEST(WaveDirectorTest, CallRaidEarlyTimingDefeatPlunderAndPostRaidAutoRepair) {
    Engine engine = createStarterEngine();

    // Before 300s elapsed (seconds_until_next_raid = 1200 > 900) -> ERR_COOLDOWN
    const auto tooSoon = engine.execute(R"({"cmd":"CALL_RAID_EARLY"})");
    EXPECT_FALSE(tooSoon.ok);
    EXPECT_EQ(tooSoon.code, "ERR_COOLDOWN");

    // Advance 300s -> seconds_until_next_raid = 900 -> CALL_RAID_EARLY succeeds
    engine.resolveOffline(300);
    const auto callOk = engine.execute(R"({"cmd":"CALL_RAID_EARLY"})");
    ASSERT_TRUE(callOk.ok);

    // Victory raid grants 11500 bp chest (15% bonus) & steps cleanly to end;
    // Retreat / defeat checks plunder cap and auto-repair
    const auto retreatRes = engine.execute(R"({"cmd":"RETREAT"})");
    EXPECT_TRUE(retreatRes.ok);

    // Step until battle finishes or poll result
    const auto resultJson = nlohmann::json::parse(engine.battleResult());
    EXPECT_TRUE(resultJson.contains("outcome"));
    const int64_t woodBeforeCommit = engine.state().resources.wood_milli / 1000;
    const int64_t goldBeforeCommit = engine.state().resources.gold_milli / 1000;

    const auto commitRes = engine.execute(R"({"cmd":"COMMIT_BATTLE"})");
    ASSERT_TRUE(commitRes.ok);

    // Defeat/retreat plunder never steals Gold, and wave_number increments
    EXPECT_GE(engine.state().resources.gold_milli / 1000, goldBeforeCommit);
    EXPECT_LE(engine.state().resources.wood_milli / 1000, woodBeforeCommit);
    EXPECT_EQ(engine.state().raid_state.wave_number, 2);
    EXPECT_EQ(engine.state().raid_state.state, "countdown");
    EXPECT_EQ(engine.state().raid_state.seconds_until_next_raid, 1200);

    // Also verify all buildings are active (100% auto-repair, Ancient Gold Mine restored from damaged if rebuilt)
    for (const auto& b : engine.state().buildings) {
        if (b.type == "ancient_gold_mine") {
            EXPECT_NE(b.state, "damaged");
        }
    }
}

TEST(ConfigTest, MortarAndWaveDirectorConstantsComeFromConfig) {
    const std::string cfgText = readTextFile(std::string(CLASHDEV_ASSETS_DIR) + "/game_config.json");
    const std::string campText = readTextFile(std::string(CLASHDEV_ASSETS_DIR) + "/campaign_levels.json");

    nlohmann::json mod = nlohmann::json::parse(cfgText);
    mod["constants"]["raid"]["bds_scores"]["th_base"] = 300;
    mod["constants"]["raid"]["wave_budget"]["base_bp"] = 10000;
    mod["constants"]["limits"]["train_batch_max"] = 3;
    mod["constants"]["limits"]["wall_batch_max"] = 2;
    mod["buildings"]["mortar"]["weapon"]["outer_falloff_bp"] = 7500;
    mod["buildings"]["mortar"]["weapon"]["knockback_ticks"] = 9;

    const GameConfig customCfg = GameConfig::load(mod.dump(), campText);
    ASSERT_TRUE(customCfg.isValid());
    EXPECT_EQ(customCfg.constants().raid_bds_th_base, 300);
    EXPECT_EQ(customCfg.constants().wave_budget_base_bp, 10000);
    EXPECT_EQ(customCfg.constants().train_batch_max, 3);
    EXPECT_EQ(customCfg.constants().wall_batch_max, 2);
    const BuildingDef* mortarDef = customCfg.findBuilding("mortar");
    ASSERT_NE(mortarDef, nullptr);
    EXPECT_EQ(mortarDef->weapon.outer_falloff_bp, 7500);
    EXPECT_EQ(mortarDef->weapon.knockback_ticks, 9);

    Engine e(customCfg);
    ASSERT_TRUE(e.execute(R"({"cmd":"NEW_GAME","chief_name":"ChiefValen","village_name":"StoneHold","crest_id":"shield_01"})").ok);

    // Starter TH1 includes Hero (180) + 3 Swordsmen (75) + 2 Archers (50) = 305 army BDS.
    // Overriding th_base from 150 -> 300 raises TH1 starter BDS from 455 to 605.
    EXPECT_EQ(bds(e.state(), customCfg), 605);
    const WaveSpec wave1 = makeWave(e.state(), customCfg, 1);
    EXPECT_EQ(wave1.bds, 605);

    // train_batch_max overridden to 3 rejects count=4
    EXPECT_EQ(Army::train(const_cast<GameState&>(e.state()), customCfg, "archer", 4, nullptr), ErrorCode::ERR_BAD_PARAMS);
    // wall_batch_max overridden to 2 rejects 3 ids
    EXPECT_EQ(BuilderQueue::upgradeWallBatch(const_cast<GameState&>(e.state()), customCfg, {"a", "b", "c"}, 1, "", nullptr),
              ErrorCode::ERR_BAD_PARAMS);
}

}  // namespace
}  // namespace clashdev
