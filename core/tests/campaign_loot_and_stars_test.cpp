#include <gtest/gtest.h>

#include <clashdev/battle.h>
#include <clashdev/campaign.h>
#include <clashdev/config.h>
#include <clashdev/engine.h>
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

TEST(CampaignLootAndStarsTest, StarRulesExcludeWallsAndRequire50PctForTwoStars) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    // 3 countable structures (command_tent + 2 huts) + 4 walls (ignored in countable pct)
    BattleSetup setup;
    setup.battle_id = "star_test";
    setup.mode = BattleMode::Campaign;
    setup.seed = 99;
    setup.campaign_level_id = 2;
    setup.difficulty_tier = 1;
    setup.duration_cap_sec = 180;
    setup.has_terrain_blocks = false;
    setup.defender_buildings = {
        {"b_tent", "command_tent", 1, 18, 18, 20, 20},
        {"b_hut1", "hut", 1, 4, 4, 5000, 5000},
        {"b_hut2", "hut", 1, 34, 34, 5000, 5000},
        {"b_wall1", "wall", 1, 18, 23, 4000, 4000},
        {"b_wall2", "wall", 1, 19, 23, 4000, 4000},
        {"b_wall3", "wall", 1, 20, 23, 4000, 4000},
        {"b_wall4", "wall", 1, 21, 23, 4000, 4000},
    };
    TroopState sw;
    sw.id = "u_1";
    sw.type = "swordsman";
    sw.level = 3;
    sw.current_hp = 306;
    sw.state = "stationed";
    setup.attacker_troops = {sw};

    // Destroying ONLY command_tent (1/3 = 33%) -> 0 stars even with tent down
    BattleSim sim = BattleSim::create(cfg, setup);
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_1", 17500, 18500, 0});
    for (int i = 0; i < 60; ++i) {
        sim.step();
    }
    EXPECT_EQ(sim.destructionPct(), 33);
    EXPECT_EQ(sim.stars(), 0);

    // 2 countable structures (command_tent + hut1) + walls -> destroying hut1 (50%) = 1 star; + tent (100%) = 3 stars
    BattleSetup s2 = setup;
    s2.defender_buildings = {
        {"b_tent", "command_tent", 1, 18, 18, 5000, 5000},
        {"b_hut1", "hut", 1, 4, 4, 20, 20},
        {"b_wall1", "wall", 1, 18, 23, 4000, 4000},
    };
    BattleSim sim2 = BattleSim::create(cfg, s2);
    sim2.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_1", 3500, 4500, 0});
    for (int i = 0; i < 60 && !sim2.isEnded(); ++i) {
        sim2.step();
    }
    EXPECT_EQ(sim2.destructionPct(), 50);
    EXPECT_EQ(sim2.stars(), 1);
}

