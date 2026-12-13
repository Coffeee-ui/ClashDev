#include <gtest/gtest.h>

#include <clashdev/battle.h>
#include <clashdev/config.h>
#include <clashdev/economy.h>
#include <clashdev/engine.h>
#include <clashdev/snapshot.h>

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

Engine makeStarterVillage(const GameConfig& cfg,
                          const std::string& chief = "Chief_Ragnar",
                          const std::string& village = "Ragnar Keep") {
    Engine engine(cfg);
    const nlohmann::json cmd = {
        {"cmd", "NEW_GAME"},
        {"chief_name", chief},
        {"village_name", village},
        {"crest_id", "wolf_01"},
        {"lan_enabled", true}
    };
    const auto res = engine.execute(cmd.dump());
    EXPECT_TRUE(res.ok);
    return engine;
}

nlohmann::json parseJson(const std::string& s) {
    return nlohmann::json::parse(s, nullptr, false);
}

TEST(LanSnapshotAndVerifyTest, StarterSnapshotRoundTripAndGzipValid) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine def = makeStarterVillage(cfg, "Chief_Defender", "North Shield");

    const BaseSnapshot snap = Snapshot::make(def.state(), cfg);
    std::string err;
    EXPECT_TRUE(Snapshot::validate(snap, cfg, &err)) << err;

    const std::string rawJson = Snapshot::toJson(snap);
    EXPECT_LE(rawJson.size(), static_cast<size_t>(cfg.constants().lan.snapshot_max_raw_bytes));

    BaseSnapshot parsed;
    EXPECT_TRUE(Snapshot::fromJson(rawJson, parsed, &err)) << err;
    EXPECT_EQ(parsed.player_id, def.state().meta.player_id);
    EXPECT_EQ(parsed.th_level, 1);
    EXPECT_TRUE(parsed.has_hero);
    // Starter ruined gold_mine is excluded from snapshot buildings; 5 active starter buildings remain.
    EXPECT_EQ(parsed.buildings.size(), 5u);

    const std::vector<uint8_t> gz = def.buildSnapshot();
    ASSERT_GE(gz.size(), 18u);
    EXPECT_LE(gz.size(), static_cast<size_t>(cfg.constants().lan.snapshot_max_compressed_bytes));
    EXPECT_EQ(gz[0], 0x1Fu);
    EXPECT_EQ(gz[1], 0x8Bu);

    std::string unpacked;
    ASSERT_TRUE(Snapshot::gzipDecompress(gz, static_cast<size_t>(cfg.constants().lan.snapshot_max_raw_bytes), unpacked));
    EXPECT_EQ(unpacked, rawJson);
}

TEST(LanSnapshotAndVerifyTest, ValidatorAcceptsValidTh2GoldMineAndFishingPort) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine engine = makeStarterVillage(cfg);

    const std::string validJson = nlohmann::json{
        {"player_id", "p-valid-th2"},
        {"chief_name", "Chief_Two"},
        {"village_name", "Harbor Keep"},
        {"crest_id", "shield_01"},
        {"th_level", 2},
        {"bds", 1200},
        {"buildings", {
            {cfg.findBuilding("town_hall")->type_id, 2, 18, 18},
            {cfg.findBuilding("barracks")->type_id, 2, 24, 22},
            {cfg.findBuilding("ancient_gold_mine")->type_id, 2, 4, 32},
            {cfg.findBuilding("fishing_port")->type_id, 1, 10, 36}
        }},
        {"defenders", {
            {cfg.findUnit("swordsman")->type_id, 4, 10000}
        }},
        {"hero", {4, 10000}}
    }.dump();

    BaseSnapshot snap;
    std::string err;
    ASSERT_TRUE(Snapshot::fromJson(validJson, snap, &err)) << err;
    EXPECT_TRUE(Snapshot::validate(snap, cfg, &err)) << err;

    // Also verify ERR_SNAPSHOT_INVALID via lan_snapshot_meta validate_snapshot and BATTLE_BEGIN_LAN.
    const nlohmann::json metaValid = parseJson(
        engine.query("lan_snapshot_meta", nlohmann::json{{"validate_snapshot", validJson}}.dump()));
    EXPECT_TRUE(metaValid.value("valid", false));
    EXPECT_EQ(metaValid.value("code", ""), "OK");
    EXPECT_EQ(metaValid["buildings"].size(), 4u);
    EXPECT_EQ(metaValid["defenders"].size(), 1u);
}

