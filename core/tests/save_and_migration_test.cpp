#include <gtest/gtest.h>

#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/save_codec.h>
#include <clashdev/state.h>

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

TEST(SaveAndMigrationTest, NewGameStarterVillageSeeding) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine e(cfg);
    // Name validation
    EXPECT_EQ(e.execute(R"({"cmd":"NEW_GAME","chief_name":"Ab","village_name":"Valid","crest_id":"shield_01"})").code,
              "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"NEW_GAME","chief_name":"Chief_1","village_name":"Valid","crest_id":"bad_crest"})").code,
              "ERR_BAD_PARAMS");

    auto res = e.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Ragnar",
        "village_name": "Ironwood Keep",
        "crest_id": "shield_01"
    })");
    ASSERT_TRUE(res.ok) << res.code;

    const nlohmann::json hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["town_hall_level"], 1);
    EXPECT_EQ(hud["resources"]["wood_milli"], 500000);
    EXPECT_EQ(hud["resources"]["stone_milli"], 400000);
    EXPECT_EQ(hud["resources"]["food_milli"], 500000);
    EXPECT_EQ(hud["resources"]["gold_milli"], 50000);
    EXPECT_EQ(hud["builders_total"], 2);
    EXPECT_EQ(hud["builders_busy"], 0);

    const nlohmann::json blds = nlohmann::json::parse(e.query("buildings", "{}"));
    ASSERT_EQ(blds["buildings"].size(), 6u);  // 5 starter buildings + ruined ancient_gold_mine

    bool sawRuinedMine = false;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "ancient_gold_mine") {
            sawRuinedMine = true;
            EXPECT_EQ(b["state"], "ruined");
            EXPECT_EQ(b["grid_x"], 4);
            EXPECT_EQ(b["grid_y"], 32);
        }
    }
    EXPECT_TRUE(sawRuinedMine);
}

TEST(SaveAndMigrationTest, RoundTripAndSha256ChecksumVerification) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine e1(cfg);
    ASSERT_TRUE(e1.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Alex",
        "village_name": "Ironwood Keep",
        "crest_id": "crown_01"
    })").ok);
    ASSERT_TRUE(e1.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})").ok);
    e1.advance(5000);
    ASSERT_TRUE(e1.execute(R"({"cmd":"SET_SETTING","key":"colorblind","value":true})").ok);

    const std::string saved = e1.serializeSave();
    ASSERT_FALSE(saved.empty());

    // Valid load into fresh Engine
    Engine e2(cfg);
    EXPECT_EQ(e2.loadSave(saved), 0);
    EXPECT_EQ(e2.query("hud", "{}"), e1.query("hud", "{}"));
    EXPECT_EQ(e2.query("buildings", "{}"), e1.query("buildings", "{}"));
    EXPECT_EQ(e2.query("queue", "{}"), e1.query("queue", "{}"));
    EXPECT_EQ(e2.query("settings", "{}"), e1.query("settings", "{}"));

    // Tamper 1 character in village_name -> ERR_SAVE_CORRUPT
    std::string tampered = saved;
    const size_t pos = tampered.find("Ironwood Keep");
    ASSERT_NE(pos, std::string::npos);
    tampered[pos] = 'X';
    Engine e3(cfg);
    EXPECT_EQ(e3.loadSave(tampered), errorCodeIndex(ErrorCode::ERR_SAVE_CORRUPT));

    // Malformed JSON -> ERR_SAVE_CORRUPT
    EXPECT_EQ(e3.loadSave("{not json"), errorCodeIndex(ErrorCode::ERR_SAVE_CORRUPT));
}

