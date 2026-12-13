#include <gtest/gtest.h>

#include <clashdev/builder_queue.h>
#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/state.h>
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

Engine createStarterEngine(const GameConfig& cfg) {
    Engine e(cfg);
    auto r = e.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Build",
        "village_name": "Builder Keep",
        "crest_id": "axe_01"
    })");
    EXPECT_TRUE(r.ok);
    return e;
}

TEST(BuilderQueueTest, TerrainAndPlacementValidation) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine e = createStarterEngine(cfg);

    // Forest [0,0,39,3] -> ERR_BAD_TERRAIN
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":4,"y":1})").code,
              "ERR_BAD_TERRAIN");
    // Shore [4,36,35,37] for non-fishing-port -> ERR_BAD_TERRAIN
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":36})").code,
              "ERR_BAD_TERRAIN");
    // Gold vein [4,32,7,35] -> ERR_OVERLAP or ERR_BAD_TERRAIN (gold mine is there & reserved)
    {
        auto r = e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":4,"y":32})");
        EXPECT_FALSE(r.ok);
        EXPECT_TRUE(r.code == "ERR_BAD_TERRAIN" || r.code == "ERR_OVERLAP");
    }
    // Non-placeable types -> ERR_NOT_PLACEABLE
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"hut","x":10,"y":10})").code,
              "ERR_NOT_PLACEABLE");
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"command_tent","x":10,"y":10})").code,
              "ERR_NOT_PLACEABLE");
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"town_hall","x":10,"y":10})").code,
              "ERR_NOT_PLACEABLE");
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"ancient_gold_mine","x":10,"y":10})").code,
              "ERR_NOT_PLACEABLE");

    // Overlap with Town Hall at (18,18) 4x4 -> ERR_OVERLAP
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":19,"y":19})").code,
              "ERR_OVERLAP");

    // Stone Miner needs 8-adjacency to ROCK [0,10,3,25] -> (10,10) fails with ERR_NEEDS_QUARRY
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":10,"y":10})").code,
              "ERR_NEEDS_QUARRY");
    // Stone Miner at (4,10) is adjacent to rock x=3 -> succeeds!
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})").code, "OK");

    // Fishing Port must be in SHORE [4,36,35,37] and 8-adjacent to WATER [0,38,39,39] / [38,20,39,37]
    // On grass (10,10) -> ERR_NEEDS_COAST (SPEC §18.2 Rule 5)
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"fishing_port","x":10,"y":10})").code,
              "ERR_NEEDS_COAST");
    // On shore at (10,36) footprint 3x2 occupies y=36..37, adjacent to water y=38 -> succeeds!
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"fishing_port","x":10,"y":36})").code, "OK");
}

TEST(BuilderQueueTest, TownHallLimitsAndMoveBusy) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);

    // TH1 cannon limit is 0 -> ERR_LIMIT
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"cannon","x":10,"y":10})").code,
              "ERR_LIMIT");
    // TH1 already has 1 farm -> placing 2nd returns ERR_LIMIT
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"farm","x":10,"y":10})").code,
              "ERR_LIMIT");

    // Place 1 Archer Tower (TH1 cap = 1) -> OK, then 2nd -> ERR_LIMIT
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":14})").code,
              "ERR_LIMIT");

    // Cannot move a constructing building -> ERR_BUSY
    const nlohmann::json blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::string towerId;
    std::string farmId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "archer_tower") towerId = b["id"].get<std::string>();
        if (b["type"] == "farm") farmId = b["id"].get<std::string>();
    }
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "MOVE_BUILDING"}, {"id", towerId}, {"x", 8}, {"y", 10}}.dump()).code,
              "ERR_BUSY");

    // Active Farm CAN move instantaneously
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "MOVE_BUILDING"}, {"id", farmId}, {"x", 8}, {"y", 22}}.dump()).code,
              "OK");
}

