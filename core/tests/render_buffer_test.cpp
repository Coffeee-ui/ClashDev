#include <gtest/gtest.h>

#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <nlohmann/json.hpp>

#include <cstdint>
#include <cstring>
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

uint16_t readU16Le(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8u);
}

uint32_t readU32Le(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8u) |
           (static_cast<uint32_t>(p[2]) << 16u) |
           (static_cast<uint32_t>(p[3]) << 24u);
}

int32_t readI32Le(const uint8_t* p) {
    const uint32_t u = readU32Le(p);
    int32_t s = 0;
    std::memcpy(&s, &u, sizeof(s));
    return s;
}

TEST(RenderBufferTest, WritesValidCdrbHeaderAndStarterEntities) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine engine(cfg);
    ASSERT_TRUE(engine.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Render",
        "village_name": "Iso Keep",
        "crest_id": "shield_01"
    })").ok);

    // Advance 3 ticks (150ms) so sim_tick == 3
    engine.advance(150);

    std::vector<uint8_t> raw(65536u, 0u);
    RenderBuffer rb;
    rb.data = raw.data();
    rb.capacity = raw.size();

    engine.fillRender(rb);
    // Starter has 6 buildings (5 active + 1 ruined gold mine), 2 builders (chief, b_1), 1 farmer = 9 entities
    ASSERT_EQ(rb.entity_count, 9);
    EXPECT_EQ(readU32Le(raw.data() + 0), 0x43445242u);  // 'CDRB'
    EXPECT_EQ(readU32Le(raw.data() + 4), 1u);           // version
    EXPECT_EQ(readU32Le(raw.data() + 8), 9u);           // entity_count
    EXPECT_EQ(readU32Le(raw.data() + 12), 3u);          // tick

    bool sawTownHall = false;
    bool sawRuinedMine = false;
    int civilianCount = 0;
    for (int32_t i = 0; i < rb.entity_count; ++i) {
        const uint8_t* rec = raw.data() + 16 + static_cast<size_t>(i) * 32u;
        const uint16_t kind = readU16Le(rec + 4);
        const uint16_t typeId = readU16Le(rec + 6);
        const int32_t xMt = readI32Le(rec + 8);
        const int32_t yMt = readI32Le(rec + 12);
        const uint16_t wTiles = readU16Le(rec + 16);
        const uint16_t hTiles = readU16Le(rec + 18);
        const uint16_t hpBp = readU16Le(rec + 20);
        const uint8_t state = rec[24];
        const uint16_t flags = readU16Le(rec + 26);

        if (kind == 1 && typeId == 1) {
            sawTownHall = true;
            EXPECT_EQ(xMt, 18000);
            EXPECT_EQ(yMt, 18000);
            EXPECT_EQ(wTiles, 4u);
            EXPECT_EQ(hTiles, 4u);
            EXPECT_EQ(hpBp, 10000u);
            EXPECT_EQ(state, 0u);
        } else if (kind == 1 && typeId == 9) {
            sawRuinedMine = true;
            EXPECT_EQ(xMt, 4000);
            EXPECT_EQ(yMt, 32000);
            EXPECT_EQ(hpBp, 0u);
            EXPECT_EQ(state, 3u);
            EXPECT_NE(flags & 4u, 0u);
        } else if (kind == 2) {
            ++civilianCount;
        }
    }
    EXPECT_TRUE(sawTownHall);
    EXPECT_TRUE(sawRuinedMine);
    EXPECT_EQ(civilianCount, 3);
}

TEST(RenderBufferTest, ConstructingFlagSelectedBitAndTruncationSafety) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine engine(cfg);
    ASSERT_TRUE(engine.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Sel",
        "village_name": "Select Keep",
        "crest_id": "axe_01"
    })").ok);
    ASSERT_TRUE(engine.execute(R"({"cmd":"PLACE_BUILDING","type":"archer_tower","x":10,"y":10})").ok);

    const nlohmann::json blds = nlohmann::json::parse(engine.query("buildings", "{}"));
    std::string towerId;
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "archer_tower") {
            towerId = b["id"].get<std::string>();
        }
    }
    ASSERT_FALSE(towerId.empty());

    std::vector<uint8_t> raw(65536u, 0u);
    RenderBuffer rb{raw.data(), raw.size(), 0};
    engine.fillRender(rb, towerId);

    bool sawConstructingSelected = false;
    for (int32_t i = 0; i < rb.entity_count; ++i) {
        const uint8_t* rec = raw.data() + 16 + static_cast<size_t>(i) * 32u;
        const uint16_t kind = readU16Le(rec + 4);
        const uint16_t typeId = readU16Le(rec + 6);
        if (kind == 1 && typeId == 10) {
            sawConstructingSelected = true;
            EXPECT_EQ(rec[24], 1u);             // state constructing
            EXPECT_EQ(rec[25], 2u);             // anim constructing
            EXPECT_EQ(readU16Le(rec + 26), 3u); // bit0 selected | bit1 constructing
        }
    }
    EXPECT_TRUE(sawConstructingSelected);

    // Small buffer truncation safety: 16 + 2*32 = 80 bytes -> max 2 records
    std::vector<uint8_t> tiny(80u, 0u);
    RenderBuffer tinyRb{tiny.data(), tiny.size(), 0};
    engine.fillRender(tinyRb);
    EXPECT_EQ(tinyRb.entity_count, 2);
    EXPECT_EQ(readU32Le(tiny.data() + 8), 2u);
}

TEST(RenderBufferTest, BuildMenuAndBuildingInfoQueries) {
    const GameConfig cfg = loadTestConfig();
    ASSERT_TRUE(cfg.isValid());

    Engine engine(cfg);
    ASSERT_TRUE(engine.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Qry",
        "village_name": "Query Keep",
        "crest_id": "crown_01"
    })").ok);

    // Validate placement via build_menu query args
    const nlohmann::json menu = nlohmann::json::parse(
        engine.query("build_menu", R"({"check_type":"miner","x":4,"y":10})"));
    ASSERT_TRUE(menu.contains("items"));
    EXPECT_TRUE(menu["placement_check"]["valid"].get<bool>());
    EXPECT_EQ(menu["placement_check"]["code"], "OK");

    const nlohmann::json badMenu = nlohmann::json::parse(
        engine.query("build_menu", R"({"check_type":"fishing_port","x":10,"y":10})"));
    EXPECT_FALSE(badMenu["placement_check"]["valid"].get<bool>());
    EXPECT_EQ(badMenu["placement_check"]["code"], "ERR_NEEDS_COAST");

    // Tap lookup at Town Hall tile (19,19) -> building_info
    const nlohmann::json thInfo = nlohmann::json::parse(
        engine.query("building_info", R"({"x":19,"y":19})"));
    EXPECT_TRUE(thInfo["found"].get<bool>());
    EXPECT_EQ(thInfo["type"], "town_hall");
    EXPECT_EQ(thInfo["level"], 1);
    EXPECT_FALSE(thInfo["can_upgrade"].get<bool>());
    EXPECT_EQ(thInfo["upgrade_error"], "ERR_INSUFFICIENT_RESOURCES");
}

}  // namespace
}  // namespace clashdev
