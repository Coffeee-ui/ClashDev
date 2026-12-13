#include <gtest/gtest.h>

#include <clashdev/army.h>
#include <clashdev/battle.h>
#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/offline.h>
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
    Engine engine(cfg);
    const auto res = engine.execute(
        R"({"cmd":"NEW_GAME","chief_name":"Aria","village_name":"Oakvale","crest_id":"shield_01","lan_enabled":false})");
    EXPECT_TRUE(res.ok);
    return engine;
}

TEST(VeteranXpTest, XpFormulasTankTagKillTiersSurvivalHeroAndThPlus2Cap) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    // Build BattleSetup in Campaign Act 1 against 1 weak structure + 1 enemy dire_wolf Lv2 (tier mult 1.5x)
    BattleSetup setup;
    setup.battle_id = "xp_test";
    setup.mode = BattleMode::Campaign;
    setup.seed = 101;
    setup.campaign_level_id = 1;
    setup.difficulty_tier = 1;
    setup.duration_cap_sec = 180;
    setup.town_hall_level = 1;  // MaxUnitLv = 3
    setup.has_terrain_blocks = false;
    setup.defender_buildings = {
        {"c_tent", "command_tent", 1, 18, 18, 100, 100},
    };

    TroopState spartan;
    spartan.id = "u_spartan";
    spartan.type = "spartan";
    spartan.level = 1;
    spartan.xp = 90;  // 10 XP away from Lv2 (XPCUM[1] = 100)
    spartan.current_hp = 380;
    spartan.state = "stationed";

    TroopState swordsman;
    swordsman.id = "u_sword";
    swordsman.type = "swordsman";
    swordsman.level = 1;
    swordsman.xp = 0;
    swordsman.current_hp = 220;
    swordsman.state = "stationed";

    TroopState undeployed;
    undeployed.id = "u_bench";
    undeployed.type = "archer";
    undeployed.level = 1;
    undeployed.xp = 15;
    undeployed.current_hp = 110;
    undeployed.state = "stationed";

    HeroState hero;
    hero.id = "hero_01";
    hero.level = 1;
    hero.xp = 80;
    hero.current_hp = 850;
    hero.state = "stationed";

    setup.attacker_troops = {spartan, swordsman, undeployed};
    setup.attacker_hero = hero;
    setup.include_attacker_hero = true;
    setup.monster_spawns = {
        {"m_wolf", "dire_wolf", 2, 16500, 18500, 0, false},
    };

    BattleSim sim = BattleSim::create(cfg, setup);
    // Deploy Hero, Spartan, and Swordsman right beside enemy + command_tent
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "hero_01", 15500, 18500, 0});
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_spartan", 16500, 17500, 0});
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_sword", 17500, 18500, 0});

    bool sawLevelUp = false;
    for (int i = 0; i < 200 && !sim.isEnded(); ++i) {
        for (const auto& ev : sim.step()) {
            if (ev.type == "UNIT_LEVEL_UP") {
                sawLevelUp = true;
            }
        }
    }
    ASSERT_TRUE(sim.isEnded());
    EXPECT_EQ(sim.outcome(), BattleOutcome::Victory);
    EXPECT_TRUE(sawLevelUp);

    GameState home;
    home.town_hall_level = 1;  // MaxUnitLv = 3 (cumulative XP threshold = 414)
    home.army.hero = hero;
    home.army.troops = {spartan, swordsman, undeployed};
    const BattleResult res = sim.buildResult(home, cfg);

    // Undeployed archer must NOT appear in deployed unit_fates
    bool hasBench = false;
    bool hasSpartanLevelUp = false;
    int64_t heroXp = 0;
    for (const auto& f : res.unit_fates) {
        if (f.id == "u_bench") hasBench = true;
        if (f.id == "u_spartan" && f.final_level > f.start_level) hasSpartanLevelUp = true;
        if (f.is_hero) heroXp = f.xp_gained;
    }
    EXPECT_FALSE(hasBench);
    EXPECT_TRUE(hasSpartanLevelUp);
    // Hero survived victory in Act 1 -> at least survival 40 * 1.0 * 1.25 = 50 XP
    EXPECT_GE(heroXp, 50);

    // XP cap check: Excess XP past MaxUnitLv=3 (414 XP) is discarded
    home.army.hero.xp = cfg.cumulativeXpForLevel(3) - 5;
    home.army.hero.level = 2;
    const BattleResult resCap = sim.buildResult(home, cfg);
    BattleSim::applyResultToGameState(home, cfg, resCap);
    EXPECT_EQ(home.army.hero.level, 3);
    EXPECT_EQ(home.army.hero.xp, cfg.cumulativeXpForLevel(3));
}

