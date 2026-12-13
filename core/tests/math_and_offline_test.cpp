#include <gtest/gtest.h>

#include <clashdev/builder_queue.h>
#include <clashdev/config.h>
#include <clashdev/economy.h>
#include <clashdev/engine.h>
#include <clashdev/math.h>
#include <clashdev/offline.h>
#include <clashdev/state.h>
#include <clashdev/tables.h>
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
    const std::string cfgJson = readTextFile(assetsDir + "/game_config.json");
    const std::string campJson = readTextFile(assetsDir + "/campaign_levels.json");
    return GameConfig::load(cfgJson, campJson);
}

TEST(MathCoreTest, IntegerHelpersAndIsqrt64) {
    EXPECT_EQ(mul_bp(150, 16500), 248);
    EXPECT_EQ(mul_bp(180, 16500), 297);
    EXPECT_EQ(mul_bp(100, 10000), 100);
    EXPECT_EQ(mul_bp(1, 5000), 1);  // half up

    EXPECT_EQ(div_rnd(10, 4), 3);   // 2.5 -> 3
    EXPECT_EQ(div_rnd(9, 4), 2);    // 2.25 -> 2
    EXPECT_EQ(div_rnd(0, 5), 0);

    EXPECT_EQ(ceil_div(0, 300), 0);
    EXPECT_EQ(ceil_div(1, 300), 1);
    EXPECT_EQ(ceil_div(300, 300), 1);
    EXPECT_EQ(ceil_div(301, 300), 2);

    EXPECT_EQ(sqr(12), 144);
    EXPECT_EQ(sqr(-5), 25);

    EXPECT_EQ(isqrt64(0), 0u);
    EXPECT_EQ(isqrt64(1), 1u);
    EXPECT_EQ(isqrt64(2), 1u);
    EXPECT_EQ(isqrt64(3), 1u);
    EXPECT_EQ(isqrt64(4), 2u);
    EXPECT_EQ(isqrt64(99), 9u);
    EXPECT_EQ(isqrt64(100), 10u);
    EXPECT_EQ(isqrt64(1000000000000ULL), 1000000u);
    EXPECT_EQ(isqrt64(1ULL << 62), 1u << 31);
}

TEST(MathCoreTest, SplitMix64RngDeterministic) {
    Rng a{123456789ULL};
    Rng b{123456789ULL};
    for (int i = 0; i < 64; ++i) {
        EXPECT_EQ(a.next(), b.next());
    }
    Rng c{42ULL};
    for (int i = 0; i < 100; ++i) {
        uint32_t r = c.range(3);
        EXPECT_LT(r, 3u);
    }
}

TEST(MathCoreTest, FrozenTablesMatchConfigJson) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    const auto& tables = cfg.tables();
    ASSERT_EQ(tables.hp_scale_bp.size(), 12u);
    ASSERT_EQ(tables.dmg_scale_bp.size(), 12u);
    ASSERT_EQ(tables.wall_hp_scale_bp.size(), 12u);
    ASSERT_EQ(tables.bds_defense_bp.size(), 12u);
    ASSERT_EQ(tables.bds_wall_bp.size(), 12u);
    ASSERT_EQ(tables.bds_unit_bp.size(), 12u);
    ASSERT_EQ(tables.bds_hero_bp.size(), 12u);
    ASSERT_EQ(tables.cost_scale_bp.size(), 10u);
    ASSERT_EQ(tables.time_scale_milli.size(), 10u);
    ASSERT_EQ(tables.xp_next.size(), 11u);
    ASSERT_EQ(tables.builder_speed_bp.size(), 6u);

    for (size_t i = 0; i < 12; ++i) {
        EXPECT_EQ(tables.hp_scale_bp[i], HP_SCALE[i]);
        EXPECT_EQ(tables.dmg_scale_bp[i], DMG_SCALE[i]);
        EXPECT_EQ(tables.wall_hp_scale_bp[i], WALL_HP_SCALE[i]);
        EXPECT_EQ(tables.bds_defense_bp[i], BDS_DEFENSE_BP[i]);
        EXPECT_EQ(tables.bds_wall_bp[i], BDS_WALL_BP[i]);
        EXPECT_EQ(tables.bds_unit_bp[i], BDS_UNIT_BP[i]);
        EXPECT_EQ(tables.bds_hero_bp[i], BDS_HERO_BP[i]);
    }
    for (size_t i = 0; i < 10; ++i) {
        EXPECT_EQ(tables.cost_scale_bp[i], COST_SCALE[i]);
        EXPECT_EQ(tables.time_scale_milli[i], TIME_SCALE_MILLI[i]);
    }
    for (size_t i = 0; i < 11; ++i) {
        EXPECT_EQ(tables.xp_next[i], XP_NEXT[i]);
    }
    for (size_t i = 0; i < 6; ++i) {
        EXPECT_EQ(tables.builder_speed_bp[i], BUILDER_SPEED_BP[i]);
    }

    // SPEC §17.3 builder speed table exact values
    EXPECT_EQ(BUILDER_SPEED_BP[0], 10000);
    EXPECT_EQ(BUILDER_SPEED_BP[1], 17654);
    EXPECT_EQ(BUILDER_SPEED_BP[2], 24617);
    EXPECT_EQ(BUILDER_SPEED_BP[3], 31167);
    EXPECT_EQ(BUILDER_SPEED_BP[4], 37424);
    EXPECT_EQ(BUILDER_SPEED_BP[5], 43459);
}

