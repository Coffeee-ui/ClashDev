#include <clashdev/army.h>
#include <clashdev/math.h>

#include <algorithm>

namespace clashdev {
namespace {

bool hasResources(const GameState& state, const ResourceCost& cost, int32_t mult = 1) {
    return (state.resources.wood_milli / 1000) >= cost.wood * mult &&
           (state.resources.stone_milli / 1000) >= cost.stone * mult &&
           (state.resources.food_milli / 1000) >= cost.food * mult &&
           (state.resources.gold_milli / 1000) >= cost.gold * mult;
}

void deductResources(GameState& state, const ResourceCost& cost, int32_t mult = 1) {
    state.resources.wood_milli -= cost.wood * mult * 1000;
    state.resources.stone_milli -= cost.stone * mult * 1000;
    state.resources.food_milli -= cost.food * mult * 1000;
    state.resources.gold_milli -= cost.gold * mult * 1000;
}

int32_t trainDurationMs(const UnitDef& def, int32_t barracksLv, const GameConfig& config) {
    const int64_t speedup =
        static_cast<int64_t>(config.constants().barracks_train_speedup_bp_per_level) *
        std::max<int32_t>(0, barracksLv - 1);
    const int64_t bp = std::max<int64_t>(1000, 10000 - speedup);
    const int64_t sec = div_rnd(static_cast<int64_t>(def.train_time_sec) * bp, 10000);
    return static_cast<int32_t>(std::max<int64_t>(1, sec) * 1000);
}

std::vector<const Building*> sortedCompletedBarracks(const GameState& state) {
    std::vector<const Building*> out;
    for (const auto& b : state.buildings) {
        if (b.type == "barracks" && b.state != "constructing") {
            out.push_back(&b);
        }
    }
    std::sort(out.begin(), out.end(), [](const Building* a, const Building* b) {
        return entityOrderKey(a->id) < entityOrderKey(b->id);
    });
    return out;
}

}  // namespace

int32_t Army::housingMax(const GameState& state, const GameConfig& config) {
    const int32_t base = config.constants().barracks_housing_base;
    const int32_t perLv = config.constants().barracks_housing_per_level;
    int32_t total = 0;
    for (const auto& b : state.buildings) {
        if (b.type == "barracks" && b.state != "constructing") {
            total += base + perLv * std::max<int32_t>(0, b.level - 1);
        }
    }
    return total;
}

int32_t Army::housingUsed(const GameState& state, const GameConfig& config) {
    int32_t used = 0;
    for (const auto& t : state.army.troops) {
        if (const UnitDef* def = config.findUnit(t.type)) {
            used += def->housing;
        }
    }
    for (const auto& kv : state.barracks_queues) {
        for (const auto& item : kv.second) {
            if (const UnitDef* def = config.findUnit(item.unit_type)) {
                used += def->housing;
            }
        }
    }
    return used;
}

int32_t Army::maxBarracksLevel(const GameState& state) {
    int32_t maxLv = 0;
    for (const auto& b : state.buildings) {
        if (b.type == "barracks" && b.state != "constructing") {
            maxLv = std::max(maxLv, b.level);
        }
    }
    return maxLv;
}

int32_t Army::trainGoldCost(int64_t remainingMs, const GameConfig& config) {
    const int64_t remSec = ceil_div(remainingMs, 1000);
    const int64_t secPerGold = std::max<int32_t>(1, config.constants().instant_finish_train_sec_per_gold);
    const int64_t g = ceil_div(remSec, secPerGold);
    return static_cast<int32_t>(std::max<int64_t>(config.constants().instant_finish_min_gold, g));
}

int32_t Army::heroRecoveryGoldCost(int64_t remainingMs, const GameConfig& config) {
    const int64_t remSec = ceil_div(remainingMs, 1000);
    const int64_t secPerGold = std::max<int32_t>(1, config.constants().instant_finish_hero_sec_per_gold);
    const int64_t g = ceil_div(remSec, secPerGold);
    return static_cast<int32_t>(std::max<int64_t>(config.constants().instant_finish_min_gold, g));
}

int64_t Army::healCostFood(const UnitDef& def, int32_t missingHp, int32_t maxHp, const GameConfig& config) {
    if (missingHp <= 0 || maxHp <= 0 || def.train_cost.food <= 0) {
        return 0;
    }
    const int64_t pct = config.constants().heal_food_pct_of_train_food;
    return ceil_div(def.train_cost.food * pct * static_cast<int64_t>(missingHp),
                    100LL * static_cast<int64_t>(maxHp));
}

int64_t Army::healDurationMs(int32_t missingHp, int32_t maxHp, const GameConfig& config) {
    if (missingHp <= 0 || maxHp <= 0) {
        return 0;
    }
    const int64_t sec = ceil_div(static_cast<int64_t>(config.constants().heal_full_sec) * missingHp, maxHp);
    return std::max<int64_t>(1, sec) * 1000LL;
}

ErrorCode Army::train(GameState& state,
                      const GameConfig& config,
                      const std::string& unitType,
                      int32_t count,
                      std::vector<std::string>* outQueueIds) {
    const UnitDef* def = config.findUnit(unitType);
    if (!def || count < 1 || count > config.constants().train_batch_max) {
        return ErrorCode::ERR_BAD_PARAMS;
    }

    const std::vector<const Building*> allBarracks = sortedCompletedBarracks(state);
    if (allBarracks.empty()) {
        return ErrorCode::ERR_LOCKED;
    }

    std::vector<const Building*> eligible;
    for (const Building* b : allBarracks) {
        if (b->level >= def->unlock_barracks_lv) {
            eligible.push_back(b);
        }
    }
    if (eligible.empty()) {
        return ErrorCode::ERR_LOCKED;
    }

    const int32_t used = housingUsed(state, config);
    const int32_t capHousing = housingMax(state, config);
    if (used + count * def->housing > capHousing) {
        return ErrorCode::ERR_HOUSING_FULL;
    }

    // Check total free queue slots across eligible Barracks (SPEC §20.1)
    int32_t freeSlots = 0;
    const int32_t qBase = config.constants().barracks_queue_base;
    for (const Building* b : eligible) {
        const auto it = state.barracks_queues.find(b->id);
        const int32_t cur = (it != state.barracks_queues.end()) ? static_cast<int32_t>(it->second.size()) : 0;
        freeSlots += std::max<int32_t>(0, (qBase + b->level) - cur);
    }
    if (freeSlots < count) {
        return ErrorCode::ERR_QUEUE_FULL;
    }

    if (!hasResources(state, def->train_cost, count)) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }

    deductResources(state, def->train_cost, count);

    for (int32_t n = 0; n < count; ++n) {
        const Building* best = nullptr;
        size_t bestLen = SIZE_MAX;
        for (const Building* b : eligible) {
            const size_t cap = static_cast<size_t>(qBase + b->level);
            const size_t len = state.barracks_queues[b->id].size();
            if (len < cap && len < bestLen) {
                bestLen = len;
                best = b;
            }
        }
        if (!best) {
            return ErrorCode::ERR_QUEUE_FULL;
        }
        BarracksQueueItem item;
        item.queue_id = state.allocateId("q_");
        item.unit_type = def->id;
        item.remaining_ms = trainDurationMs(*def, best->level, config);
        item.paid_cost.wood = def->train_cost.wood;
        item.paid_cost.stone = def->train_cost.stone;
        item.paid_cost.food = def->train_cost.food;
        item.paid_cost.gold = def->train_cost.gold;
        state.barracks_queues[best->id].push_back(item);
        if (outQueueIds) {
            outQueueIds->push_back(item.queue_id);
        }
    }

    return ErrorCode::OK;
}

ErrorCode Army::cancelTrain(GameState& state,
                            const GameConfig& /*config*/,
                            const std::string& queueId,
                            ResourceBundle* outRefund) {
    if (queueId.empty()) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    for (auto& kv : state.barracks_queues) {
        auto& q = kv.second;
        for (size_t i = 0; i < q.size(); ++i) {
            if (q[i].queue_id == queueId) {
                const bool started = (i == 0);
                ResourceBundle refund;
                if (started) {
                    // 50% floor refund for started unit (SPEC §20.1)
                    refund.wood = q[i].paid_cost.wood / 2;
                    refund.stone = q[i].paid_cost.stone / 2;
                    refund.food = q[i].paid_cost.food / 2;
                    refund.gold = q[i].paid_cost.gold / 2;
                } else {
                    refund = q[i].paid_cost;
                }
                state.resources.wood_milli += refund.wood * 1000;
                state.resources.stone_milli += refund.stone * 1000;
                state.resources.food_milli += refund.food * 1000;
                state.resources.gold_milli += refund.gold * 1000;
                if (outRefund) {
                    *outRefund = refund;
                }
                q.erase(q.begin() + static_cast<std::ptrdiff_t>(i));
                return ErrorCode::OK;
            }
        }
    }
    return ErrorCode::ERR_NOT_FOUND;
}