TEST(LanSnapshotAndVerifyTest, ValidatorRejectsEveryInvalidRuleWithErrSnapshotInvalid) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine attacker = makeStarterVillage(cfg, "Chief_Attacker", "Attack Camp");

    const BaseSnapshot baseSnap = Snapshot::make(attacker.state(), cfg);
    const nlohmann::json validBase = parseJson(Snapshot::toJson(baseSnap));

    auto expectInvalid = [&](const nlohmann::json& j, const std::string& label) {
        BaseSnapshot s;
        std::string err;
        const std::string raw = j.dump();
        const bool ok = Snapshot::fromJson(raw, s, &err) && Snapshot::validate(s, cfg, &err);
        EXPECT_FALSE(ok) << "Expected invalid snapshot for: " << label;

        const auto metaCheck = parseJson(
            attacker.query("lan_snapshot_meta", nlohmann::json{{"validate_snapshot", raw}}.dump()));
        EXPECT_FALSE(metaCheck.value("valid", true)) << label;
        EXPECT_EQ(metaCheck.value("code", ""), "ERR_SNAPSHOT_INVALID") << label;

        const auto cmdRes = attacker.execute(nlohmann::json{
            {"cmd", "BATTLE_BEGIN_LAN"},
            {"snapshot", raw},
            {"seed", "42"}
        }.dump());
        EXPECT_FALSE(cmdRes.ok) << label;
        EXPECT_EQ(cmdRes.code, "ERR_SNAPSHOT_INVALID") << label;
    };

    // 1. Invalid th_level (0 and 6)
    {
        auto j0 = validBase;
        j0["th_level"] = 0;
        expectInvalid(j0, "th_level=0");

        auto j6 = validBase;
        j6["th_level"] = 6;
        expectInvalid(j6, "th_level=6");
    }

    // 2. Building count exceeding town_hall_limits[1] (farm limit is 1 at TH1)
    {
        auto j = validBase;
        j["buildings"].push_back({cfg.findBuilding("farm")->type_id, 1, 8, 8});
        expectInvalid(j, "farm count > th1 limit");
    }

    // 3. Building level > th_level
    {
        auto j = validBase;
        j["buildings"].push_back({cfg.findBuilding("archer_tower")->type_id, 2, 8, 8});
        expectInvalid(j, "building level > th_level");
    }

    // 4. Out-of-bounds placement
    {
        auto j = validBase;
        j["buildings"][0] = {cfg.findBuilding("town_hall")->type_id, 1, 38, 18};
        expectInvalid(j, "town_hall out of bounds");
    }

    // 5. Wrong terrain: Fishing Port off shore
    {
        auto j = validBase;
        j["buildings"].push_back({cfg.findBuilding("fishing_port")->type_id, 1, 10, 10});
        expectInvalid(j, "fishing_port off shore");
    }

    // 6. Wrong terrain/cap: Ancient Gold Mine off (4,32) and on TH1
    {
        auto jOff = validBase;
        jOff["th_level"] = 2;
        jOff["buildings"][0] = {cfg.findBuilding("town_hall")->type_id, 2, 18, 18};
        jOff["buildings"].push_back({cfg.findBuilding("ancient_gold_mine")->type_id, 1, 8, 28});
        expectInvalid(jOff, "gold_mine off (4,32)");

        auto jTh1 = validBase;
        jTh1["buildings"].push_back({cfg.findBuilding("ancient_gold_mine")->type_id, 1, 4, 32});
        expectInvalid(jTh1, "gold_mine at TH1");
    }

    // 7. Overlapping footprints
    {
        auto j = validBase;
        j["buildings"].push_back({cfg.findBuilding("archer_tower")->type_id, 1, 18, 18});
        expectInvalid(j, "overlapping building footprints");
    }

    // 8. Defenders exceeding max-level housing (TH1 max = 1 * 12 = 12)
    {
        auto j = validBase;
        j["defenders"] = nlohmann::json::array();
        const int32_t swId = cfg.findUnit("swordsman")->type_id;
        for (int i = 0; i < 13; ++i) {
            j["defenders"].push_back({swId, 1, 10000});
        }
        expectInvalid(j, "defenders exceeding max housing");
    }

    // 9. Defender level > th_level + 2 (TH1 max_unit_lv = 3)
    {
        auto j = validBase;
        j["defenders"] = nlohmann::json::array({
            {cfg.findUnit("swordsman")->type_id, 4, 10000}
        });
        expectInvalid(j, "defender level > th_level+2");
    }

    // 10. Total entries > 400
    {
        auto j = validBase;
        const int32_t wallId = cfg.findBuilding("wall")->type_id;
        for (int i = 0; i < 400; ++i) {
            j["buildings"].push_back({wallId, 1, 5 + (i % 25), 5 + (i / 25)});
        }
        expectInvalid(j, "total entries > 400");
    }

    // 11. Unknown type_id (building and unit)
    {
        auto jb = validBase;
        jb["buildings"].push_back({999, 1, 8, 8});
        expectInvalid(jb, "unknown building type_id");

        auto ju = validBase;
        ju["defenders"] = nlohmann::json::array({{999, 1, 10000}});
        expectInvalid(ju, "unknown unit type_id");
    }
}