TEST(BuilderQueueTest, QueueWaitingSlotsVsActiveAndCancelRefunds) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);

    // Starter has 2 builders (chief, b_1) and TH1 queue_slots = 1.
    // Give extra resources via offline or just use cheap walls/buildings.
    // Starter has 500W, 400S, 500F, 50G.
    // 1) Place Miner at (4,10): 110W, 30F -> active #1 (uses chief). Resources left: 390W, 400S, 470F.
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})").code, "OK");
    // 2) Place Archer Tower at (10,10): 150W, 180S -> active #2 (uses b_1). Resources left: 240W, 220S, 470F.
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})").code, "OK");

    nlohmann::json q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"].size(), 2u);
    EXPECT_EQ(q["upgrade_queue"].size(), 0u);
    EXPECT_EQ(q["waiting_count"], 0);
    EXPECT_EQ(q["queue_capacity"], 1);

    // 3) Place Fishing Port at (10,36): 180W, 60S -> both builders busy, goes into queue slot 1/1!
    // Resources left: 60W, 160S, 470F.
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"fishing_port","x":10,"y":36})").code, "OK");
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"].size(), 2u);
    EXPECT_EQ(q["upgrade_queue"].size(), 1u);
    EXPECT_EQ(q["waiting_count"], 1);

    // 4) Queue is now 1/1 -> placing a wall line fails with ERR_QUEUE_FULL
    EXPECT_EQ(e.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,20]]})").code, "ERR_QUEUE_FULL");

    // 5) Cancel queued Fishing Port -> 100% refund (back to 240W, 220S) and removes constructing building
    const std::string queuedId = q["upgrade_queue"][0]["queue_id"].get<std::string>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "CANCEL_PROJECT"}, {"project_id", queuedId}}.dump()).code, "OK");

    nlohmann::json hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["resources"]["wood_milli"].get<int64_t>(), 240000);
    EXPECT_EQ(hud["resources"]["stone_milli"].get<int64_t>(), 220000);

    // 6) Cancel active Archer Tower (cost 150W, 180S) -> 75% refund: floor(150*75/100)=112W, floor(180*75/100)=135S
    const std::string activeTowerProj = q["active_projects"][1]["project_id"].get<std::string>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "CANCEL_PROJECT"}, {"project_id", activeTowerProj}}.dump()).code, "OK");
    hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["resources"]["wood_milli"].get<int64_t>(), 352000);
    EXPECT_EQ(hud["resources"]["stone_milli"].get<int64_t>(), 355000);
}

TEST(BuilderQueueTest, MultiBuilderAddRemoveAndDispatchDelay) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);

    // Place Archer Tower (90s = 90000ms work) -> starts active with chief (2000ms dispatch wait)
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})").code, "OK");
    nlohmann::json q = nlohmann::json::parse(e.query("queue", "{}"));
    const std::string projId = q["active_projects"][0]["project_id"].get<std::string>();

    // Add idle b_1 to projId -> OK
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "ADD_BUILDER"}, {"project_id", projId}, {"builder_id", "b_1"}}.dump()).code,
              "OK");
    // Adding b_1 again fails with ERR_NO_FREE_BUILDER
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "ADD_BUILDER"}, {"project_id", projId}, {"builder_id", "b_1"}}.dump()).code,
              "ERR_NO_FREE_BUILDER");

    // Advance 2000ms -> dispatch wait clears, 0 work done yet
    e.advance(2000);
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"][0]["work_remaining_ms"].get<int64_t>(), 90000);

    // Advance 1000ms -> 2 builders at 17654 bp -> 1765 ms work subtracted
    e.advance(1000);
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"][0]["work_remaining_ms"].get<int64_t>(), 90000 - 1765);

    // Remove both builders -> project becomes paused and makes 0 progress
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "REMOVE_BUILDER"}, {"project_id", projId}, {"builder_id", "chief"}}.dump()).code,
              "OK");
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "REMOVE_BUILDER"}, {"project_id", projId}, {"builder_id", "b_1"}}.dump()).code,
              "OK");
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_TRUE(q["active_projects"][0]["paused"].get<bool>());
    e.advance(5000);
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"][0]["work_remaining_ms"].get<int64_t>(), 90000 - 1765);
}