TEST(VeteranXpTest, DeployValidationSurvivorsReturningOfflineTransitionAndPermanentLoss) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine engine = createStarterEngine(cfg);

    // Verify campaign_map query before starting
    const auto mapJson = nlohmann::json::parse(engine.query("campaign_map", "{}"));
    EXPECT_EQ(mapJson["highest_unlocked_level"], 1);
    ASSERT_EQ(mapJson["levels"].size(), 20u);
    EXPECT_TRUE(mapJson["levels"][0]["unlocked"]);
    EXPECT_FALSE(mapJson["levels"][1]["unlocked"]);

    const auto beginRes = engine.execute(R"({"cmd":"BATTLE_BEGIN_CAMPAIGN","level_id":1})");
    ASSERT_TRUE(beginRes.ok);

    // Before first deploy, timer does not tick down from 180s
    engine.battleStep(40);
    auto hudBefore = nlohmann::json::parse(engine.query("hud", "{}"));
    EXPECT_EQ(hudBefore["battle"]["mode"], "campaign");
    EXPECT_FALSE(hudBefore["battle"]["timer_started"]);
    EXPECT_EQ(hudBefore["battle"]["time_remaining_sec"], 180);

    // Invalid deploy checks: inside inner zone, negative coords, unknown unit
    const auto errInner = engine.execute(R"({"cmd":"DEPLOY_UNIT","unit_id":"hero_01","x_mt":10500,"y_mt":10500})");
    EXPECT_FALSE(errInner.ok);
    EXPECT_EQ(errInner.code, "ERR_BAD_TERRAIN");

    const auto errNeg = engine.execute(R"({"cmd":"DEPLOY_UNIT","unit_id":"hero_01","x_mt":-500,"y_mt":500})");
    EXPECT_FALSE(errNeg.ok);
    EXPECT_EQ(errNeg.code, "ERR_BAD_TERRAIN");

    const auto errMissing = engine.execute(R"({"cmd":"DEPLOY_UNIT","unit_id":"u_missing","x_mt":500,"y_mt":39500})");
    EXPECT_FALSE(errMissing.ok);
    EXPECT_EQ(errMissing.code, "ERR_NOT_FOUND");

    // South edge (y=39) is walkable and valid in Campaign open-grass mode!
    const auto okSouth = engine.execute(R"({"cmd":"DEPLOY_UNIT","unit_id":"hero_01","x_mt":18500,"y_mt":39500})");
    EXPECT_TRUE(okSouth.ok);

    // Double-deploy same unit rejected
    const auto errDup = engine.execute(R"({"cmd":"DEPLOY_UNIT","unit_id":"hero_01","x_mt":18500,"y_mt":39500})");
    EXPECT_FALSE(errDup.ok);
    EXPECT_EQ(errDup.code, "ERR_WRONG_STATE");

    // Starter troop list has u_1 (swordsman), u_2 (swordsman), etc. Let's deploy u_1 at north edge (y=0)
    const auto cardsJson = nlohmann::json::parse(engine.query("battle_cards", "{}"));
    std::string firstTroopId;
    for (const auto& c : cardsJson["cards"]) {
        if (!c["is_hero"].get<bool>() && c["remaining"].get<int>() > 0) {
            firstTroopId = c["unit_ids"][0].get<std::string>();
            break;
        }
    }
    ASSERT_FALSE(firstTroopId.empty());
    EXPECT_TRUE(engine.execute(
        std::string(R"({"cmd":"DEPLOY_UNIT","unit_id":")") + firstTroopId + R"(","x_mt":5500,"y_mt":500})")
                    .ok);

    // Advance 40 ticks -> timer started & decrementing
    engine.battleStep(40);
    auto hudStarted = nlohmann::json::parse(engine.query("hud", "{}"));
    EXPECT_TRUE(hudStarted["battle"]["timer_started"]);
    EXPECT_LT(hudStarted["battle"]["time_remaining_sec"].get<int>(), 180);

    // Retreat and commit -> deployed surviving troops enter returning (30s)
    EXPECT_TRUE(engine.execute(R"({"cmd":"RETREAT"})").ok);
    const auto commitRes = engine.execute(R"({"cmd":"COMMIT_BATTLE"})");
    EXPECT_TRUE(commitRes.ok);

    // Check army query: u_1 should be "returning" with ~30s, undeployed remain "stationed"
    const auto armyAfter = nlohmann::json::parse(engine.query("army", "{}"));
    bool foundReturning = false;
    for (const auto& t : armyAfter["troops"]) {
        if (t["id"] == firstTroopId) {
            EXPECT_EQ(t["state"], "returning");
            EXPECT_EQ(t["heal_remaining_sec"], 30);
            foundReturning = true;
        } else {
            EXPECT_EQ(t["state"], "stationed");
        }
    }
    EXPECT_TRUE(foundReturning);

    // Offline resolve 30s transitions returning troop out of returning (to healing or stationed)
    engine.resolveOffline(30);
    const auto armyAfter30 = nlohmann::json::parse(engine.query("army", "{}"));
    for (const auto& t : armyAfter30["troops"]) {
        EXPECT_NE(t["state"], "returning");
    }
}