ErrorCode Army::finishTrainNow(GameState& state,
                               const GameConfig& config,
                               const std::string& queueId,
                               int32_t* outGoldSpent) {
    if (queueId.empty()) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    for (auto& kv : state.barracks_queues) {
        auto& q = kv.second;
        for (size_t i = 0; i < q.size(); ++i) {
            if (q[i].queue_id == queueId) {
                const int32_t goldCost = trainGoldCost(q[i].remaining_ms, config);
                if (state.resources.gold_milli / 1000 < goldCost) {
                    return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
                }
                state.resources.gold_milli -= static_cast<int64_t>(goldCost) * 1000;

                TroopState unit;
                unit.id = state.allocateId("u_");
                unit.type = q[i].unit_type;
                unit.level = 1;
                unit.xp = 0;
                unit.current_hp = config.scaledUnitHp(unit.type, 1);
                unit.state = "stationed";
                state.army.troops.push_back(unit);

                q.erase(q.begin() + static_cast<std::ptrdiff_t>(i));
                if (outGoldSpent) {
                    *outGoldSpent = goldCost;
                }
                return ErrorCode::OK;
            }
        }
    }
    return ErrorCode::ERR_NOT_FOUND;
}

ErrorCode Army::finishHeroRecoveryNow(GameState& state,
                                      const GameConfig& config,
                                      int32_t* outGoldSpent) {
    if (state.army.hero.state != "recovering" || state.army.hero.recovery_remaining_ms <= 0) {
        return ErrorCode::ERR_WRONG_STATE;
    }
    const int32_t goldCost = heroRecoveryGoldCost(state.army.hero.recovery_remaining_ms, config);
    if (state.resources.gold_milli / 1000 < goldCost) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }
    state.resources.gold_milli -= static_cast<int64_t>(goldCost) * 1000;
    state.army.hero.state = "stationed";
    state.army.hero.recovery_remaining_ms = 0;
    state.army.hero.current_hp = config.scaledHeroHp(state.army.hero.level);
    if (outGoldSpent) {
        *outGoldSpent = goldCost;
    }
    return ErrorCode::OK;
}

ErrorCode Army::trainHeroGold(GameState& state,
                              const GameConfig& config,
                              int64_t goldAmount,
                              int32_t* outLevelUps) {
    if (goldAmount <= 0) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    const int32_t maxLv = config.thLimit(state.town_hall_level).max_unit_lv;
    const int64_t maxXp = config.cumulativeXpForLevel(maxLv);
    if (state.army.hero.level >= maxLv && state.army.hero.xp >= maxXp) {
        return ErrorCode::ERR_MAX_LEVEL;
    }
    if (state.resources.gold_milli / 1000 < goldAmount) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }

    state.resources.gold_milli -= goldAmount * 1000;
    const int64_t gainXp = goldAmount * static_cast<int64_t>(config.hero().gold_to_xp);
    state.army.hero.xp = std::min<int64_t>(maxXp, state.army.hero.xp + gainXp);

    int32_t levelUps = 0;
    while (state.army.hero.level < maxLv &&
           state.army.hero.xp >= config.cumulativeXpForLevel(state.army.hero.level + 1)) {
        state.army.hero.level += 1;
        levelUps += 1;
    }
    if (levelUps > 0 && state.army.hero.state == "stationed") {
        state.army.hero.current_hp = config.scaledHeroHp(state.army.hero.level);
    }
    if (outLevelUps) {
        *outLevelUps = levelUps;
    }
    return ErrorCode::OK;
}