TEST(BuilderQueueTest, TownHallDependencyChainingAndCascadeCancel) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);

    // Place Stone Miner at (4,10) and advance 10h offline to stockpile resources for TH2 (825W, 660S, 495F, 33G) + Farm Lv2 (198W, 66S)
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})").code, "OK");
    e.resolveOffline(36000);

    // Find TH and Farm ids
    const nlohmann::json blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::string thId, farmId, wcId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "town_hall") thId = b["id"].get<std::string>();
        if (b["type"] == "farm") farmId = b["id"].get<std::string>();
        if (b["type"] == "woodcutter") wcId = b["id"].get<std::string>();
    }

    // Upgrading Farm to Lv2 without TH upgrade at TH1 -> ERR_TH_REQUIRED
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", farmId}}.dump()).code,
              "ERR_TH_REQUIRED");

    // Start TH1 -> TH2 upgrade (uses chief)
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", thId}}.dump()).code, "OK");
    // Second TH upgrade -> ERR_TH_BUSY
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", thId}}.dump()).code, "ERR_TH_BUSY");

    // Start Woodcutter upgrade?Wait: TH1 cap for woodcutter is Lv1 too, so use b_1 on TH via ADD_BUILDER to occupy both builders!
    nlohmann::json q = nlohmann::json::parse(e.query("queue", "{}"));
    const std::string thProjId = q["active_projects"][0]["project_id"].get<std::string>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "ADD_BUILDER"}, {"project_id", thProjId}, {"builder_id", "b_1"}}.dump()).code,
              "OK");

    // Queue Farm Lv2 depending on thProjId -> succeeds into queue slot 1/1!
    ASSERT_EQ(e.execute(nlohmann::json{
        {"cmd", "UPGRADE_BUILDING"},
        {"id", farmId},
        {"requires_project_id", thProjId}
    }.dump()).code, "OK");

    q = nlohmann::json::parse(e.query("queue", "{}"));
    ASSERT_EQ(q["upgrade_queue"].size(), 1u);
    EXPECT_EQ(q["upgrade_queue"][0]["requires_project_id"], thProjId);

    // Cancelling TH upgrade must cascade-cancel the dependent Farm upgrade with 100% refund
    const int64_t woodBeforeCancel = nlohmann::json::parse(e.query("hud", "{}"))["resources"]["wood_milli"].get<int64_t>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "CANCEL_PROJECT"}, {"project_id", thProjId}}.dump()).code, "OK");
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_TRUE(q["active_projects"].empty());
    EXPECT_TRUE(q["upgrade_queue"].empty());

    const int64_t woodAfterCancel = nlohmann::json::parse(e.query("hud", "{}"))["resources"]["wood_milli"].get<int64_t>();
    // TH2 wood refund = floor(825*75/100) = 618; Farm Lv2 wood refund = 198 -> +816W = +816000 milli
    EXPECT_EQ(woodAfterCancel - woodBeforeCancel, 816000);
}

TEST(BuilderQueueTest, FinishNowWallBatchesAndGoldMineRebuild) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);

    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})").code, "OK");
    e.resolveOffline(36000);  // stockpile wood/stone/food

    // Place 3 walls in a line (10s each = 30s total -> 1 Gold to finish)
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,10],[11,10],[12,10]]})").code, "OK");
    nlohmann::json q = nlohmann::json::parse(e.query("queue", "{}"));
    ASSERT_EQ(q["active_projects"].size(), 1u);
    const std::string wallProj = q["active_projects"][0]["project_id"].get<std::string>();

    const int64_t goldBefore = nlohmann::json::parse(e.query("hud", "{}"))["resources"]["gold_milli"].get<int64_t>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "FINISH_NOW"}, {"target", "project"}, {"id", wallProj}}.dump()).code, "OK");
    const int64_t goldAfter = nlohmann::json::parse(e.query("hud", "{}"))["resources"]["gold_milli"].get<int64_t>();
    EXPECT_EQ(goldBefore - goldAfter, 1000);  // ceil_div(30, 300) = 1 Gold

    // Collect wall ids and batch upgrade: at TH1 max wall level is 1 -> ERR_TH_REQUIRED
    nlohmann::json blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::vector<std::string> wallIds;
    std::string thId;
    std::string hutId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "wall") wallIds.push_back(b["id"].get<std::string>());
        if (b["type"] == "town_hall") thId = b["id"].get<std::string>();
        if (b["type"] == "builder_hut") hutId = b["id"].get<std::string>();
    }
    ASSERT_EQ(wallIds.size(), 3u);
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_WALL_BATCH"}, {"ids", wallIds}}.dump()).code,
              "ERR_TH_REQUIRED");
    // Builder Huts never level up -> ERR_MAX_LEVEL
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", hutId}}.dump()).code,
              "ERR_MAX_LEVEL");

    // Rebuilding Gold Mine at TH1 -> ERR_TH_REQUIRED
    EXPECT_EQ(e.execute(R"({"cmd":"REBUILD_GOLD_MINE"})").code, "ERR_TH_REQUIRED");

    // Upgrade TH -> Lv2 and finish offline
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", thId}}.dump()).code, "OK");
    e.resolveOffline(36000);

    // Now at TH2: wall batch upgrade succeeds, and Ancient Gold Mine rebuild succeeds!
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_WALL_BATCH"}, {"ids", wallIds}}.dump()).code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"REBUILD_GOLD_MINE"})").code, "OK");

    // Finish Gold Mine rebuild (1500s -> ceil_div(1500, 300) = 5 Gold)
    q = nlohmann::json::parse(e.query("queue", "{}"));
    std::string mineProj;
    for (const auto& p : q["active_projects"]) {
        if (p["action"] == "rebuild") mineProj = p["project_id"].get<std::string>();
    }
    ASSERT_FALSE(mineProj.empty());
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "FINISH_NOW"}, {"target", "project"}, {"id", mineProj}}.dump()).code, "OK");

    // Hire 1 Gold Miner (slot 1/1 at Mine Lv1), 2nd fails with ERR_NO_SLOT
    EXPECT_EQ(e.execute(R"({"cmd":"HIRE_WORKER","kind":"gold_miner","building_id":"bld_06"})").code, "ERR_NOT_FOUND");
    blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::string mineId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "ancient_gold_mine") mineId = b["id"].get<std::string>();
    }
    ASSERT_FALSE(mineId.empty());
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "HIRE_WORKER"}, {"kind", "gold_miner"}, {"building_id", mineId}}.dump()).code,
              "OK");
    EXPECT_EQ(e.execute(nlohmann::json{{"cmd", "HIRE_WORKER"}, {"kind", "gold_miner"}, {"building_id", mineId}}.dump()).code,
              "ERR_NO_SLOT");
}

