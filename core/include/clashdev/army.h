#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <cstdint>
#include <string>
#include <vector>

namespace clashdev {

struct ArmyEvent {
    std::string type;
    std::string id;
    int32_t level = 0;
};

class Army {
public:
    static int32_t housingMax(const GameState& state, const GameConfig& config);
    static int32_t housingUsed(const GameState& state, const GameConfig& config);
    static int32_t maxBarracksLevel(const GameState& state);

    static int32_t trainGoldCost(int64_t remainingMs, const GameConfig& config);
    static int32_t heroRecoveryGoldCost(int64_t remainingMs, const GameConfig& config);
    static int64_t healCostFood(const UnitDef& def, int32_t missingHp, int32_t maxHp, const GameConfig& config);
    static int64_t healDurationMs(int32_t missingHp, int32_t maxHp, const GameConfig& config);

    static ErrorCode train(GameState& state,
                           const GameConfig& config,
                           const std::string& unitType,
                           int32_t count,
                           std::vector<std::string>* outQueueIds = nullptr);

    static ErrorCode cancelTrain(GameState& state,
                                 const GameConfig& config,
                                 const std::string& queueId,
                                 ResourceBundle* outRefund = nullptr);

    static ErrorCode finishTrainNow(GameState& state,
                                    const GameConfig& config,
                                    const std::string& queueId,
                                    int32_t* outGoldSpent = nullptr);

    static ErrorCode finishHeroRecoveryNow(GameState& state,
                                           const GameConfig& config,
                                           int32_t* outGoldSpent = nullptr);

    static ErrorCode trainHeroGold(GameState& state,
                                   const GameConfig& config,
                                   int64_t goldAmount,
                                   int32_t* outLevelUps = nullptr);

    static std::vector<ArmyEvent> tickTraining(GameState& state,
                                               const GameConfig& config,
                                               int64_t dtMs);

    static ErrorCode startHealing(GameState& state,
                                  const GameConfig& config,
                                  const std::string& unitId);

    static std::vector<ArmyEvent> tickHealing(GameState& state,
                                              const GameConfig& config,
                                              int64_t dtMs,
                                              bool allowHeroRecovery = true);

    static int64_t nextEventSec(const GameState& state);
};

}  // namespace clashdev
