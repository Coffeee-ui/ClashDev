#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <cstdint>
#include <string>

namespace clashdev {

struct CampaignLootOutcome {
    ResourceBundle loot;
    bool is_replay = false;
    int32_t prev_claimed_pct = 0;
    int32_t new_claimed_pct = 0;
    int32_t fatigue_bp = 10000;
};

class CampaignRules {
public:
    static bool isUnlocked(const GameState& state, int32_t levelId);
    static int32_t unlocks(int32_t currentHighestUnlocked, int32_t completedLevelId, int32_t starsEarned);
    static int32_t countRecentReplays(const GameState& state,
                                      const GameConfig& config,
                                      int32_t levelId,
                                      int64_t nowEpochMs);
    static int32_t replayMult(int32_t priorReplaysInWindow, const GameConfig& config);
    static CampaignLootOutcome lootFor(const GameState& state,
                                       const GameConfig& config,
                                       const CampaignLevelDef& level,
                                       int32_t starsEarned,
                                       int64_t nowEpochMs);
    static void recordOutcome(GameState& state,
                              const CampaignLevelDef& level,
                              int32_t starsEarned,
                              const CampaignLootOutcome& outcome,
                              int64_t nowEpochMs);
};

class CampaignLayoutBuilder {
public:
    static CampaignLevelDef build(int32_t levelId);
    static std::string toCanonicalJson(const CampaignLevelDef& level);
    static std::string buildAllCanonicalJson();
};

}  // namespace clashdev