TEST(LanSnapshotAndVerifyTest, VerifyLanResultAcceptsValidReplayAndRejectsTampering) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine defender = makeStarterVillage(cfg, "Chief_Def", "Def Keep");
    Engine attacker = makeStarterVillage(cfg, "Chief_Atk", "Atk Camp");

    const std::string snapJson = Snapshot::toJson(Snapshot::make(defender.state(), cfg));

    const auto beginRes = attacker.execute(nlohmann::json{
        {"cmd", "BATTLE_BEGIN_LAN"},
        {"snapshot", snapJson},
        {"seed", "424242"},
        {"epoch_ms", 1797100000000LL}
    }.dump());
    ASSERT_TRUE(beginRes.ok) << beginRes.code;
    const nlohmann::json beginData = parseJson(beginRes.dataJson);
    const std::string battleId = beginData.value("battle_id", "");

    const nlohmann::json cards = parseJson(attacker.query("battle_cards", "{}"));
    ASSERT_FALSE(cards["cards"].empty());

    nlohmann::json deployments = nlohmann::json::array();
    nlohmann::json rallyTicks = nlohmann::json::array();

    // Deploy all available attacker cards on valid outer deploy band tiles
    int32_t stepX = 14;
    for (const auto& card : cards["cards"]) {
        for (const auto& uidEl : card["unit_ids"]) {
            const std::string uid = uidEl.get<std::string>();
            const int32_t curTick = parseJson(attacker.query("hud", "{}"))["battle"]["tick"].get<int32_t>();
            const int32_t xMt = stepX * 1000 + 500;
            const int32_t yMt = 1500;
            const auto depRes = attacker.execute(nlohmann::json{
                {"cmd", "DEPLOY_UNIT"},
                {"unit_id", uid},
                {"x_mt", xMt},
                {"y_mt", yMt}
            }.dump());
            ASSERT_TRUE(depRes.ok) << depRes.code;
            const auto depData = parseJson(depRes.dataJson);
            deployments.push_back({
                {"tick", curTick},
                {"type_id", depData["type_id"].get<int32_t>()},
                {"level", depData["level"].get<int32_t>()},
                {"x_mt", xMt},
                {"y_mt", yMt}
            });
            ++stepX;
            attacker.battleStep(2);
        }
    }

    const int32_t rallyTick = parseJson(attacker.query("hud", "{}"))["battle"]["tick"].get<int32_t>();
    const auto rallyRes = attacker.execute(nlohmann::json{{"cmd", "USE_HERO_RALLY"}}.dump());
    if (rallyRes.ok) {
        rallyTicks.push_back(rallyTick);
    }

    // Step battle to completion
    for (int i = 0; i < 4000; ++i) {
        const auto hud = parseJson(attacker.query("hud", "{}"));
        if (hud["battle"].is_null() || hud["battle"]["ended"].get<bool>()) {
            break;
        }
        attacker.battleStep(10);
    }

    const nlohmann::json br = parseJson(attacker.battleResult());
    ASSERT_NE(br.value("outcome", "running"), "running");

    const nlohmann::json resultPayload = {
        {"battle_id", battleId},
        {"attacker_id", attacker.state().meta.player_id},
        {"defender_id", defender.state().meta.player_id},
        {"seed", "424242"},
        {"end_tick", br["ticks"].get<int32_t>()},
        {"stars", br["stars"].get<int32_t>()},
        {"destruction_pct", br["destruction_pct"].get<int32_t>()},
        {"deployments", deployments},
        {"rally_ticks", rallyTicks},
        {"result_hash", br["result_hash"].get<std::string>()}
    };

    EXPECT_TRUE(defender.verifyLanResult(snapJson, resultPayload.dump()));

    // Tampered stars rejected
    {
        auto bad = resultPayload;
        bad["stars"] = (br["stars"].get<int32_t>() + 1) % 4;
        EXPECT_FALSE(defender.verifyLanResult(snapJson, bad.dump()));
    }

    // Tampered result_hash rejected
    {
        auto bad = resultPayload;
        bad["result_hash"] = "0000000000000000";
        EXPECT_FALSE(defender.verifyLanResult(snapJson, bad.dump()));
    }

    // Tampered destruction_pct rejected
    {
        auto bad = resultPayload;
        bad["destruction_pct"] = (br["destruction_pct"].get<int32_t>() + 1) % 101;
        EXPECT_FALSE(defender.verifyLanResult(snapJson, bad.dump()));
    }

    // Out-of-band deployment rejected
    {
        auto bad = resultPayload;
        bad["deployments"][0]["x_mt"] = 20000;
        bad["deployments"][0]["y_mt"] = 20000;
        EXPECT_FALSE(defender.verifyLanResult(snapJson, bad.dump()));
    }
}

