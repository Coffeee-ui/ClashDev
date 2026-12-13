#include <gtest/gtest.h>

#include <clashdev/army.h>
#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/offline.h>
#include <nlohmann/json.hpp>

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

Engine createStarterEngine() {
    Engine engine(loadTestConfig());
    const auto res = engine.execute(R"({"cmd":"NEW_GAME","chief_name":"Aria","village_name":"Oakvale","crest_id":"shield_01","lan_enabled":false})");
    EXPECT_TRUE(res.ok);
    return engine;
}

TEST(ArmyTest, HousingFormulaAndTH5MaxAndUnlockGates) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    GameState st;
    Building b1;
    b1.id = "bld_barr_01";
    b1.type = "barracks";
    b1.level = 1;
    b1.state = "active";
    st.buildings.push_back(b1);
    EXPECT_EQ(Army::housingMax(st, cfg), 12);

    // Constructing barracks does not grant housing yet
    Building b2;
    b2.id = "bld_barr_02";
    b2.type = "barracks";
    b2.level = 1;
    b2.state = "constructing";
    st.buildings.push_back(b2);
    EXPECT_EQ(Army::housingMax(st, cfg), 12);

    // Two Lv5 completed Barracks = 72 housing (SPEC §20.1)
    st.buildings[0].level = 5;
    st.buildings[1].level = 5;
    st.buildings[1].state = "active";
    EXPECT_EQ(Army::housingMax(st, cfg), 72);

    // Unlock gates (SPEC §20.1): Lv1 Barracks cannot train Lv2 spartan or Lv3 knight
    st.buildings.pop_back();
    st.buildings[0].level = 1;
    st.resources.food_milli = 5000000;
    st.resources.wood_milli = 5000000;
    st.resources.gold_milli = 5000000;
    EXPECT_EQ(Army::train(st, cfg, "spartan", 1), ErrorCode::ERR_LOCKED);
    EXPECT_EQ(Army::train(st, cfg, "knight", 1), ErrorCode::ERR_LOCKED);

    // Lv1 swordsman succeeds
    EXPECT_EQ(Army::train(st, cfg, "swordsman", 1), ErrorCode::OK);
    EXPECT_EQ(Army::housingUsed(st, cfg), 1);

    // Housing full check: Lv1 Barracks has 5 queue slots; complete two batches then fill to 12
    EXPECT_EQ(Army::train(st, cfg, "archer", 4), ErrorCode::OK);
    Army::tickTraining(st, cfg, 120000);
    EXPECT_EQ(Army::train(st, cfg, "archer", 5), ErrorCode::OK);
    Army::tickTraining(st, cfg, 150000);
    EXPECT_EQ(Army::train(st, cfg, "archer", 2), ErrorCode::OK);
    EXPECT_EQ(Army::housingUsed(st, cfg), 12);
    EXPECT_EQ(Army::train(st, cfg, "swordsman", 1), ErrorCode::ERR_HOUSING_FULL);
}

