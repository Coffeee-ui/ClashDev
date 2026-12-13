#include <clashdev/offline.h>
#include <clashdev/army.h>
#include <clashdev/builder_queue.h>
#include <clashdev/economy.h>
#include <clashdev/math.h>

#include <algorithm>
#include <vector>

namespace clashdev {

OfflineSummary OfflineResolver::resolve(GameState& state, const GameConfig& config, int64_t dtRawSec) {
    OfflineSummary summary;
    const int64_t maxSec = config.constants().offline_max_process_sec;
    const int64_t dtRaw = std::max<int64_t>(0, std::min<int64_t>(dtRawSec, maxSec));
    summary.dt_raw_sec = dtRaw;

    const int64_t startWood = state.resources.wood_milli;
    const int64_t startStone = state.resources.stone_milli;
    const int64_t startFood = state.resources.food_milli;
    const int64_t startGold = state.resources.gold_milli;

    const int64_t fullCap = config.economy().offline_full_cap_sec;
    const int64_t totalCap = fullCap + config.economy().offline_overflow_cap_sec;
    const int32_t overPct = config.economy().offline_overflow_pct;
    const int32_t maxWorkerUpgrades = config.constants().worker_max_concurrent_upgrades;

    int64_t t = 0;
    while (t < dtRaw) {
        // Re-check any heal_blocked troops before picking next event timestamp (SPEC §20.6)
        Army::tickHealing(state, config, 0, true);

        int64_t next = dtRaw;

        for (const auto& proj : state.active_projects) {
            const int64_t dispSec = BuilderQueue::nextDispatchSec(proj, state);
            if (dispSec > 0) {
                next = std::min<int64_t>(next, t + dispSec);
            }
            const int64_t compSec = BuilderQueue::nextCompletionSec(proj, state, config);
            if (compSec > 0) {
                next = std::min<int64_t>(next, t + compSec);
            }
        }

        const int64_t armyNext = Army::nextEventSec(state);
        if (armyNext > 0) {
            next = std::min<int64_t>(next, t + armyNext);
        }

        // Running worker upgrades (max concurrent in ascending worker id order)
        std::vector<size_t> upgradingWorkers;
        for (size_t i = 0; i < state.workers.size(); ++i) {
            if (state.workers[i].upgrade_remaining_ms > 0) {
                upgradingWorkers.push_back(i);
            }
        }
        std::sort(upgradingWorkers.begin(), upgradingWorkers.end(), [&](size_t a, size_t b) {
            return entityOrderKey(state.workers[a].id) < entityOrderKey(state.workers[b].id);
        });
        const size_t activeWorkerCount = std::min<size_t>(
            upgradingWorkers.size(),
            static_cast<size_t>(std::max<int32_t>(0, maxWorkerUpgrades)));
        for (size_t i = 0; i < activeWorkerCount; ++i) {
            const int64_t remSec = ceil_div(state.workers[upgradingWorkers[i]].upgrade_remaining_ms, 1000);
            if (remSec > 0) {
                next = std::min<int64_t>(next, t + remSec);
            }
        }

        if (next <= t) {
            next = dtRaw;
        }

        // 1) Piecewise production for [t, next] split at fullCap (12h) and totalCap (24h)
        std::vector<int64_t> bounds{t, next};
        if (t < fullCap && fullCap < next) {
            bounds.push_back(fullCap);
        }
        if (t < totalCap && totalCap < next) {
            bounds.push_back(totalCap);
        }
        std::sort(bounds.begin(), bounds.end());
        for (size_t i = 0; i + 1 < bounds.size(); ++i) {
            const int64_t a = bounds[i];
            const int64_t b = bounds[i + 1];
            if (b <= a) continue;
            if (b <= fullCap) {
                accumulate(state, config, b - a, 100);
            } else if (a >= fullCap && b <= totalCap) {
                accumulate(state, config, b - a, overPct);
            }
        }

        // 2) Advance projects, training, healing, hero recovery, and worker upgrades by (next - t) seconds
        const int64_t segMs = (next - t) * 1000;
        const std::vector<BuilderEvent> events = BuilderQueue::tick(state, config, segMs);
        for (const auto& ev : events) {
            if (ev.type == "PROJECT_DONE") {
                summary.finished_buildings.push_back(ev.id);
            }
        }

        const std::vector<ArmyEvent> trainEvents = Army::tickTraining(state, config, segMs);
        for (const auto& ev : trainEvents) {
            if (ev.type == "TRAIN_DONE") {
                summary.troops_trained += 1;
            }
        }

        const std::vector<ArmyEvent> healEvents = Army::tickHealing(state, config, segMs, true);
        for (const auto& ev : healEvents) {
            if (ev.type == "HEAL_DONE") {
                summary.troops_healed += 1;
            }
        }

        for (size_t i = 0; i < activeWorkerCount; ++i) {
            Worker& w = state.workers[upgradingWorkers[i]];
            w.upgrade_remaining_ms = std::max<int64_t>(0, w.upgrade_remaining_ms - segMs);
            if (w.upgrade_remaining_ms == 0) {
                w.level += 1;
                summary.workers_upgraded += 1;
            }
        }

        t = next;
    }

    // 3) Raid timer countdown (never auto-starts offline)
    if (state.raid_state.state == "countdown") {
        const int64_t rem = std::max<int64_t>(
            0, static_cast<int64_t>(state.raid_state.seconds_until_next_raid) - dtRaw);
        state.raid_state.seconds_until_next_raid = static_cast<int32_t>(rem);
        if (state.raid_state.seconds_until_next_raid == 0) {
            state.raid_state.state = "ready";
        }
    }

    summary.gained.wood_milli = state.resources.wood_milli - startWood;
    summary.gained.stone_milli = state.resources.stone_milli - startStone;
    summary.gained.food_milli = state.resources.food_milli - startFood;
    summary.gained.gold_milli = state.resources.gold_milli - startGold;
    summary.raid_ready = (state.raid_state.state == "ready");
    summary.show_modal = (dtRaw >= config.constants().welcome_back_min_sec);

    if (summary.show_modal) {
        state.has_pending_offline_summary = true;
        state.pending_offline_summary = summary;
    }

    return summary;
}

}  // namespace clashdev
