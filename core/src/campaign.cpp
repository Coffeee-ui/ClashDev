#include <clashdev/campaign.h>
#include <clashdev/math.h>

#include <algorithm>
#include <array>
#include <sstream>
#include <string>
#include <utility>
#include <vector>

namespace clashdev {
namespace {

struct RingSpec {
    int32_t x0;
    int32_t y0;
    int32_t x1;
    int32_t y1;
};

struct WallAlloc {
    int32_t ring;
    char gate_side;
    int32_t count;
};

struct DefenseAlloc {
    std::string type;
    int32_t level;
};

struct MonsterAlloc {
    std::string type;
    int32_t level;
    int32_t count;
};

struct LevelBlueprint {
    int32_t id;
    int32_t act;
    const char* name;
    int32_t recommended_th;
    int32_t difficulty_tier;
    bool is_boss;
    const char* tent;
    int32_t hut_count;
    std::vector<DefenseAlloc> cannons;
    std::vector<DefenseAlloc> archers;
    std::vector<DefenseAlloc> mortars;
    int32_t wall_level;
    std::vector<WallAlloc> wall_allocs;
    std::vector<MonsterAlloc> bosses;
    std::vector<MonsterAlloc> garrison;
    ResourceCost first_clear_loot;
};

std::vector<std::pair<int32_t, int32_t>> ringWallTiles(const WallAlloc& alloc) {
    static constexpr RingSpec kRings[4] = {
        {15, 15, 23, 23},
        {11, 11, 27, 27},
        {7, 7, 31, 31},
        {3, 3, 35, 35}
    };
    const RingSpec r = kRings[std::clamp(alloc.ring, 0, 3)];
    std::vector<std::pair<int32_t, int32_t>> perim;
    for (int32_t x = r.x0; x <= r.x1; ++x) perim.emplace_back(x, r.y0);
    for (int32_t y = r.y0 + 1; y <= r.y1; ++y) perim.emplace_back(r.x1, y);
    for (int32_t x = r.x1 - 1; x >= r.x0; --x) perim.emplace_back(x, r.y1);
    for (int32_t y = r.y1 - 1; y > r.y0; --y) perim.emplace_back(r.x0, y);

    std::pair<int32_t, int32_t> gate{19, r.y1};
    if (alloc.gate_side == 'N') gate = {19, r.y0};
    else if (alloc.gate_side == 'E') gate = {r.x1, 19};
    else if (alloc.gate_side == 'W') gate = {r.x0, 19};

    size_t gateIdx = 0;
    for (size_t i = 0; i < perim.size(); ++i) {
        if (perim[i] == gate) {
            gateIdx = i;
            break;
        }
    }

    std::vector<std::pair<int32_t, int32_t>> rotated;
    rotated.reserve(perim.size() - 1);
    for (size_t step = 1; step < perim.size(); ++step) {
        rotated.push_back(perim[(gateIdx + step) % perim.size()]);
    }

    std::vector<std::pair<int32_t, int32_t>> out;
    const size_t n = rotated.size();
    size_t left = 0;
    size_t right = (n > 0) ? (n - 1) : 0;
    bool takeLeft = true;
    while (static_cast<int32_t>(out.size()) < alloc.count && left <= right) {
        if (takeLeft) {
            out.push_back(rotated[left++]);
        } else {
            out.push_back(rotated[right--]);
        }
        takeLeft = !takeLeft;
    }
    return out;
}

int32_t garrisonOrderRank(const std::string& type) {
    if (type == "orc_brute") return 0;
    if (type == "dire_wolf") return 1;
    if (type == "goblin_raider") return 2;
    return 3;  // goblin_slinger
}

const std::vector<LevelBlueprint>& allBlueprints() {
    static const std::vector<LevelBlueprint> kLevels = {
        {1, 1, "Broken Palisade", 1, 1, false, "command_tent", 2,
         {}, {{"archer_tower", 1}}, {}, 0, {},
         {}, {{"goblin_raider", 1, 4}},
         {150, 100, 150, 15}},
        {2, 1, "Forest Ambush", 1, 1, false, "command_tent", 0,
         {}, {{"archer_tower", 1}}, {}, 1, {{0, 'S', 6}},
         {}, {{"goblin_raider", 1, 4}, {"goblin_slinger", 1, 2}},
         {200, 150, 200, 20}},
        {3, 1, "Stone Quarry Camp", 1, 1, false, "command_tent", 0,
         {}, {{"archer_tower", 1}, {"archer_tower", 1}}, {}, 1, {{0, 'S', 10}},
         {}, {{"goblin_raider", 1, 6}, {"goblin_slinger", 1, 3}},
         {250, 250, 250, 25}},
        {4, 1, "Wolf Den Hollow", 1, 1, false, "command_tent", 0,
         {}, {{"archer_tower", 1}, {"archer_tower", 1}}, {}, 1, {{0, 'S', 12}},
         {}, {{"dire_wolf", 2, 4}, {"goblin_slinger", 2, 4}},
         {300, 300, 350, 30}},
        {5, 1, "BOSS: Skullcrusher's Gate", 1, 1, true, "fortress_tent", 0,
         {}, {{"archer_tower", 2}, {"archer_tower", 2}}, {}, 1, {{0, 'S', 16}},
         {{"siege_troll", 3, 1}}, {{"goblin_raider", 2, 6}, {"goblin_slinger", 2, 3}},
         {500, 500, 500, 75}},

        {6, 2, "Gunpowder Ridge", 2, 2, false, "command_tent", 0,
         {{"cannon", 1}}, {{"archer_tower", 2}}, {}, 2, {{0, 'S', 18}},
         {}, {{"dire_wolf", 2, 4}, {"goblin_raider", 2, 5}},
         {450, 400, 450, 35}},
        {7, 2, "Brute Barricade", 2, 2, false, "command_tent", 0,
         {{"cannon", 1}}, {{"archer_tower", 2}, {"archer_tower", 2}}, {}, 2, {{0, 'S', 20}},
         {}, {{"orc_brute", 2, 2}, {"goblin_slinger", 2, 4}},
         {550, 500, 550, 40}},
        {8, 2, "Twin Cannon Pass", 2, 2, false, "command_tent", 0,
         {{"cannon", 2}, {"cannon", 2}}, {}, {}, 2, {{0, 'S', 12}, {1, 'S', 10}},
         {}, {{"orc_brute", 3, 2}, {"dire_wolf", 3, 4}},
         {650, 650, 650, 45}},
        {9, 2, "Slinger's Perch", 2, 2, false, "command_tent", 0,
         {{"cannon", 2}}, {{"archer_tower", 2}, {"archer_tower", 2}}, {}, 2, {{0, 'S', 25}},
         {}, {{"orc_brute", 3, 3}, {"goblin_slinger", 3, 6}},
         {750, 750, 800, 50}},
        {10, 2, "BOSS: Ironjaw's Bastion", 2, 2, true, "fortress_tent", 0,
         {{"cannon", 2}, {"cannon", 2}}, {{"archer_tower", 2}, {"archer_tower", 2}}, {}, 2, {{0, 'S', 14}, {1, 'S', 14}},
         {{"armored_siege_troll", 5, 1}}, {{"orc_brute", 3, 2}, {"dire_wolf", 3, 4}},
         {1100, 1100, 1100, 120}},

        {11, 3, "Crater Valley", 3, 3, false, "command_tent", 0,
         {}, {{"archer_tower", 2}, {"archer_tower", 2}}, {{"mortar", 1}}, 3, {{0, 'S', 30}},
         {}, {{"dire_wolf", 3, 6}, {"goblin_slinger", 3, 4}},
         {950, 950, 1000, 55}},
        {12, 3, "Crossfire Canyon", 3, 3, false, "command_tent", 0,
         {{"cannon", 2}, {"cannon", 2}}, {}, {{"mortar", 1}}, 3, {{0, 'S', 31}, {1, 'S', 3}},
         {}, {{"orc_brute", 4, 3}, {"goblin_raider", 4, 5}},
         {1150, 1150, 1200, 60}},
        {13, 3, "Warg Pack Stronghold", 3, 3, false, "command_tent", 0,
         {{"cannon", 2}}, {{"archer_tower", 3}, {"archer_tower", 3}}, {{"mortar", 2}}, 3, {{0, 'S', 31}, {1, 'S', 7}},
         {}, {{"orc_brute", 4, 3}, {"dire_wolf", 4, 8}},
         {1350, 1350, 1400, 65}},
        {14, 3, "Artillery Fortress", 3, 3, false, "command_tent", 0,
         {{"cannon", 3}, {"cannon", 3}}, {}, {{"mortar", 2}, {"mortar", 2}}, 3, {{0, 'S', 31}, {1, 'S', 11}},
         {}, {{"orc_brute", 4, 4}, {"goblin_slinger", 4, 6}},
         {1550, 1550, 1600, 70}},
        {15, 3, "BOSS: Magma Chieftain", 3, 3, true, "fortress_tent", 0,
         {{"cannon", 3}, {"cannon", 3}}, {{"archer_tower", 3}, {"archer_tower", 3}}, {{"mortar", 2}, {"mortar", 2}}, 3, {{0, 'S', 31}, {1, 'S', 17}},
         {{"flame_siege_troll", 7, 1}}, {{"orc_brute", 4, 3}, {"dire_wolf", 4, 6}},
         {2200, 2200, 2200, 180}},

        {16, 4, "Obsidian Gatehouse", 4, 4, false, "command_tent", 0,
         {{"cannon", 4}, {"cannon", 4}}, {{"archer_tower", 4}, {"archer_tower", 4}, {"archer_tower", 4}}, {{"mortar", 3}, {"mortar", 3}}, 4, {{0, 'S', 31}, {1, 'S', 24}},
         {}, {{"orc_brute", 5, 5}, {"dire_wolf", 5, 6}, {"goblin_slinger", 5, 6}},
         {1900, 1900, 2000, 80}},
        {17, 4, "The Gauntlet", 4, 4, false, "command_tent", 0,
         {{"cannon", 4}, {"cannon", 4}, {"cannon", 4}}, {}, {{"mortar", 3}, {"mortar", 3}}, 4, {{0, 'S', 31}, {1, 'N', 34}},
         {}, {{"orc_brute", 5, 6}, {"goblin_raider", 5, 8}},
         {2250, 2250, 2400, 90}},
        {18, 4, "Dreadspire Keep", 4, 4, false, "command_tent", 0,
         {{"cannon", 4}, {"cannon", 4}, {"cannon", 4}}, {{"archer_tower", 4}, {"archer_tower", 4}, {"archer_tower", 4}}, {{"mortar", 4}, {"mortar", 4}}, 4, {{0, 'S', 31}, {1, 'N', 44}},
         {}, {{"orc_brute", 6, 6}, {"dire_wolf", 6, 8}, {"goblin_slinger", 6, 6}},
         {2650, 2650, 2800, 100}},
        {19, 4, "Royal Guard Sanctum", 5, 4, false, "command_tent", 0,
         {{"cannon", 5}, {"cannon", 5}, {"cannon", 5}}, {{"archer_tower", 5}, {"archer_tower", 5}, {"archer_tower", 5}, {"archer_tower", 5}}, {{"mortar", 5}, {"mortar", 5}}, 5, {{0, 'S', 31}, {1, 'N', 30}, {2, 'S', 24}},
         {}, {{"orc_brute", 6, 8}, {"dire_wolf", 6, 8}, {"goblin_slinger", 6, 8}},
         {3100, 3100, 3300, 115}},
        {20, 4, "FINAL BOSS: Obsidian Overlord", 5, 4, true, "fortress_tent", 0,
         {{"cannon", 5}, {"cannon", 5}, {"cannon", 5}}, {{"archer_tower", 5}, {"archer_tower", 5}, {"archer_tower", 5}, {"archer_tower", 5}}, {{"mortar", 5}, {"mortar", 5}}, 5, {{0, 'S', 31}, {1, 'N', 34}, {2, 'S', 35}},
         {{"siege_titan", 9, 1}, {"siege_troll", 7, 1}}, {{"orc_brute", 6, 6}, {"dire_wolf", 6, 8}},
         {5000, 5000, 5000, 300}},
    };
    return kLevels;
}

std::string escapeJsonStr(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    for (const char c : s) {
        if (c == '"' || c == '\\') {
            out.push_back('\\');
        }
        out.push_back(c);
    }
    return out;
}

}  // namespace

bool CampaignRules::isUnlocked(const GameState& state, int32_t levelId) {
    return levelId >= 1 && levelId <= 20 && levelId <= state.campaign_progress.highest_unlocked_level;
}

int32_t CampaignRules::unlocks(int32_t currentHighestUnlocked, int32_t completedLevelId, int32_t starsEarned) {
    int32_t highest = std::max<int32_t>(1, currentHighestUnlocked);
    if (starsEarned >= 1 && completedLevelId >= highest && completedLevelId < 20) {
        highest = completedLevelId + 1;
    }
    return highest;
}

int32_t CampaignRules::countRecentReplays(const GameState& state,
                                          const GameConfig& config,
                                          int32_t levelId,
                                          int64_t nowEpochMs) {
    if (nowEpochMs <= 0) {
        return 0;
    }
    const std::string key = std::to_string(levelId);
    const auto it = state.campaign_progress.replay_epochs_ms_by_level.find(key);
    if (it == state.campaign_progress.replay_epochs_ms_by_level.end()) {
        return 0;
    }
    const int64_t windowMs = static_cast<int64_t>(config.constants().campaign.replay_window_sec) * 1000LL;
    int32_t cnt = 0;
    for (const int64_t ep : it->second) {
        if (ep > 0 && nowEpochMs - ep < windowMs && ep <= nowEpochMs) {
            ++cnt;
        }
    }
    return cnt;
}

int32_t CampaignRules::replayMult(int32_t priorReplaysInWindow, const GameConfig& config) {
    const auto& table = config.constants().campaign.replay_fatigue_bp;
    if (table.empty()) {
        return 10000;
    }
    const size_t idx = static_cast<size_t>(std::max<int32_t>(0, priorReplaysInWindow));
    if (idx >= table.size()) {
        return table.back();
    }
    return table[idx];
}

CampaignLootOutcome CampaignRules::lootFor(const GameState& state,
                                           const GameConfig& config,
                                           const CampaignLevelDef& level,
                                           int32_t starsEarned,
                                           int64_t nowEpochMs) {
    CampaignLootOutcome out;
    const auto& cc = config.constants().campaign;
    const std::string key = std::to_string(level.id);

    int32_t prevPct = 0;
    const auto claimIt = state.campaign_progress.loot_claimed_pct_by_level.find(key);
    if (claimIt != state.campaign_progress.loot_claimed_pct_by_level.end()) {
        prevPct = claimIt->second;
    }
    out.prev_claimed_pct = prevPct;

    int32_t targetPct = 0;
    if (starsEarned >= 3) targetPct = cc.star3_pct_loot;
    else if (starsEarned == 2) targetPct = cc.star2_pct_loot;
    else if (starsEarned == 1) targetPct = cc.star1_pct_loot;

    const bool alreadyFinished = (prevPct >= cc.star3_pct_loot);
    if (!alreadyFinished) {
        out.is_replay = false;
        out.new_claimed_pct = std::max(prevPct, targetPct);
        const int32_t diffPct = out.new_claimed_pct - prevPct;
        if (diffPct > 0) {
            auto diffAmount = [&](int64_t fullVal) -> int64_t {
                const int64_t totalTarget = mul_bp(fullVal, static_cast<int64_t>(out.new_claimed_pct) * 100LL);
                const int64_t totalPrev = mul_bp(fullVal, static_cast<int64_t>(prevPct) * 100LL);
                return std::max<int64_t>(0, totalTarget - totalPrev);
            };
            out.loot.wood = diffAmount(level.first_clear_loot.wood);
            out.loot.stone = diffAmount(level.first_clear_loot.stone);
            out.loot.food = diffAmount(level.first_clear_loot.food);
            if (prevPct < cc.star3_pct_loot && out.new_claimed_pct >= cc.star3_pct_loot) {
                out.loot.gold = level.first_clear_loot.gold;
            }
        }
        return out;
    }

    // Replay on an already-100%-claimed level (SPEC §23.1)
    out.is_replay = true;
    out.new_claimed_pct = prevPct;
    const int32_t prior = countRecentReplays(state, config, level.id, nowEpochMs);
    out.fatigue_bp = replayMult(prior, config);

    int32_t starFracBp = 0;
    const auto sfIt = cc.replay_star_fraction_bp.find(std::clamp(starsEarned, 0, 3));
    if (sfIt != cc.replay_star_fraction_bp.end()) {
        starFracBp = sfIt->second;
    }
    auto replayAmount = [&](int64_t fullVal) -> int64_t {
        const int64_t r1 = mul_bp(fullVal, cc.replay_loot_bp);
        const int64_t r2 = mul_bp(r1, starFracBp);
        return mul_bp(r2, out.fatigue_bp);
    };
    out.loot.wood = replayAmount(level.first_clear_loot.wood);
    out.loot.stone = replayAmount(level.first_clear_loot.stone);
    out.loot.food = replayAmount(level.first_clear_loot.food);
    out.loot.gold = 0;
    return out;
}

void CampaignRules::recordOutcome(GameState& state,
                                  const CampaignLevelDef& level,
                                  int32_t starsEarned,
                                  const CampaignLootOutcome& outcome,
                                  int64_t nowEpochMs) {
    const std::string key = std::to_string(level.id);
    const int32_t prevStars = state.campaign_progress.stars_by_level[key];
    state.campaign_progress.stars_by_level[key] = std::max(prevStars, starsEarned);
    state.campaign_progress.highest_unlocked_level =
        unlocks(state.campaign_progress.highest_unlocked_level, level.id, starsEarned);
    const int32_t prevClaimed = state.campaign_progress.loot_claimed_pct_by_level[key];
    state.campaign_progress.loot_claimed_pct_by_level[key] = std::max(prevClaimed, outcome.new_claimed_pct);

    auto& epochs = state.campaign_progress.replay_epochs_ms_by_level[key];
    if (outcome.is_replay && starsEarned >= 1 && nowEpochMs > 0) {
        epochs.push_back(nowEpochMs);
    }
}

CampaignLevelDef CampaignLayoutBuilder::build(int32_t levelId) {
    const auto& bps = allBlueprints();
    if (levelId < 1 || static_cast<size_t>(levelId) > bps.size()) {
        return CampaignLevelDef{};
    }
    const LevelBlueprint& bp = bps[static_cast<size_t>(levelId - 1)];

    CampaignLevelDef out;
    out.id = bp.id;
    out.act = bp.act;
    out.name = bp.name;
    out.recommended_th = bp.recommended_th;
    out.difficulty_tier = bp.difficulty_tier;
    out.is_boss = bp.is_boss;
    out.tent = bp.tent;
    out.first_clear_loot = bp.first_clear_loot;

    std::array<bool, 40 * 40> occupied{};
    auto markRect = [&](int32_t x, int32_t y, int32_t w, int32_t h) {
        for (int32_t dy = 0; dy < h; ++dy) {
            for (int32_t dx = 0; dx < w; ++dx) {
                const int32_t tx = x + dx;
                const int32_t ty = y + dy;
                if (tx >= 0 && tx < 40 && ty >= 0 && ty < 40) {
                    occupied[static_cast<size_t>(ty * 40 + tx)] = true;
                }
            }
        }
    };

    // Tent at (18, 18)
    out.structures.push_back({bp.tent, 1, 18, 18});
    markRect(18, 18, 3, 3);

    // Huts (only Lv1 has 2)
    static constexpr std::pair<int32_t, int32_t> kHutSlots[4] = {
        {4, 4}, {34, 34}, {34, 4}, {4, 34}
    };
    for (int32_t i = 0; i < bp.hut_count && i < 4; ++i) {
        const auto pos = kHutSlots[i];
        out.structures.push_back({"hut", 1, pos.first, pos.second});
        markRect(pos.first, pos.second, 2, 2);
    }

    // Defense slots per SPEC §23.2
    static constexpr std::pair<int32_t, int32_t> kCannonSlots[8] = {
        {16, 16}, {21, 16}, {16, 21}, {21, 21}, {21, 25}, {16, 25}, {29, 18}, {8, 18}
    };
    static constexpr std::pair<int32_t, int32_t> kArcherSlots[10] = {
        {12, 18}, {25, 18}, {16, 12}, {21, 12}, {16, 25}, {21, 25}, {8, 18}, {29, 18}, {18, 8}, {18, 29}
    };
    static constexpr std::pair<int32_t, int32_t> kMortarSlots[4] = {
        {12, 12}, {24, 12}, {12, 24}, {24, 24}
    };

    auto rectFree = [&](int32_t x, int32_t y, int32_t w, int32_t h) -> bool {
        for (int32_t dy = 0; dy < h; ++dy) {
            for (int32_t dx = 0; dx < w; ++dx) {
                const int32_t tx = x + dx;
                const int32_t ty = y + dy;
                if (tx < 0 || tx >= 40 || ty < 0 || ty >= 40) return false;
                if (occupied[static_cast<size_t>(ty * 40 + tx)]) return false;
            }
        }
        return true;
    };

    for (const auto& c : bp.cannons) {
        for (const auto& slot : kCannonSlots) {
            if (rectFree(slot.first, slot.second, 2, 2)) {
                out.structures.push_back({c.type, c.level, slot.first, slot.second});
                markRect(slot.first, slot.second, 2, 2);
                break;
            }
        }
    }
    for (const auto& a : bp.archers) {
        for (const auto& slot : kArcherSlots) {
            if (rectFree(slot.first, slot.second, 2, 2)) {
                out.structures.push_back({a.type, a.level, slot.first, slot.second});
                markRect(slot.first, slot.second, 2, 2);
                break;
            }
        }
    }
    for (const auto& m : bp.mortars) {
        for (const auto& slot : kMortarSlots) {
            if (rectFree(slot.first, slot.second, 3, 3)) {
                out.structures.push_back({m.type, m.level, slot.first, slot.second});
                markRect(slot.first, slot.second, 3, 3);
                break;
            }
        }
    }

    // Walls
    out.walls.level = bp.wall_level;
    for (const auto& alloc : bp.wall_allocs) {
        const auto tiles = ringWallTiles(alloc);
        for (const auto& t : tiles) {
            out.walls.tiles.push_back(t);
            occupied[static_cast<size_t>(t.second * 40 + t.first)] = true;
        }
    }

    // Bosses first (fixed coords (19,24) and (19,13))
    static constexpr std::pair<int32_t, int32_t> kBossPos[2] = {{19, 24}, {19, 13}};
    size_t bossIdx = 0;
    for (const auto& b : bp.bosses) {
        for (int32_t i = 0; i < b.count && bossIdx < 2; ++i) {
            const auto pos = kBossPos[bossIdx++];
            out.monsters.push_back({b.type, b.level, pos.first, pos.second});
            occupied[static_cast<size_t>(pos.second * 40 + pos.first)] = true;
        }
    }

    // Garrison tiles in [8,30] x [8,30], skipping keep [15,23] and occupied tiles
    std::vector<std::pair<int32_t, int32_t>> freeTiles;
    for (int32_t y = 8; y <= 30; ++y) {
        for (int32_t x = 8; x <= 30; ++x) {
            if (x >= 15 && x <= 23 && y >= 15 && y <= 23) continue;
            if (occupied[static_cast<size_t>(y * 40 + x)]) continue;
            freeTiles.emplace_back(x, y);
        }
    }
    std::vector<std::pair<int32_t, int32_t>> garrisonSlots;
    garrisonSlots.reserve(freeTiles.size());
    for (size_t i = 0; i < freeTiles.size(); i += 3) {
        garrisonSlots.push_back(freeTiles[i]);
    }
    for (size_t i = 0; i < freeTiles.size(); ++i) {
        if (i % 3 != 0) {
            garrisonSlots.push_back(freeTiles[i]);
        }
    }

    std::vector<MonsterAlloc> sortedGarrison = bp.garrison;
    std::stable_sort(sortedGarrison.begin(), sortedGarrison.end(),
                     [](const MonsterAlloc& a, const MonsterAlloc& b) {
                         return garrisonOrderRank(a.type) < garrisonOrderRank(b.type);
                     });
    size_t gSlot = 0;
    for (const auto& g : sortedGarrison) {
        for (int32_t c = 0; c < g.count && gSlot < garrisonSlots.size(); ++c) {
            const auto pos = garrisonSlots[gSlot++];
            out.monsters.push_back({g.type, g.level, pos.first, pos.second});
        }
    }
    return out;
}

std::string CampaignLayoutBuilder::toCanonicalJson(const CampaignLevelDef& lv) {
    std::ostringstream ss;
    ss << "{\"id\":" << lv.id
       << ",\"act\":" << lv.act
       << ",\"name\":\"" << escapeJsonStr(lv.name) << "\""
       << ",\"recommended_th\":" << lv.recommended_th
       << ",\"difficulty_tier\":" << lv.difficulty_tier
       << ",\"is_boss\":" << (lv.is_boss ? "true" : "false")
       << ",\"tent\":\"" << escapeJsonStr(lv.tent) << "\""
       << ",\"structures\":[";
    for (size_t i = 0; i < lv.structures.size(); ++i) {
        if (i > 0) ss << ',';
        const auto& s = lv.structures[i];
        ss << "{\"type\":\"" << escapeJsonStr(s.type) << "\""
           << ",\"level\":" << s.level
           << ",\"x\":" << s.x
           << ",\"y\":" << s.y << "}";
    }
    ss << "],\"walls\":{\"level\":" << lv.walls.level << ",\"tiles\":[";
    for (size_t i = 0; i < lv.walls.tiles.size(); ++i) {
        if (i > 0) ss << ',';
        ss << "[" << lv.walls.tiles[i].first << "," << lv.walls.tiles[i].second << "]";
    }
    ss << "]},\"monsters\":[";
    for (size_t i = 0; i < lv.monsters.size(); ++i) {
        if (i > 0) ss << ',';
        const auto& m = lv.monsters[i];
        ss << "{\"type\":\"" << escapeJsonStr(m.type) << "\""
           << ",\"level\":" << m.level
           << ",\"x\":" << m.x
           << ",\"y\":" << m.y << "}";
    }
    ss << "],\"first_clear_loot\":{"
       << "\"wood\":" << lv.first_clear_loot.wood
       << ",\"stone\":" << lv.first_clear_loot.stone
       << ",\"food\":" << lv.first_clear_loot.food
       << ",\"gold\":" << lv.first_clear_loot.gold
       << "}}";
    return ss.str();
}

std::string CampaignLayoutBuilder::buildAllCanonicalJson() {
    std::ostringstream ss;
    ss << "{\"schema_version\":1,\"data_patch_version\":0,\"levels\":[";
    for (int32_t lv = 1; lv <= 20; ++lv) {
        if (lv > 1) ss << ',';
        ss << toCanonicalJson(build(lv));
    }
    ss << "]}";
    return ss.str();
}

}  // namespace clashdev