TEST(VeteranXpTest, FallenAttackerDeletedPermanentlyAndHeroRecovers600s) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    GameState st;
    st.town_hall_level = 1;
    st.resources.food_milli = 500000;
    st.army.hero.id = "hero_01";
    st.army.hero.level = 1;
    st.army.hero.current_hp = 850;
    st.army.hero.state = "stationed";

    TroopState tAlive{"u_1", "swordsman", 1, 0, 220, "stationed", 0, false};
    TroopState tDead{"u_2", "archer", 1, 0, 110, "stationed", 0, false};
    TroopState tBench{"u_3", "swordsman", 1, 0, 220, "stationed", 0, false};
    st.army.troops = {tAlive, tDead, tBench};

    BattleResult res;
    res.mode = BattleMode::Campaign;
    res.outcome = BattleOutcome::Victory;
    res.stars = 1;
    res.campaign_level_id = 1;
    res.unit_fates = {
        {"hero_01", "hero", 1, 1, 50, 0, 850, false, true, 0, 50, 100, false, false},
        {"u_1", "swordsman", 1, 1, 40, 150, 220, true, false, 0, 40, 100, false, true},
        {"u_2", "archer", 1, 1, 10, 0, 110, false, false, 0, 10, 100, true, false},
    };

    BattleSim::applyResultToGameState(st, cfg, res);

    EXPECT_EQ(st.army.hero.state, "recovering");
    EXPECT_EQ(st.army.hero.recovery_remaining_ms, 600000);

    // Dead archer removed; alive swordsman returning for 30s; bench swordsman untouched
    ASSERT_EQ(st.army.troops.size(), 2u);
    EXPECT_EQ(st.army.troops[0].id, "u_1");
    EXPECT_EQ(st.army.troops[0].state, "returning");
    EXPECT_EQ(st.army.troops[0].heal_remaining_ms, 30000);
    EXPECT_EQ(st.army.troops[1].id, "u_3");
    EXPECT_EQ(st.army.troops[1].state, "stationed");

    // Offline resolve 30s transitions u_1 into healing, then 120s into stationed
    OfflineResolver::resolve(st, cfg, 30);
    EXPECT_EQ(st.army.troops[0].state, "healing");
    OfflineResolver::resolve(st, cfg, 120);
    EXPECT_EQ(st.army.troops[0].state, "stationed");
    EXPECT_EQ(st.army.troops[0].current_hp, 220);
}

}  // namespace
}  // namespace clashdev