TEST(LanSnapshotAndVerifyTest, LanResultAppliedEnforcesChestCapCooldownAndUnconfirmed) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine attacker = makeStarterVillage(cfg, "Chief_Atk", "Atk Village");
    Engine defender = makeStarterVillage(cfg, "Chief_Def", "Def Village");

    const int64_t t0 = 1797100000000LL;
    const std::string baseSnapJson = Snapshot::toJson(Snapshot::make(defender.state(), cfg));

    auto makePeerSnapJson = [&](const std::string& pid) {
        auto j = parseJson(baseSnapJson);
        j["player_id"] = pid;
        return j.dump();
    };

    auto runQuickLanBattle = [&](const std::string& pid, int64_t epochMs, bool& outOk, std::string& outCode) {
        const auto beginRes = attacker.execute(nlohmann::json{
            {"cmd", "BATTLE_BEGIN_LAN"},
            {"snapshot", makePeerSnapJson(pid)},
            {"seed", "777"},
            {"epoch_ms", epochMs}
        }.dump());
        outOk = beginRes.ok;
        outCode = beginRes.code;
        if (!beginRes.ok) return std::string("");
        const std::string bid = parseJson(beginRes.dataJson).value("battle_id", "");

        const auto cards = parseJson(attacker.query("battle_cards", "{}"));
        if (!cards["cards"].empty()) {
            const std::string uid = cards["cards"][0]["unit_ids"][0].get<std::string>();
            EXPECT_TRUE(attacker.execute(nlohmann::json{
                {"cmd", "DEPLOY_UNIT"},
                {"unit_id", uid},
                {"x_mt", 15500},
                {"y_mt", 1500}
            }.dump()).ok);
        }
        attacker.battleStep(10);
        EXPECT_TRUE(attacker.execute(nlohmann::json{{"cmd", "RETREAT"}}.dump()).ok);
        return bid;
    };

    // 1. Accepted 2-star win grants 10 min prod + 2*2 = 4 Gold
    const int64_t woodBefore = attacker.state().resources.wood_milli;
    const int64_t stoneBefore = attacker.state().resources.stone_milli;
    const int64_t foodBefore = attacker.state().resources.food_milli;
    const int64_t goldBefore = attacker.state().resources.gold_milli;

    const int64_t expectedWood =
        (ratePerHourMilli(attacker.state(), cfg, Resource::Wood) * cfg.constants().lan.chest_minutes_of_production) / 60LL;
    const int64_t expectedStone =
        (ratePerHourMilli(attacker.state(), cfg, Resource::Stone) * cfg.constants().lan.chest_minutes_of_production) / 60LL;
    const int64_t expectedFood =
        (ratePerHourMilli(attacker.state(), cfg, Resource::Food) * cfg.constants().lan.chest_minutes_of_production) / 60LL;
    const int64_t expectedGold = static_cast<int64_t>(cfg.constants().lan.chest_gold_per_star) * 2LL * 1000LL;

    bool ok = false;
    std::string code;
    const std::string b1 = runQuickLanBattle("peer-1", t0, ok, code);
    ASSERT_TRUE(ok);
    ASSERT_TRUE(attacker.execute(nlohmann::json{
        {"cmd", "COMMIT_BATTLE"},
        {"epoch_ms", t0 + 5000LL}
    }.dump()).ok);

    const auto apply1 = attacker.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", b1},
        {"accepted", true},
        {"defender_id", "peer-1"},
        {"stars", 2},
        {"shield_until_epoch_ms", t0 + 900000LL},
        {"epoch_ms", t0 + 5000LL}
    }.dump());
    ASSERT_TRUE(apply1.ok) << apply1.code;
    const auto d1 = parseJson(apply1.dataJson);
    EXPECT_TRUE(d1.value("chest_granted", false));
    EXPECT_EQ(attacker.state().resources.wood_milli - woodBefore, expectedWood);
    EXPECT_EQ(attacker.state().resources.stone_milli - stoneBefore, expectedStone);
    EXPECT_EQ(attacker.state().resources.food_milli - foodBefore, expectedFood);
    EXPECT_EQ(attacker.state().resources.gold_milli - goldBefore, expectedGold);

    // 2. Attacking same peer-1 within 60 minutes fails with ERR_COOLDOWN
    runQuickLanBattle("peer-1", t0 + 1800000LL, ok, code);
    EXPECT_FALSE(ok);
    EXPECT_EQ(code, "ERR_COOLDOWN");

    // Directly applying LAN_RESULT_APPLIED on peer-1 inside cooldown also returns ERR_COOLDOWN
    const auto cdApply = attacker.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", "fake-cd"},
        {"accepted", true},
        {"defender_id", "peer-1"},
        {"stars", 1},
        {"epoch_ms", t0 + 1800000LL}
    }.dump());
    EXPECT_FALSE(cdApply.ok);
    EXPECT_EQ(cdApply.code, "ERR_COOLDOWN");

    // 3. Fill remaining 4 chests (total 5 / 24h), then 6th different peer returns cap_reached and grants 0 chest
    for (int i = 2; i <= 5; ++i) {
        const auto res = attacker.execute(nlohmann::json{
            {"cmd", "LAN_RESULT_APPLIED"},
            {"battle_id", "b-cap-" + std::to_string(i)},
            {"accepted", true},
            {"defender_id", "peer-" + std::to_string(i)},
            {"stars", 1},
            {"epoch_ms", t0 + 10000LL + i * 1000LL}
        }.dump());
        ASSERT_TRUE(res.ok) << res.code;
        EXPECT_TRUE(parseJson(res.dataJson).value("chest_granted", false));
    }

    const int64_t goldAtCap = attacker.state().resources.gold_milli;
    const auto res6 = attacker.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", "b-cap-6"},
        {"accepted", true},
        {"defender_id", "peer-6"},
        {"stars", 3},
        {"epoch_ms", t0 + 30000LL}
    }.dump());
    ASSERT_TRUE(res6.ok) << res6.code;
    const auto d6 = parseJson(res6.dataJson);
    EXPECT_FALSE(d6.value("chest_granted", true));
    EXPECT_TRUE(d6.value("cap_reached", false));
    EXPECT_EQ(attacker.state().resources.gold_milli, goldAtCap);

    // 4. accepted == false grants 0 chest & 0 defender shield while keeping survivor XP
    Engine atk2 = makeStarterVillage(cfg, "Chief_Atk2", "Atk Village 2");
    const std::string bUnconf = "b-unconf";
    ASSERT_TRUE(atk2.execute(nlohmann::json{
        {"cmd", "BATTLE_BEGIN_LAN"},
        {"snapshot", makePeerSnapJson("peer-unconf")},
        {"seed", "99"},
        {"epoch_ms", t0},
        {"battle_id", bUnconf}
    }.dump()).ok);
    // Deploy hero against buildings briefly so hero earns XP and survives on Retreat
    ASSERT_TRUE(atk2.execute(nlohmann::json{
        {"cmd", "DEPLOY_UNIT"},
        {"unit_id", "hero_01"},
        {"x_mt", 18500},
        {"y_mt", 1500}
    }.dump()).ok);
    atk2.battleStep(100);
    ASSERT_TRUE(atk2.execute(nlohmann::json{{"cmd", "RETREAT"}}.dump()).ok);
    const int64_t goldUnconfBefore = atk2.state().resources.gold_milli;
    ASSERT_TRUE(atk2.execute(nlohmann::json{
        {"cmd", "COMMIT_BATTLE"},
        {"epoch_ms", t0 + 10000LL}
    }.dump()).ok);
    EXPECT_GT(atk2.state().army.hero.xp, 0);

    const auto applyUnconf = atk2.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", bUnconf},
        {"accepted", false},
        {"defender_id", "peer-unconf"},
        {"stars", 3},
        {"shield_until_epoch_ms", 0},
        {"epoch_ms", t0 + 10000LL}
    }.dump());
    ASSERT_TRUE(applyUnconf.ok);
    EXPECT_FALSE(parseJson(applyUnconf.dataJson).value("chest_granted", true));
    EXPECT_EQ(atk2.state().resources.gold_milli, goldUnconfBefore);
    EXPECT_EQ(atk2.state().lan.shield_until_epoch_ms, 0);

    // 5. Defender role updates shield_until_epoch_ms only when accepted == true
    ASSERT_TRUE(defender.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", "def-1"},
        {"role", "defender"},
        {"accepted", false},
        {"shield_until_epoch_ms", t0 + 900000LL}
    }.dump()).ok);
    EXPECT_EQ(defender.state().lan.shield_until_epoch_ms, 0);

    ASSERT_TRUE(defender.execute(nlohmann::json{
        {"cmd", "LAN_RESULT_APPLIED"},
        {"battle_id", "def-2"},
        {"role", "defender"},
        {"accepted", true},
        {"shield_until_epoch_ms", t0 + 900000LL}
    }.dump()).ok);
    EXPECT_EQ(defender.state().lan.shield_until_epoch_ms, t0 + 900000LL);
    const auto defMeta = parseJson(defender.query("lan_snapshot_meta", "{}"));
    EXPECT_EQ(defMeta["shield_until_epoch"].get<int64_t>(), t0 + 900000LL);
}

}  // namespace
}  // namespace clashdev