TEST(SaveAndMigrationTest, LegacySaveVersion0MigrationAndTooNewRejection) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    const nlohmann::json legacy = {
        {"meta", {
            {"save_version", 0},
            {"player_id", "3f2b8c1e-5d4a-4b7e-9a10-2c6d8e0f1a23"},
            {"chief_name", "Chief_Legacy"},
            {"village_name", "Old Keep"}
        }},
        {"town_hall_level", 2},
        {"resources", {
            {"wood", 2450.5},
            {"stone", 1820.0},
            {"food", 3100.75},
            {"gold", 145.0}
        }},
        {"builders", nlohmann::json::array({
            {{"id", "chief"}, {"type", "chief"}, {"assigned_project_id", nullptr}}
        })},
        {"buildings", nlohmann::json::array({
            {{"id", "bld_th_01"}, {"type", "town_hall"}, {"level", 2}, {"grid_x", 18}, {"grid_y", 18}, {"state", "active"}, {"assigned_worker_ids", nlohmann::json::array()}}
        })}
    };

    ErrorCode err = ErrorCode::OK;
    const nlohmann::json migrated = SaveMigrator::migrate(legacy, &err);
    ASSERT_EQ(err, ErrorCode::OK);
    EXPECT_EQ(migrated["meta"]["save_version"], 1);
    EXPECT_EQ(migrated["resources"]["wood_milli"], 2450500);
    EXPECT_EQ(migrated["resources"]["stone_milli"], 1820000);
    EXPECT_EQ(migrated["resources"]["food_milli"], 3100750);
    EXPECT_EQ(migrated["resources"]["gold_milli"], 145000);
    EXPECT_EQ(migrated["resources"]["wood_rem"], 0);

    // Load via Engine::loadSave (v0 migration may lack checksum; loadSave accepts migrated v0 or re-verifies)
    Engine e(cfg);
    EXPECT_EQ(e.loadSave(legacy.dump()), 0);
    const nlohmann::json hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["resources"]["wood_milli"], 2450500);
    EXPECT_EQ(hud["resources"]["food_milli"], 3100750);

    // Future version -> ERR_SAVE_TOO_NEW
    nlohmann::json future = migrated;
    future["meta"]["save_version"] = 99;
    EXPECT_EQ(e.loadSave(future.dump()), errorCodeIndex(ErrorCode::ERR_SAVE_TOO_NEW));
}

TEST(SaveAndMigrationTest, OverCapConfigSafetyBlocksExtraPlacement) {
    const std::string assetsDir = CLASHDEV_ASSETS_DIR;
    const std::string cfgJsonStr = readTextFile(assetsDir + "/game_config.json");
    const std::string campJsonStr = readTextFile(assetsDir + "/campaign_levels.json");

    const GameConfig cfgNormal = GameConfig::load(cfgJsonStr, campJsonStr);
    Engine e1(cfgNormal);
    ASSERT_TRUE(e1.execute(R"({"cmd":"NEW_GAME","chief_name":"Chief_Cap","village_name":"Wall Keep","crest_id":"shield_01"})").ok);
    e1.resolveOffline(36000);
    ASSERT_EQ(e1.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,10],[11,10],[12,10],[13,10],[14,10],[15,10],[16,10],[17,10],[18,10],[19,10],[20,10],[21,10]]})").code,
              "OK");
    e1.resolveOffline(3600);
    const std::string saveWith12Walls = e1.serializeSave();

    // Mutate config so TH1 wall cap = 10
    nlohmann::json reducedCfgJson = nlohmann::json::parse(cfgJsonStr);
    reducedCfgJson["town_hall_limits"]["1"]["wall"] = 10;
    const GameConfig cfgReduced = GameConfig::load(reducedCfgJson.dump(), campJsonStr);

    Engine e2(cfgReduced);
    ASSERT_EQ(e2.loadSave(saveWith12Walls), 0);

    // All 12 walls remain intact, over_cap is true, and placing a 13th wall is blocked with ERR_LIMIT
    const nlohmann::json blds = nlohmann::json::parse(e2.query("buildings", "{}"));
    int wallCount = 0;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "wall") ++wallCount;
    }
    EXPECT_EQ(wallCount, 12);
    EXPECT_TRUE(blds["over_cap"]["wall"].get<bool>());
    EXPECT_EQ(e2.execute(R"({"cmd":"PLACE_WALL_LINE","tiles":[[10,11]]})").code, "ERR_LIMIT");
}