TEST(MathCoreTest, Spec19_2CostTimeHpTablesMatchConfig) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    // G5 & Archer Tower Lv1-5
    const ResourceCost at1 = cfg.scaledCost("archer_tower", 1);
    EXPECT_EQ(at1.wood, 150);
    EXPECT_EQ(at1.stone, 180);
    EXPECT_EQ(cfg.scaledBuildTimeSec("archer_tower", 1), 90);
    EXPECT_EQ(cfg.scaledHp("archer_tower", 1), 450);

    const ResourceCost at2 = cfg.scaledCost("archer_tower", 2);
    EXPECT_EQ(at2.wood, 248);
    EXPECT_EQ(at2.stone, 297);
    EXPECT_EQ(cfg.scaledBuildTimeSec("archer_tower", 2), 313);
    EXPECT_EQ(cfg.scaledHp("archer_tower", 2), 531);

    // Town Hall Lv2-5
    const ResourceCost th5 = cfg.scaledCost("town_hall", 5);
    EXPECT_EQ(th5.wood, 3706);
    EXPECT_EQ(th5.stone, 2965);
    EXPECT_EQ(th5.food, 2224);
    EXPECT_EQ(th5.gold, 148);
    EXPECT_EQ(cfg.scaledBuildTimeSec("town_hall", 5), 10871);
    EXPECT_EQ(cfg.scaledHp("town_hall", 5), 2908);

    // Wall Lv1-5
    const ResourceCost w5 = cfg.scaledCost("wall", 5);
    EXPECT_EQ(w5.wood, 148);
    EXPECT_EQ(w5.stone, 74);
    EXPECT_EQ(cfg.scaledBuildTimeSec("wall", 5), 181);
    EXPECT_EQ(cfg.scaledHp("wall", 5), 977);

    // Builder Huts #2-#5 (§19.4)
    EXPECT_EQ(cfg.builderHutCost(2).wood, 330);
    EXPECT_EQ(cfg.builderHutCost(2).stone, 165);
    EXPECT_EQ(cfg.builderHutTimeSec(2), 1045);

    EXPECT_EQ(cfg.builderHutCost(5).wood, 1482);
    EXPECT_EQ(cfg.builderHutCost(5).stone, 741);
    EXPECT_EQ(cfg.builderHutTimeSec(5), 5436);
}

TEST(GoldenVectorTest, G1_G2_G3_WoodcutterForestEdgeOfflineProduction) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    auto makeWoodcutterState = []() {
        GameState st;
        st.town_hall_level = 1;
        Building wc;
        wc.id = "bld_wood_01";
        wc.type = "woodcutter";
        wc.level = 1;
        wc.grid_x = 14;
        wc.grid_y = 4;  // 8-adjacent to forest [0,0,39,3]
        wc.state = "active";
        st.buildings.push_back(wc);
        st.raid_state.state = "countdown";
        st.raid_state.seconds_until_next_raid = 1200;
        return st;
    };

    // Rate check: 120 * 1.20 = 144 Wood/h = 144,000 milli/h
    {
        GameState st = makeWoodcutterState();
        EXPECT_EQ(ratePerHourMilli(st, cfg, Resource::Wood), 144000);
    }

    // G1: dt = 3600s -> +144,000 milli Wood
    {
        GameState st = makeWoodcutterState();
        OfflineSummary sum = OfflineResolver::resolve(st, cfg, 3600);
        EXPECT_EQ(st.resources.wood_milli, 144000);
        EXPECT_EQ(st.resources.wood_rem, 0);
        EXPECT_EQ(sum.gained.wood_milli, 144000);
    }

    // G2: dt = 46800s (13h) -> 12h*144000 + 1h*144000*0.25 = 1,728,000 + 36,000 = 1,764,000
    {
        GameState st = makeWoodcutterState();
        OfflineSummary sum = OfflineResolver::resolve(st, cfg, 46800);
        EXPECT_EQ(st.resources.wood_milli, 1764000);
        EXPECT_EQ(sum.gained.wood_milli, 1764000);
    }

    // G3: dt = 100000s -> 1,728,000 + 432,000 + 0 = 2,160,000
    {
        GameState st = makeWoodcutterState();
        OfflineSummary sum = OfflineResolver::resolve(st, cfg, 100000);
        EXPECT_EQ(st.resources.wood_milli, 2160000);
        EXPECT_EQ(sum.gained.wood_milli, 2160000);
    }
}

