#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <string>
#include <vector>

namespace clashdev {

struct BuilderEvent {
    std::string type;
    std::string id;
};

class BuilderQueue {
public:
    static ErrorCode validatePlacement(const GameState& state,
                                       const GameConfig& config,
                                       const std::string& type,
                                       int32_t x,
                                       int32_t y,
                                       const std::string& ignoreBuildingId = "");

    static ErrorCode placeBuilding(GameState& state,
                                   const GameConfig& config,
                                   const std::string& type,
                                   int32_t x,
                                   int32_t y,
                                   int32_t desiredBuilders,
                                   const std::string& requiresProjectId,
                                   std::string* outProjectId = nullptr);

    static ErrorCode placeWallLine(GameState& state,
                                   const GameConfig& config,
                                   const std::vector<std::pair<int32_t, int32_t>>& tiles,
                                   int32_t desiredBuilders,
                                   const std::string& requiresProjectId,
                                   std::string* outProjectId = nullptr);

    static ErrorCode moveBuilding(GameState& state,
                                  const GameConfig& config,
                                  const std::string& buildingId,
                                  int32_t x,
                                  int32_t y);

    static ErrorCode upgradeBuilding(GameState& state,
                                     const GameConfig& config,
                                     const std::string& buildingId,
                                     int32_t desiredBuilders,
                                     const std::string& requiresProjectId,
                                     std::string* outProjectId = nullptr);

    static ErrorCode upgradeWallBatch(GameState& state,
                                      const GameConfig& config,
                                      const std::vector<std::string>& ids,
                                      int32_t desiredBuilders,
                                      const std::string& requiresProjectId,
                                      std::string* outProjectId = nullptr);

    static ErrorCode rebuildGoldMine(GameState& state,
                                     const GameConfig& config,
                                     int32_t desiredBuilders,
                                     const std::string& requiresProjectId,
                                     std::string* outProjectId = nullptr);

    static ErrorCode cancel(GameState& state, const GameConfig& config, const std::string& projectId);

    static ErrorCode setDesiredBuilders(GameState& state,
                                        const GameConfig& config,
                                        const std::string& projectId,
                                        int32_t n);

    static ErrorCode addBuilder(GameState& state,
                                const GameConfig& config,
                                const std::string& projectId,
                                const std::string& builderId);

    static ErrorCode removeBuilder(GameState& state,
                                   const std::string& projectId,
                                   const std::string& builderId);

    static ErrorCode reorderQueue(GameState& state,
                                  const std::string& queueId,
                                  int32_t newIndex);

    static ErrorCode finishNow(GameState& state,
                               const GameConfig& config,
                               const std::string& projectId);

    static void dispatch(GameState& state, const GameConfig& config);

    static std::vector<BuilderEvent> tick(GameState& state, const GameConfig& config, int64_t dtMs);

    static int32_t displayRemainingSec(const ActiveProject& proj, const GameState& state, const GameConfig& config);
    static int64_t nextCompletionSec(const ActiveProject& proj, const GameState& state, const GameConfig& config);
    static int64_t nextDispatchSec(const ActiveProject& proj, const GameState& state);

    static void recomputeOverCap(GameState& state, const GameConfig& config);
};

}  // namespace clashdev
