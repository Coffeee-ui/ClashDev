#include <gtest/gtest.h>

#include <clashdev/campaign.h>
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

std::string normalizeLf(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    for (const char c : s) {
        if (c != '\r') {
            out.push_back(c);
        }
    }
    while (!out.empty() && out.back() == '\n') {
        out.pop_back();
    }
    return out;
}

TEST(CampaignLayoutTest, BuilderMatchesCampaignLevelsJsonByteForByteAll20Levels) {
    const std::string assetsDir = CLASHDEV_ASSETS_DIR;
    const std::string cfgStr = readTextFile(assetsDir + "/game_config.json");
    const std::string campStr = readTextFile(assetsDir + "/campaign_levels.json");
    ASSERT_FALSE(cfgStr.empty());
    ASSERT_FALSE(campStr.empty());

    const GameConfig cfg = GameConfig::load(cfgStr, campStr);
    ASSERT_TRUE(cfg.isValid());
    ASSERT_EQ(cfg.campaignLevels().size(), 20u);

    for (int32_t lv = 1; lv <= 20; ++lv) {
        const CampaignLevelDef built = CampaignLayoutBuilder::build(lv);
        const CampaignLevelDef* fromJson = cfg.findCampaignLevel(lv);
        ASSERT_NE(fromJson, nullptr) << "Missing level " << lv;

        EXPECT_EQ(built.id, fromJson->id);
        EXPECT_EQ(built.act, fromJson->act);
        EXPECT_EQ(built.name, fromJson->name);
        EXPECT_EQ(built.recommended_th, fromJson->recommended_th);
        EXPECT_EQ(built.difficulty_tier, fromJson->difficulty_tier);
        EXPECT_EQ(built.is_boss, fromJson->is_boss);
        EXPECT_EQ(built.tent, fromJson->tent);
        EXPECT_EQ(built.walls.level, fromJson->walls.level);
        EXPECT_EQ(built.walls.tiles.size(), fromJson->walls.tiles.size()) << "Level " << lv;
        for (size_t i = 0; i < built.walls.tiles.size() && i < fromJson->walls.tiles.size(); ++i) {
            EXPECT_EQ(built.walls.tiles[i].first, fromJson->walls.tiles[i].first) << "Lv " << lv << " wall " << i;
            EXPECT_EQ(built.walls.tiles[i].second, fromJson->walls.tiles[i].second) << "Lv " << lv << " wall " << i;
        }
        ASSERT_EQ(built.structures.size(), fromJson->structures.size()) << "Level " << lv;
        for (size_t i = 0; i < built.structures.size(); ++i) {
            EXPECT_EQ(built.structures[i].type, fromJson->structures[i].type);
            EXPECT_EQ(built.structures[i].level, fromJson->structures[i].level);
            EXPECT_EQ(built.structures[i].x, fromJson->structures[i].x);
            EXPECT_EQ(built.structures[i].y, fromJson->structures[i].y);
        }
        ASSERT_EQ(built.monsters.size(), fromJson->monsters.size()) << "Level " << lv;
        for (size_t i = 0; i < built.monsters.size(); ++i) {
            EXPECT_EQ(built.monsters[i].type, fromJson->monsters[i].type);
            EXPECT_EQ(built.monsters[i].level, fromJson->monsters[i].level);
            EXPECT_EQ(built.monsters[i].x, fromJson->monsters[i].x);
            EXPECT_EQ(built.monsters[i].y, fromJson->monsters[i].y);
        }
        EXPECT_EQ(built.first_clear_loot.wood, fromJson->first_clear_loot.wood);
        EXPECT_EQ(built.first_clear_loot.stone, fromJson->first_clear_loot.stone);
        EXPECT_EQ(built.first_clear_loot.food, fromJson->first_clear_loot.food);
        EXPECT_EQ(built.first_clear_loot.gold, fromJson->first_clear_loot.gold);
    }

    const std::string generatedAll = CampaignLayoutBuilder::buildAllCanonicalJson();
    EXPECT_EQ(generatedAll, normalizeLf(campStr));
}

}  // namespace
}  // namespace clashdev