TEST(BuilderQueueTest, SetDesiredBuildersReorderQueueWorkersAndBuilderHut2) {
    const GameConfig cfg = loadTestConfig();
    Engine e = createStarterEngine(cfg);
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})").code, "OK");
    e.resolveOffline(36000);  // stockpile resources

    // Upgrade TH1 -> TH2 and complete it
    nlohmann::json blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::string thId, farmId, wcId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "town_hall") thId = b["id"].get<std::string>();
        if (b["type"] == "farm") farmId = b["id"].get<std::string>();
        if (b["type"] == "woodcutter") wcId = b["id"].get<std::string>();
    }
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", thId}}.dump()).code, "OK");
    e.resolveOffline(36000);

    // Place Builder Hut #2 -> creates b_2 (builders_total becomes 3)
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"builder_hut","x":24,"y":14})").code, "OK");
    nlohmann::json q = nlohmann::json::parse(e.query("queue", "{}"));
    const std::string hutProj = q["active_projects"][0]["project_id"].get<std::string>();

    // SET_DESIRED_BUILDERS = 2 pulls idle b_1 into the hut project
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "SET_DESIRED_BUILDERS"}, {"project_id", hutProj}, {"n", 2}}.dump()).code,
              "OK");
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["active_projects"][0]["assigned_builder_ids"].size(), 2u);

    e.resolveOffline(3600);  // finishes Hut #2
    nlohmann::json hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["builders_total"].get<int>(), 3);

    // Place 2nd Farm (costs 120W 40S) and test ASSIGN_WORKER + UPGRADE_WORKER
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_BUILDING","type":"farm","x":8,"y":22})").code, "OK");
    e.resolveOffline(3600);
    blds = nlohmann::json::parse(e.query("buildings", "{}"));
    std::string farm2Id, worker1Id;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "farm" && b["id"] != farmId) farm2Id = b["id"].get<std::string>();
        if (b["id"] == farmId && !b["assigned_worker_ids"].empty()) {
            worker1Id = b["assigned_worker_ids"][0].get<std::string>();
        }
    }
    ASSERT_FALSE(farm2Id.empty());
    ASSERT_FALSE(worker1Id.empty());
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "ASSIGN_WORKER"}, {"worker_id", worker1Id}, {"building_id", farm2Id}}.dump()).code,
              "OK");
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_WORKER"}, {"worker_id", worker1Id}}.dump()).code, "OK");
    e.resolveOffline(3600);
    EXPECT_EQ(e.state().findWorker(worker1Id)->level, 2);

    // Queue order test: occupy all 3 builders with single-builder jobs, then queue 2 entries (TH2 queue_slots=2) and reorder
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", wcId}}.dump()).code, "OK");
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", farmId}}.dump()).code, "OK");
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", farm2Id}}.dump()).code, "OK");

    // All 3 builders busy now; queue two entries
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,10]]})").code, "OK");
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", farmId}}.dump()).code, "ERR_BUSY");
    ASSERT_EQ(e.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[11,10]]})").code, "OK");

    q = nlohmann::json::parse(e.query("queue", "{}"));
    ASSERT_EQ(q["upgrade_queue"].size(), 2u);
    const std::string qFirst = q["upgrade_queue"][0]["queue_id"].get<std::string>();
    const std::string qSecond = q["upgrade_queue"][1]["queue_id"].get<std::string>();
    ASSERT_EQ(e.execute(nlohmann::json{{"cmd", "REORDER_QUEUE"}, {"queue_id", qSecond}, {"new_index", 0}}.dump()).code,
              "OK");
    q = nlohmann::json::parse(e.query("queue", "{}"));
    EXPECT_EQ(q["upgrade_queue"][0]["queue_id"], qSecond);
    EXPECT_EQ(q["upgrade_queue"][1]["queue_id"], qFirst);
}

