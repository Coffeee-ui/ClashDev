#pragma once

#include <clashdev/battle.h>
#include <clashdev/config.h>
#include <clashdev/snapshot.h>
#include <clashdev/state.h>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>

namespace clashdev {

struct RenderBuffer {
    uint8_t* data = nullptr;
    size_t capacity = 0;
    int32_t entity_count = 0;
};

class Engine {
public:
    struct Result {
        bool ok = false;
        std::string code;
        std::string dataJson = "{}";
    };

    explicit Engine(GameConfig config);
    ~Engine();
    Engine(Engine&&) noexcept;
    Engine& operator=(Engine&&) noexcept;

    Result execute(const std::string& cmdJson);
    std::string advance(int64_t dtMs);
    std::string resolveOffline(int64_t sec);
    std::string query(const std::string& name, const std::string& argsJson);
    std::string battleStep(int32_t ticks);
    std::string battleResult() const;
    std::vector<uint8_t> buildSnapshot() const;
    bool verifyLanResult(const std::string& snapshotJson, const std::string& resultJson) const;
    std::string serializeSave();
    int32_t loadSave(const std::string& saveJson);

    void fillRender(RenderBuffer& buf, const std::string& selectedBuildingId = "") const;
    std::string configHash() const { return config_.sha256Hex(); }
    uint64_t stateHash() const;
    static constexpr int32_t engineVersion() { return 1; }

    const GameState& state() const { return state_; }
    const GameConfig& config() const { return config_; }

private:
    struct PendingLanBattle {
        std::string battle_id;
        std::string defender_id;
        int32_t stars = 0;
        int64_t epoch_ms = 0;
    };

    Result makeResult(ErrorCode code, const std::string& dataJson = "{}") const;
    Result cmdNewGame(const std::string& cmdJson);
    Result cmdHireWorker(const std::string& kind, const std::string& buildingId);
    Result cmdAssignWorker(const std::string& workerId, const std::string& buildingId);
    Result cmdUpgradeWorker(const std::string& workerId);
    Result cmdSetSetting(const std::string& key, const std::string& valueJson);
    Result startRaid(bool callEarly);
    Result startCampaign(int32_t levelId, int64_t epochMs);
    Result startLanAttack(const std::string& snapshotJson,
                          uint64_t seed,
                          int64_t epochMs,
                          const std::string& explicitBattleId);
    Result cmdLanResultApplied(const std::string& cmdJson);

    void advanceWorkerUpgrades(int64_t dtMs, std::vector<std::string>& outCompletedWorkers);

    GameConfig config_;
    GameState state_;
    bool has_state_ = false;
    int64_t tick_accum_ms_ = 0;
    int64_t second_accum_ms_ = 0;
    uint32_t sim_tick_ = 0;
    std::unique_ptr<BattleSim> battle_;
    PendingLanBattle last_lan_battle_;
};

}  // namespace clashdev