std::vector<ArmyEvent> Army::tickTraining(GameState& state, const GameConfig& config, int64_t dtMs) {
    std::vector<ArmyEvent> events;
    if (dtMs <= 0) {
        return events;
    }

    std::vector<std::string> bIds;
    for (const auto& kv : state.barracks_queues) {
        if (!kv.second.empty()) {
            bIds.push_back(kv.first);
        }
    }
    std::sort(bIds.begin(), bIds.end(), [](const std::string& a, const std::string& b) {
        return entityOrderKey(a) < entityOrderKey(b);
    });

    for (const std::string& bId : bIds) {
        auto& q = state.barracks_queues[bId];
        int64_t remDt = dtMs;
        while (!q.empty() && remDt > 0) {
            BarracksQueueItem& head = q.front();
            if (remDt >= head.remaining_ms) {
                remDt -= head.remaining_ms;
                TroopState unit;
                unit.id = state.allocateId("u_");
                unit.type = head.unit_type;
                unit.level = 1;
                unit.xp = 0;
                unit.current_hp = config.scaledUnitHp(unit.type, 1);
                unit.state = "stationed";
                state.army.troops.push_back(unit);
                events.push_back(ArmyEvent{"TRAIN_DONE", unit.id, 1});
                q.erase(q.begin());
            } else {
                head.remaining_ms -= remDt;
                remDt = 0;
            }
        }
    }
    return events;
}

ErrorCode Army::startHealing(GameState& state, const GameConfig& config, const std::string& unitId) {
    for (auto& t : state.army.troops) {
        if (t.id == unitId) {
            const UnitDef* def = config.findUnit(t.type);
            if (!def) {
                return ErrorCode::ERR_INTERNAL;
            }
            const int32_t maxHp = config.scaledUnitHp(t.type, t.level);
            if (t.current_hp >= maxHp) {
                t.current_hp = maxHp;
                t.state = "stationed";
                t.heal_remaining_ms = 0;
                t.heal_blocked = false;
                return ErrorCode::OK;
            }
            const int32_t missing = maxHp - std::max<int32_t>(0, t.current_hp);
            t.state = "healing";
            t.heal_remaining_ms = healDurationMs(missing, maxHp, config);
            const int64_t foodCost = healCostFood(*def, missing, maxHp, config);
            if (state.resources.food_milli / 1000 >= foodCost) {
                state.resources.food_milli -= foodCost * 1000;
                t.heal_blocked = false;
            } else {
                t.heal_blocked = true;
            }
            return ErrorCode::OK;
        }
    }
    return ErrorCode::ERR_NOT_FOUND;
}