TEST(BuilderQueueTest, TypeConfusedDesiredBuildersReturnsErrBadParams) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine e = createStarterEngine(cfg);

    // Must not throw nlohmann::json::type_error; must return ERR_BAD_PARAMS
    const auto r1 = e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":14,"y":14,"desired_builders":"two"})");
    EXPECT_FALSE(r1.ok);
    EXPECT_EQ(r1.code, "ERR_BAD_PARAMS");

    const auto r2 = e.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,10]],"desired_builders":true})");
    EXPECT_FALSE(r2.ok);
    EXPECT_EQ(r2.code, "ERR_BAD_PARAMS");

    const auto r3 = e.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":14,"y":14,"requires_project_id":123})");
    EXPECT_FALSE(r3.ok);
    EXPECT_EQ(r3.code, "ERR_BAD_PARAMS");

    const auto r4 = e.execute(R"({"cmd":"REBUILD_GOLD_MINE","desired_builders":{}})");
    EXPECT_FALSE(r4.ok);
    EXPECT_EQ(r4.code, "ERR_BAD_PARAMS");
}

TEST(BuilderQueueTest, LargeTickMultiCompletionPromotesWithExactRemainingTime) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine e = createStarterEngine(cfg);

    GameState& st = const_cast<GameState&>(e.state());
    // Give 2 builders (0 dispatch wait) and plenty of resources
    st.builders = {
        Builder{"bld_b1", "builder", "proj_1", 0},
        Builder{"bld_b2", "builder", "proj_2", 0}
    };
    st.resources.wood_milli = 10000000;
    st.resources.stone_milli = 10000000;

    // Place two active wall constructs + one queued wall construct
    Building w1{"bld_w1", "wall", 0, 10, 10, "constructing", {}};
    Building w2{"bld_w2", "wall", 0, 11, 10, "constructing", {}};
    Building w3{"bld_w3", "wall", 0, 12, 10, "constructing", {}};
    st.buildings.push_back(w1);
    st.buildings.push_back(w2);
    st.buildings.push_back(w3);

    ActiveProject p1;
    p1.project_id = "proj_1";
    p1.building_id = "bld_w1";
    p1.building_type = "wall";
    p1.action = "construct";
    p1.target_level = 1;
    p1.work_remaining_ms = 10000;  // Finishes at t = 10s
    p1.desired_builders = 1;
    p1.assigned_builder_ids = {"bld_b1"};

    ActiveProject p2;
    p2.project_id = "proj_2";
    p2.building_id = "bld_w2";
    p2.building_type = "wall";
    p2.action = "construct";
    p2.target_level = 1;
    p2.work_remaining_ms = 50000;  // Finishes at t = 50s
    p2.desired_builders = 1;
    p2.assigned_builder_ids = {"bld_b2"};

    st.active_projects = {p1, p2};

    QueueEntry q3;
    q3.queue_id = "que_3";
    q3.building_id = "bld_w3";
    q3.building_type = "wall";
    q3.action = "construct";
    q3.target_level = 1;
    q3.grid_x = 12;
    q3.grid_y = 10;
    q3.desired_builders = 1;
    q3.work_total_ms = 60000;  // Starts at t=10s + 2s dispatch = finishes at t=72s (< 100s)
    st.upgrade_queue.push_back(q3);

    // One large tick of 100 seconds must finish p1 (10s), promote q3, finish p2 (50s), and finish q3 (72s)
    const auto ev = BuilderQueue::tick(st, cfg, 100000);
    EXPECT_EQ(ev.size(), 3u);
    EXPECT_TRUE(st.active_projects.empty());
    EXPECT_TRUE(st.upgrade_queue.empty());
    EXPECT_EQ(st.findBuilding("bld_w1")->state, "active");
    EXPECT_EQ(st.findBuilding("bld_w2")->state, "active");
    EXPECT_EQ(st.findBuilding("bld_w3")->state, "active");
    EXPECT_EQ(st.findBuilding("bld_w3")->level, 1);
}

}  // namespace
}  // namespace clashdev