TEST(SaveAndMigrationTest, SetSettingValidationAndIdentityEdits) {
    const GameConfig cfg = loadTestConfig();

    Engine e(cfg);
    ASSERT_EQ(e.execute(R"({"cmd":"NEW_GAME","chief_name":"Chief_One","village_name":"Oakridge","crest_id":"shield_01"})").code,
              "OK");

    // Valid numeric & enum bounds (SPEC §30.6)
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"sfx_volume","value":0})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"sfx_volume","value":100})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"music_volume","value":45})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"text_scale","value":115})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"text_scale","value":130})").code, "OK");

    // Out-of-range / wrong-type rejections
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"sfx_volume","value":-1})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"sfx_volume","value":101})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"music_volume","value":150})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"text_scale","value":120})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"haptics","value":1})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"unknown_key","value":true})").code, "ERR_BAD_PARAMS");

    // Identity fields editable in Settings (SPEC §11.1, OQ-008)
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"chief_name","value":"Al"})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"chief_name","value":"0123456789abcdefX"})").code,
              "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"village_name","value":"AB"})").code, "ERR_BAD_PARAMS");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"crest_id","value":"bogus_crest"})").code, "ERR_BAD_PARAMS");

    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"chief_name","value":"  Chief_Valen  "})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"village_name","value":"Stonehelm Keep"})").code, "OK");
    EXPECT_EQ(e.execute(R"({"cmd":"SET_SETTING","key":"crest_id","value":"crown_01"})").code, "OK");

    const nlohmann::json hud = nlohmann::json::parse(e.query("hud", "{}"));
    EXPECT_EQ(hud["chief_name"].get<std::string>(), "Chief_Valen");
    EXPECT_EQ(hud["village_name"].get<std::string>(), "Stonehelm Keep");
    EXPECT_EQ(hud["crest_id"].get<std::string>(), "crown_01");
}

TEST(SaveAndMigrationTest, TypeConfusedJsonReturnsErrSaveCorruptWithoutThrowing) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());
    Engine e(cfg);

    // 1. Legacy v0 save with type-confused resources and settings
    const std::string badV0 = R"({
        "resources": { "wood": [1, 2], "stone": 100 },
        "town_hall_level": "one"
    })";
    EXPECT_EQ(e.loadSave(badV0), static_cast<int32_t>(ErrorCode::ERR_SAVE_CORRUPT));

    // 2. Valid v1 base save mutated with type-confused building coordinate + matching checksum via serialized dump
    ASSERT_TRUE(e.execute(R"({"cmd":"NEW_GAME","chief_name":"ChiefValen","village_name":"StoneHold","crest_id":"shield_01"})").ok);
    nlohmann::json corruptedObj = toJson(e.state());
    corruptedObj["buildings"][0]["grid_x"] = "not_an_int";
    GameState parsedOut;
    ErrorCode migErr = ErrorCode::OK;
    const nlohmann::json mig = SaveMigrator::migrate(corruptedObj, &migErr);
    EXPECT_EQ(migErr, ErrorCode::OK);
    // Serialize via fromJson / loadWithChecksum path with type-confused value in v0 & v1:
    EXPECT_EQ(e.loadSave(mig.dump()), static_cast<int32_t>(ErrorCode::ERR_SAVE_CORRUPT));
    EXPECT_EQ(loadWithChecksum(R"({"meta":{"save_version":"one"}})", parsedOut), ErrorCode::ERR_SAVE_CORRUPT);
    EXPECT_EQ(loadWithChecksum(R"({"resources":{"wood":"invalid"}})", parsedOut), ErrorCode::ERR_SAVE_CORRUPT);
    // Direct fromJson on corrupted tree never throws:
    EXPECT_NO_THROW({ (void)fromJson(corruptedObj); });
}

}  // namespace
}  // namespace clashdev