TEST(GoldenVectorTest, G4_BuilderSpeedTickCounts600sProject) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    auto runTicksForBuilders = [&](int numBuilders) {
        GameState st;
        st.town_hall_level = 5;
        for (int i = 0; i < numBuilders; ++i) {
            Builder b;
            b.id = (i == 0) ? "chief" : ("b_" + std::to_string(i));
            b.type = (i == 0) ? "chief" : "builder";
            b.assigned_project_id = "proj_01";
            b.dispatch_wait_ms = 0;  // G4 measures pure work ticks once working
            st.builders.push_back(b);
        }

        Building farm;
        farm.id = "bld_farm_01";
        farm.type = "farm";
        farm.level = 1;
        farm.grid_x = 12;
        farm.grid_y = 22;
        farm.state = "upgrading";
        st.buildings.push_back(farm);

        ActiveProject proj;
        proj.project_id = "proj_01";
        proj.building_id = "bld_farm_01";
        proj.building_type = "farm";
        proj.action = "upgrade";
        proj.target_level = 2;
        proj.work_remaining_ms = 600000;
        proj.work_carry = 0;
        proj.desired_builders = numBuilders;
        for (const auto& b : st.builders) {
            proj.assigned_builder_ids.push_back(b.id);
        }
        proj.dispatch_wait_ms = 0;
        proj.paused = false;
        st.active_projects.push_back(proj);

        int ticks = 0;
        while (!st.active_projects.empty() && ticks < 20000) {
            ++ticks;
            BuilderQueue::tick(st, cfg, 50);
        }
        return ticks;
    };

    EXPECT_EQ(runTicksForBuilders(1), 12000);
    EXPECT_EQ(runTicksForBuilders(2), 6798);
    EXPECT_EQ(runTicksForBuilders(3), 4875);
    EXPECT_EQ(runTicksForBuilders(4), 3851);
    EXPECT_EQ(runTicksForBuilders(5), 3207);
    EXPECT_EQ(runTicksForBuilders(6), 2762);
}

TEST(GoldenVectorTest, G5_ArcherTowerLv2Cost) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    const ResourceCost cost = cfg.scaledCost("archer_tower", 2);
    EXPECT_EQ(cost.wood, 248);
    EXPECT_EQ(cost.stone, 297);
    EXPECT_EQ(cost.food, 0);
    EXPECT_EQ(cost.gold, 0);
}

TEST(OfflineResolverTest, PiecewiseGeneratorCompletionChangesRateMidAbsence) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine engine(cfg);
    auto r = engine.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Test",
        "village_name": "Test Keep",
        "crest_id": "shield_01"
    })");
    ASSERT_TRUE(r.ok);

    // Starter has: woodcutter (14,4) forest-adjacent active (144/hr), farm (12,22) active w/ farmer Lv1 (150/hr).
    // Place a Lv1 Stone Miner at (4,10) (takes 100s + 2s dispatch = 102s, cost 110W 30F).
    // While constructing (0..102s), Stone Miner produces 0.
    // After 102s, Stone Miner Lv1 produces 100,000 milli Stone/hr!
    auto placeRes = engine.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})");
    ASSERT_TRUE(placeRes.ok) << placeRes.code;

    // Resolve offline for 3702s: 102s building (0 stone) + 3600s active Stone Miner (100,000 milli stone)
    const nlohmann::json offlineRes = nlohmann::json::parse(engine.resolveOffline(3702));
    EXPECT_TRUE(offlineRes["show_modal"].get<bool>());
    EXPECT_EQ(offlineRes["gained"]["stone_milli"].get<int64_t>(), 100000);
    // Woodcutter Lv1 beside forest = 144,000 milli/hr for 3702s = 144000 * 3702 / 3600 = 148,080 milli
    EXPECT_EQ(offlineRes["gained"]["wood_milli"].get<int64_t>(), 148080);
    // Farm Lv1 + Farmer Lv1 = 150,000 milli/hr for 3702s = 150000 * 3702 / 3600 = 154,250 milli
    EXPECT_EQ(offlineRes["gained"]["food_milli"].get<int64_t>(), 154250);
}

