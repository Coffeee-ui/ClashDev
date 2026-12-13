#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <cstdint>
#include <string>

namespace clashdev {

class Engine {
public:
    struct Result {
        bool ok = false;
        std::string code;
        std::string dataJson = "{}";
    };

    explicit Engine(GameConfig config);

    Result execute(const std::string& cmdJson);
    std::string advance(int64_t dtMs);
    std::string resolveOffline(int64_t sec);
    std::string query(const std::string& name, const std::string& argsJson);
    std::string serializeSave();
    int32_t loadSave(const std::string& saveJson);

    const GameState& state() const { return state_; }
    const GameConfig& config() const { return config_; }

private:
    Result makeResult(ErrorCode code, const std::string& dataJson = "{}") const;
    Result cmdNewGame(const std::string& cmdJson);
    Result cmdHireWorker(const std::string& kind, const std::string& buildingId);
    Result cmdAssignWorker(const std::string& workerId, const std::string& buildingId);
    Result cmdUpgradeWorker(const std::string& workerId);
    Result cmdSetSetting(const std::string& key, const std::string& valueJson);

    void advanceWorkerUpgrades(int64_t dtMs, std::vector<std::string>& outCompletedWorkers);

    GameConfig config_;
    GameState state_;
    bool has_state_ = false;
    int64_t tick_accum_ms_ = 0;
    int64_t second_accum_ms_ = 0;
};

}  // namespace clashdev