TEST(CampaignLootAndStarsTest, SequentialUnlockNotThGatedAndDifferentialPlusReplayFatigue) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    const CampaignLevelDef* lv1 = cfg.findCampaignLevel(1);
    const CampaignLevelDef* lv6 = cfg.findCampaignLevel(6);
    ASSERT_NE(lv1, nullptr);
    ASSERT_NE(lv6, nullptr);

    GameState st;
    st.town_hall_level = 1;  // Below Act II recommended TH 2 — still allowed!
    EXPECT_TRUE(CampaignRules::isUnlocked(st, 1));
    EXPECT_FALSE(CampaignRules::isUnlocked(st, 2));

    // Differential 1* (20%) -> 2* (+30%) -> 3* (+50% + Gold) -> replay 3* (35% * 100%, 0 Gold)
    const int64_t t0 = 1797100000000LL;
    const auto out1 = CampaignRules::lootFor(st, cfg, *lv1, 1, t0);
    EXPECT_FALSE(out1.is_replay);
    EXPECT_EQ(out1.new_claimed_pct, 20);
    EXPECT_EQ(out1.loot.wood, 30);
    EXPECT_EQ(out1.loot.stone, 20);
    EXPECT_EQ(out1.loot.food, 30);
    EXPECT_EQ(out1.loot.gold, 0);
    CampaignRules::recordOutcome(st, *lv1, 1, out1, t0);
    EXPECT_TRUE(CampaignRules::isUnlocked(st, 2));

    const auto out2 = CampaignRules::lootFor(st, cfg, *lv1, 2, t0 + 10000);
    EXPECT_FALSE(out2.is_replay);
    EXPECT_EQ(out2.new_claimed_pct, 50);
    // 50% of (150,100,150) minus 20% = (75-30, 50-20, 75-30) = (45, 30, 45), Gold still 0
    EXPECT_EQ(out2.loot.wood, 45);
    EXPECT_EQ(out2.loot.stone, 30);
    EXPECT_EQ(out2.loot.food, 45);
    EXPECT_EQ(out2.loot.gold, 0);
    CampaignRules::recordOutcome(st, *lv1, 2, out2, t0 + 10000);

    const auto out3 = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 20000);
    EXPECT_FALSE(out3.is_replay);
    EXPECT_EQ(out3.new_claimed_pct, 100);
    EXPECT_EQ(out3.loot.wood, 75);
    EXPECT_EQ(out3.loot.stone, 50);
    EXPECT_EQ(out3.loot.food, 75);
    EXPECT_EQ(out3.loot.gold, 15);
    CampaignRules::recordOutcome(st, *lv1, 3, out3, t0 + 20000);

    // Replay fatigue within 3600s: 1st 100%, 2nd 60%, 3rd 35%, 4th+ 15%; 0 Gold
    // Replay on lv1 (150W,100S,150F): 3* -> base 35%: mul_bp(150,3500)=53, mul_bp(100,3500)=35
    const auto r1 = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 30000);
    EXPECT_TRUE(r1.is_replay);
    EXPECT_EQ(r1.fatigue_bp, 10000);
    EXPECT_EQ(r1.loot.wood, 53);
    EXPECT_EQ(r1.loot.stone, 35);
    EXPECT_EQ(r1.loot.food, 53);
    EXPECT_EQ(r1.loot.gold, 0);
    CampaignRules::recordOutcome(st, *lv1, 3, r1, t0 + 30000);

    const auto r2 = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 40000);
    EXPECT_EQ(r2.fatigue_bp, 6000);
    EXPECT_EQ(r2.loot.wood, 32);
    EXPECT_EQ(r2.loot.gold, 0);
    CampaignRules::recordOutcome(st, *lv1, 3, r2, t0 + 40000);

    const auto r3 = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 50000);
    EXPECT_EQ(r3.fatigue_bp, 3500);
    CampaignRules::recordOutcome(st, *lv1, 3, r3, t0 + 50000);

    const auto r4 = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 60000);
    EXPECT_EQ(r4.fatigue_bp, 1500);

    // After 3600s window expires, fatigue resets back to 100% (10000 bp)
    const auto rFresh = CampaignRules::lootFor(st, cfg, *lv1, 3, t0 + 60000 + 3600000LL);
    EXPECT_EQ(rFresh.fatigue_bp, 10000);
    EXPECT_EQ(rFresh.loot.wood, 53);

    // Recommended TH is not a hard gate: unlock progression lets TH1 play Level 6
    st.campaign_progress.highest_unlocked_level = 6;
    EXPECT_TRUE(CampaignRules::isUnlocked(st, 6));

    // Locked check via Engine command
    Engine eng = createStarterEngine(cfg);
    const auto lockedRes = eng.execute(R"({"cmd":"BATTLE_BEGIN_CAMPAIGN","level_id":2})");
    EXPECT_FALSE(lockedRes.ok);
    EXPECT_EQ(lockedRes.code, "ERR_LOCKED");
}

TEST(CampaignLootAndStarsTest, GarrisonWakeUpAndBossModifiers) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    // Garrison wakes only when player unit within 10 tiles OR damaged structure within 10 tiles
    BattleSetup setup;
    setup.battle_id = "wake_test";
    setup.mode = BattleMode::Campaign;
    setup.seed = 7;
    setup.campaign_level_id = 20;
    setup.has_terrain_blocks = false;
    setup.defender_buildings = {
        {"c_tent", "fortress_tent", 1, 18, 18, 0, 0},
    };
    TroopState ar;
    ar.id = "u_1";
    ar.type = "archer";
    ar.level = 1;
    ar.current_hp = 110;
    ar.state = "stationed";
    setup.attacker_troops = {ar};
    setup.monster_spawns = {
        {"m_titan", "siege_titan", 9, 19500, 24500, 0, true},
        {"m_armored", "armored_siege_troll", 5, 19500, 22500, 0, true},
    };

    BattleSim sim = BattleSim::create(cfg, setup);
    // Siege Titan Lv9 HP = mul_bp(mul_bp(1850, 25000), 37590) = 17385
    // Armored Siege Troll Lv5 HP = mul_bp(1850, 19388) = 3587, armor = 5000 bp
    bool foundTitan = false;
    bool foundArmored = false;
    for (const auto& u : sim.units()) {
        if (u.source_id == "m_titan") {
            foundTitan = true;
            EXPECT_FALSE(u.awake);
            EXPECT_EQ(u.hp, cfg.scaledMonsterHp("siege_titan", 9));
            EXPECT_TRUE(u.has_slam);
        }
        if (u.source_id == "m_armored") {
            foundArmored = true;
            EXPECT_FALSE(u.awake);
            EXPECT_EQ(u.armor_bp, 5000);
        }
    }
    EXPECT_TRUE(foundTitan);
    EXPECT_TRUE(foundArmored);

    // Deploy far away at (0,0) -> distance > 10 tiles -> garrison remains asleep initially
    sim.command(BattleCommand{BattleCommand::Type::DeployUnit, "u_1", 500, 500, 0});
    sim.step();
    for (const auto& u : sim.units()) {
        if (u.source_id == "m_titan") {
            EXPECT_FALSE(u.awake);
        }
    }
}

}  // namespace
}  // namespace clashdev