TEST(ArmyTest, ShortestQueueDispatchAcrossBarracksAndTrainSpeedup) {
    Engine engine = createStarterEngine();

    // Give plenty of resources and add a 2nd active Barracks at Lv2 via loadSave round-trip
    const auto cfg = loadTestConfig();
    GameState st = engine.state();
    st.town_hall_level = 3;
    st.resources.wood_milli = 5000000;
    st.resources.food_milli = 5000000;
    st.resources.gold_milli = 5000000;
    std::string b1Id;
    for (auto& b : st.buildings) {
        if (b.type == "barracks") {
            b.level = 2;  // queue cap = 4 + 2 = 6, speedup 5% -> 9500 bp
            b1Id = b.id;
        }
    }
    ASSERT_FALSE(b1Id.empty());
    Building secondBarracks;
    secondBarracks.id = st.allocateId("bld_");
    secondBarracks.type = "barracks";
    secondBarracks.level = 2;
    secondBarracks.grid_x = 10;
    secondBarracks.grid_y = 10;
    secondBarracks.state = "active";
    st.buildings.push_back(secondBarracks);

    // Train 4 swordsmen -> should split 2 and 2 across the two shortest queues (lowest id first)
    std::vector<std::string> qIds;
    EXPECT_EQ(Army::train(st, cfg, "swordsman", 4, &qIds), ErrorCode::OK);
    ASSERT_EQ(qIds.size(), 4u);

    const std::string b2Id = secondBarracks.id;
    ASSERT_EQ(st.barracks_queues[b1Id].size(), 2u);
    ASSERT_EQ(st.barracks_queues[b2Id].size(), 2u);

    // Swordsman train_time_sec = 20s; Lv2 speedup 5% -> div_rnd(20 * 9500, 10000) = 19s = 19000ms
    EXPECT_EQ(st.barracks_queues[b1Id][0].remaining_ms, 19000);

    // Cancel unstarted (index 1) -> 100% refund vs head (index 0) -> 50% floor refund (SPEC §20.1)
    const int64_t foodBeforeCancel = st.resources.food_milli;
    ResourceBundle refund1;
    EXPECT_EQ(Army::cancelTrain(st, cfg, st.barracks_queues[b1Id][1].queue_id, &refund1), ErrorCode::OK);
    EXPECT_EQ(refund1.food, 40);
    EXPECT_EQ(refund1.wood, 20);
    EXPECT_EQ(st.resources.food_milli, foodBeforeCancel + 40000);

    ResourceBundle refund0;
    EXPECT_EQ(Army::cancelTrain(st, cfg, st.barracks_queues[b1Id][0].queue_id, &refund0), ErrorCode::OK);
    EXPECT_EQ(refund0.food, 20);
    EXPECT_EQ(refund0.wood, 10);
}