TEST(OfflineResolverTest, MatchesLiveAdvanceSimulationAndPausesRaidAtReady) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine offlineEngine(cfg);
    Engine liveEngine(cfg);

    const std::string newGameCmd = R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Eq",
        "village_name": "Parity Keep",
        "crest_id": "wolf_01"
    })";
    ASSERT_TRUE(offlineEngine.execute(newGameCmd).ok);
    ASSERT_TRUE(liveEngine.execute(newGameCmd).ok);

    // Place a Lv1 Archer Tower (90s + 2s dispatch = 92s)
    const std::string placeTowerCmd = R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})";
    ASSERT_TRUE(offlineEngine.execute(placeTowerCmd).ok);
    ASSERT_TRUE(liveEngine.execute(placeTowerCmd).ok);

    // Place a Lv1 Stone Miner at (4,10) (2nd builder b_1, 100s + 2s dispatch = 102s)
    const std::string placeMinerCmd = R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})";
    ASSERT_TRUE(offlineEngine.execute(placeMinerCmd).ok);
    ASSERT_TRUE(liveEngine.execute(placeMinerCmd).ok);

    // Advance 1500s (25m, passes both build completions and 1200s raid countdown!)
    const int64_t totalSec = 1500;
    offlineEngine.resolveOffline(totalSec);

    // Step live engine in 1-second (1000ms) increments to match whole-second offline boundary
    for (int64_t s = 0; s < totalSec; ++s) {
        liveEngine.advance(1000);
    }

    const nlohmann::json offHud = nlohmann::json::parse(offlineEngine.query("hud", "{}"));
    const nlohmann::json liveHud = nlohmann::json::parse(liveEngine.query("hud", "{}"));

    EXPECT_EQ(offHud["resources"]["wood_milli"], liveHud["resources"]["wood_milli"]);
    EXPECT_EQ(offHud["resources"]["stone_milli"], liveHud["resources"]["stone_milli"]);
    EXPECT_EQ(offHud["resources"]["food_milli"], liveHud["resources"]["food_milli"]);
    EXPECT_EQ(offHud["resources"]["gold_milli"], liveHud["resources"]["gold_milli"]);

    // Raid timer reaches 0 and holds at "ready", never auto-starts
    EXPECT_EQ(offHud["raid"]["state"], "ready");
    EXPECT_EQ(offHud["raid"]["seconds_until_next_raid"].get<int>(), 0);
    EXPECT_EQ(liveHud["raid"]["state"], "ready");
    EXPECT_EQ(liveHud["raid"]["seconds_until_next_raid"].get<int>(), 0);
}

TEST(EconomyTest, AncientGoldMineMultiMinerFormula) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    GameState st;
    st.town_hall_level = 3;

    Building mine;
    mine.id = "bld_gold_mine";
    mine.type = "ancient_gold_mine";
    mine.level = 2;
    mine.grid_x = 4;
    mine.grid_y = 32;
    mine.state = "active";
    mine.assigned_worker_ids = {"w_gold_01", "w_gold_02"};
    st.buildings.push_back(mine);

    Worker w1;
    w1.id = "w_gold_01";
    w1.type = "gold_miner";
    w1.level = 1;
    w1.assigned_building_id = "bld_gold_mine";
    st.workers.push_back(w1);

    Worker w2;
    w2.id = "w_gold_02";
    w2.type = "gold_miner";
    w2.level = 2;
    w2.assigned_building_id = "bld_gold_mine";
    st.workers.push_back(w2);

    // SPEC §17.4:
    // miner1 Lv1 = mul_bp(12000, 10000) = 12000
    // miner2 Lv2 = mul_bp(12000, 12000) = 14400
    // sum = 26400; mine Lv2 bonus = 11000 bp -> mul_bp(26400, 11000) = 29040 milli/hr
    EXPECT_EQ(ratePerHourMilli(st, cfg, Resource::Gold), 29040);
}

}  // namespace
}  // namespace clashdev