std::vector<ArmyEvent> Army::tickHealing(GameState& state,
                                         const GameConfig& config,
                                         int64_t dtMs,
                                         bool allowHeroRecovery) {
    std::vector<ArmyEvent> events;
    if (dtMs < 0) {
        return events;
    }

    std::vector<size_t> indices(state.army.troops.size());
    for (size_t i = 0; i < state.army.troops.size(); ++i) {
        indices[i] = i;
    }
    std::sort(indices.begin(), indices.end(), [&](size_t a, size_t b) {
        return entityOrderKey(state.army.troops[a].id) < entityOrderKey(state.army.troops[b].id);
    });

    if (dtMs > 0) {
        // Advance returning survivors (30s march_back_sec) into healing/stationed in ascending unit id order (SPEC §20.5)
        for (size_t idx : indices) {
            TroopState& t = state.army.troops[idx];
            if (t.state == "returning") {
                const int64_t prevRem = t.heal_remaining_ms;
                if (dtMs >= prevRem) {
                    const int64_t leftover = dtMs - prevRem;
                    const int32_t maxHp = config.scaledUnitHp(t.type, t.level);
                    if (t.current_hp >= maxHp) {
                        t.current_hp = maxHp;
                        t.state = "stationed";
                        t.heal_remaining_ms = 0;
                        t.heal_blocked = false;
                        events.push_back(ArmyEvent{"HEAL_DONE", t.id, t.level});
                    } else {
                        Army::startHealing(state, config, t.id);
                        if (!t.heal_blocked && leftover > 0) {
                            t.heal_remaining_ms = std::max<int64_t>(0, t.heal_remaining_ms - leftover);
                            if (t.heal_remaining_ms == 0) {
                                t.state = "stationed";
                                t.current_hp = maxHp;
                                t.heal_blocked = false;
                                events.push_back(ArmyEvent{"HEAL_DONE", t.id, t.level});
                            }
                        }
                    }
                } else {
                    t.heal_remaining_ms -= dtMs;
                }
            }
        }
    }

    // Unblock heal_blocked units in ascending unit id order as soon as Food suffices (SPEC §20.6)
    for (size_t idx : indices) {
        TroopState& t = state.army.troops[idx];
        if (t.state == "healing" && t.heal_blocked) {
            const UnitDef* def = config.findUnit(t.type);
            if (!def) continue;
            const int32_t maxHp = config.scaledUnitHp(t.type, t.level);
            const int32_t missing = maxHp - std::max<int32_t>(0, t.current_hp);
            const int64_t foodCost = healCostFood(*def, missing, maxHp, config);
            if (state.resources.food_milli / 1000 >= foodCost) {
                state.resources.food_milli -= foodCost * 1000;
                t.heal_blocked = false;
            }
        }
    }

    if (dtMs == 0) {
        return events;
    }

    // Advance healing timers in parallel
    for (size_t idx : indices) {
        TroopState& t = state.army.troops[idx];
        if (t.state == "healing" && !t.heal_blocked) {
            t.heal_remaining_ms = std::max<int64_t>(0, t.heal_remaining_ms - dtMs);
            if (t.heal_remaining_ms == 0) {
                t.state = "stationed";
                t.current_hp = config.scaledUnitHp(t.type, t.level);
                t.heal_blocked = false;
                events.push_back(ArmyEvent{"HEAL_DONE", t.id, t.level});
            }
        }
    }

    if (allowHeroRecovery && state.army.hero.state == "recovering") {
        state.army.hero.recovery_remaining_ms =
            std::max<int64_t>(0, state.army.hero.recovery_remaining_ms - dtMs);
        if (state.army.hero.recovery_remaining_ms == 0) {
            state.army.hero.state = "stationed";
            state.army.hero.current_hp = config.scaledHeroHp(state.army.hero.level);
        }
    }

    return events;
}

int64_t Army::nextEventSec(const GameState& state) {
    int64_t best = 0;
    auto consider = [&](int64_t ms) {
        const int64_t sec = ceil_div(ms, 1000);
        if (sec > 0 && (best == 0 || sec < best)) {
            best = sec;
        }
    };

    for (const auto& kv : state.barracks_queues) {
        if (!kv.second.empty()) {
            consider(kv.second.front().remaining_ms);
        }
    }
    for (const auto& t : state.army.troops) {
        if ((t.state == "healing" && !t.heal_blocked) || t.state == "returning") {
            consider(t.heal_remaining_ms);
        }
    }
    if (state.army.hero.state == "recovering") {
        consider(state.army.hero.recovery_remaining_ms);
    }
    return best;
}

}  // namespace clashdev