TEST(ArmyTest, TrainHeroGoldAndFinishNowCostsAndParallelHealing) {
    Engine engine = createStarterEngine();

    // Starter TH1 has max_unit_lv = 3 -> cumulative XP to Lv3 = 100 + 314 = 414 (SPEC §17.3)
    const auto r1 = engine.execute(R"({"cmd":"TRAIN_HERO_GOLD","gold":5})");
    ASSERT_TRUE(r1.ok);
    const auto heroQ1 = nlohmann::json::parse(engine.query("hero", "{}"));
    EXPECT_EQ(heroQ1["level"].get<int>(), 2);
    EXPECT_EQ(heroQ1["xp"].get<int64_t>(), 100);  // 5 * 20 = 100 -> Lv2 exact

    // Train to cap (needs 314 more XP = 16 Gold = 320 -> clamped at 414 XP, Lv3)
    const auto r2 = engine.execute(R"({"cmd":"TRAIN_HERO_GOLD","gold":20})");
    ASSERT_TRUE(r2.ok);
    const auto heroQ2 = nlohmann::json::parse(engine.query("hero", "{}"));
    EXPECT_EQ(heroQ2["level"].get<int>(), 3);
    EXPECT_EQ(heroQ2["xp"].get<int64_t>(), 414);

    // Already at TH1 max cap -> ERR_MAX_LEVEL
    const auto r3 = engine.execute(R"({"cmd":"TRAIN_HERO_GOLD","gold":1})");
    EXPECT_FALSE(r3.ok);
    EXPECT_EQ(r3.code, "ERR_MAX_LEVEL");

    // FINISH_NOW training (240 s/Gold -> Knight 60s -> 1 Gold; Heavy Cav / 241s -> 2 Gold)
    const GameConfig cfg = loadTestConfig();
    EXPECT_EQ(Army::trainGoldCost(240000, cfg), 1);
    EXPECT_EQ(Army::trainGoldCost(241000, cfg), 2);
    // FINISH_NOW hero_recovery (120 s/Gold -> 600s KO -> 5 Gold)
    EXPECT_EQ(Army::heroRecoveryGoldCost(600000, cfg), 5);

    GameState st = engine.state();
    st.resources.wood_milli = 5000000;
    st.resources.food_milli = 20000;  // 20 Food
    st.resources.gold_milli = 100000;
    st.army.hero.state = "recovering";
    st.army.hero.recovery_remaining_ms = 600000;
    int32_t goldSpent = 0;
    EXPECT_EQ(Army::finishHeroRecoveryNow(st, cfg, &goldSpent), ErrorCode::OK);
    EXPECT_EQ(goldSpent, 5);
    EXPECT_EQ(st.army.hero.state, "stationed");
    EXPECT_EQ(st.resources.gold_milli, 95000);

    // Parallel healing & heal_blocked resume (SPEC §20.6)
    // Starter swordsman train food = 40 -> 20% = 8 Food full heal.
    // Give 2 swordsmen 50% missing HP (heal cost = ceil(40 * 20 * 110 / (100 * 220)) = 4 Food each)
    // Set food to 5 Food so u_1 heals immediately and u_2 becomes heal_blocked
    st.army.troops.clear();
    TroopState t1;
    t1.id = "u_01";
    t1.type = "swordsman";
    t1.level = 1;
    t1.current_hp = 110;
    t1.state = "stationed";
    TroopState t2 = t1;
    t2.id = "u_02";
    st.army.troops.push_back(t1);
    st.army.troops.push_back(t2);
    st.resources.food_milli = 5000;  // 5 Food

    EXPECT_EQ(Army::startHealing(st, cfg, "u_01"), ErrorCode::OK);
    EXPECT_EQ(Army::startHealing(st, cfg, "u_02"), ErrorCode::OK);
    EXPECT_FALSE(st.army.troops[0].heal_blocked);
    EXPECT_EQ(st.army.troops[0].heal_remaining_ms, 60000);
    EXPECT_TRUE(st.army.troops[1].heal_blocked);
    EXPECT_EQ(st.resources.food_milli, 1000);

    // Tick 30s -> u_01 advances to 30s left, u_02 stays blocked at 60s
    Army::tickHealing(st, cfg, 30000);
    EXPECT_EQ(st.army.troops[0].heal_remaining_ms, 30000);
    EXPECT_EQ(st.army.troops[1].heal_remaining_ms, 60000);

    // Add Food -> u_02 unblocks on next tick and both advance in parallel
    st.resources.food_milli += 4000;
    Army::tickHealing(st, cfg, 30000);
    EXPECT_EQ(st.army.troops[0].state, "stationed");
    EXPECT_EQ(st.army.troops[0].current_hp, 220);
    EXPECT_FALSE(st.army.troops[1].heal_blocked);
    EXPECT_EQ(st.army.troops[1].heal_remaining_ms, 30000);
}

TEST(ArmyTest, OfflineResolverAdvancesTrainingHealingAndHeroRecovery) {
    Engine engine = createStarterEngine();
    GameState st = engine.state();
    const GameConfig cfg = loadTestConfig();

    st.resources.wood_milli = 500000;
    st.resources.food_milli = 500000;
    std::vector<std::string> qIds;
    ASSERT_EQ(Army::train(st, cfg, "swordsman", 2, &qIds), ErrorCode::OK);

    const int32_t unit0MaxHp = cfg.scaledUnitHp(st.army.troops[0].type, st.army.troops[0].level);
    st.army.troops[0].current_hp = unit0MaxHp / 2;  // 50% missing -> 60s heal
    ASSERT_EQ(Army::startHealing(st, cfg, st.army.troops[0].id), ErrorCode::OK);
    st.army.hero.state = "recovering";
    st.army.hero.recovery_remaining_ms = 600000;

    // Resolve 700s offline
    const OfflineSummary sum = OfflineResolver::resolve(st, cfg, 700);
    EXPECT_EQ(sum.troops_trained, 2);
    EXPECT_EQ(sum.troops_healed, 1);
    EXPECT_EQ(st.army.troops.size(), 7u);  // 5 starter + 2 trained
    EXPECT_EQ(st.army.troops[0].state, "stationed");
    EXPECT_EQ(st.army.troops[0].current_hp, unit0MaxHp);
    EXPECT_EQ(st.army.hero.state, "stationed");
    EXPECT_EQ(st.army.hero.recovery_remaining_ms, 0);
}

}  // namespace
}  // namespace clashdev
