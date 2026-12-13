#include <clashdev/economy.h>
#include <clashdev/math.h>

namespace clashdev {

int64_t buildingRatePerHourMilli(const GameState& state, const GameConfig& config, const Building& building) {
    if (building.state != "active" || building.level <= 0) {
        return 0;
    }
    const EconomyConfig& eco = config.economy();

    if (building.type == "ancient_gold_mine") {
        if (building.assigned_worker_ids.empty()) {
            return 0;
        }
        int64_t sum = 0;
        const int64_t baseMinerMilli = eco.base_gold_mine_per_miner_per_hr * 1000;
        for (const auto& wid : building.assigned_worker_ids) {
            const Worker* w = state.findWorker(wid);
            if (!w || w->type != "gold_miner") {
                continue;
            }
            const int64_t minerMultBp = 10000 + static_cast<int64_t>(eco.gold_miner_level_bonus_bp) * (w->level - 1);
            sum += mul_bp(baseMinerMilli, minerMultBp);
        }
        const int64_t mineMultBp = 10000 + static_cast<int64_t>(eco.gold_mine_level_bonus_bp) * (building.level - 1);
        return mul_bp(sum, mineMultBp);
    }

    int64_t baseHr = 0;
    int64_t workerMultBp = 10000;
    int64_t terrainBp = 10000;

    if (building.type == "woodcutter") {
        baseHr = eco.base_woodcutter_per_hr;
        const BuildingDef* def = config.findBuilding("woodcutter");
        const int32_t w = def ? def->width : 2;
        const int32_t h = def ? def->height : 2;
        if (config.isAdjacentToTerrain(building.grid_x, building.grid_y, w, h, TerrainType::Forest)) {
            terrainBp = eco.forest_edge_bonus_bp;
        }
    } else if (building.type == "miner") {
        baseHr = eco.base_miner_per_hr;
    } else if (building.type == "farm") {
        baseHr = eco.base_farm_per_hr;
        if (building.assigned_worker_ids.empty()) {
            workerMultBp = 0;
        } else {
            const Worker* w = state.findWorker(building.assigned_worker_ids[0]);
            workerMultBp = w ? (10000 + static_cast<int64_t>(eco.worker_level_bonus_bp) * (w->level - 1)) : 0;
        }
    } else if (building.type == "fishing_port") {
        baseHr = eco.base_fishing_port_per_hr;
        if (building.assigned_worker_ids.empty()) {
            workerMultBp = 0;
        } else {
            const Worker* w = state.findWorker(building.assigned_worker_ids[0]);
            workerMultBp = w ? (10000 + static_cast<int64_t>(eco.worker_level_bonus_bp) * (w->level - 1)) : 0;
        }
    } else {
        return 0;
    }

    if (workerMultBp == 0) {
        return 0;
    }

    // SPEC §17.4: evaluate in strict order with mul_bp after each multiplication
    int64_t r = baseHr * 1000;
    const int64_t bldgBp = 10000 + static_cast<int64_t>(eco.building_level_bonus_bp) * (building.level - 1);
    r = mul_bp(r, bldgBp);
    r = mul_bp(r, workerMultBp);
    r = mul_bp(r, terrainBp);
    return r;
}

int64_t ratePerHourMilli(const GameState& state, const GameConfig& config, Resource resource) {
    int64_t total = 0;
    for (const auto& b : state.buildings) {
        if (resource == Resource::Wood && b.type == "woodcutter") {
            total += buildingRatePerHourMilli(state, config, b);
        } else if (resource == Resource::Stone && b.type == "miner") {
            total += buildingRatePerHourMilli(state, config, b);
        } else if (resource == Resource::Food && (b.type == "farm" || b.type == "fishing_port")) {
            total += buildingRatePerHourMilli(state, config, b);
        } else if (resource == Resource::Gold && b.type == "ancient_gold_mine") {
            total += buildingRatePerHourMilli(state, config, b);
        }
    }
    return total;
}

void accumulate(GameState& state, const GameConfig& config, int64_t seconds, int32_t pct) {
    if (seconds <= 0 || pct <= 0) {
        return;
    }
    const int64_t woodRate = ratePerHourMilli(state, config, Resource::Wood);
    const int64_t stoneRate = ratePerHourMilli(state, config, Resource::Stone);
    const int64_t foodRate = ratePerHourMilli(state, config, Resource::Food);
    const int64_t goldRate = ratePerHourMilli(state, config, Resource::Gold);

    auto apply = [&](int64_t rate, int64_t& milli, int64_t& rem) {
        if (rate <= 0) {
            return;
        }
        const int64_t n = rate * seconds * static_cast<int64_t>(pct) + rem;
        milli += n / 360000;
        rem = n % 360000;
    };

    apply(woodRate, state.resources.wood_milli, state.resources.wood_rem);
    apply(stoneRate, state.resources.stone_milli, state.resources.stone_rem);
    apply(foodRate, state.resources.food_milli, state.resources.food_rem);
    apply(goldRate, state.resources.gold_milli, state.resources.gold_rem);
}

bool canAfford(const ResourcesState& res, const ResourceBundle& cost) {
    return res.wood_milli >= cost.wood * 1000 &&
           res.stone_milli >= cost.stone * 1000 &&
           res.food_milli >= cost.food * 1000 &&
           res.gold_milli >= cost.gold * 1000;
}

void deductCost(ResourcesState& res, const ResourceBundle& cost) {
    res.wood_milli -= cost.wood * 1000;
    res.stone_milli -= cost.stone * 1000;
    res.food_milli -= cost.food * 1000;
    res.gold_milli -= cost.gold * 1000;
}

void refundCost(ResourcesState& res, const ResourceBundle& cost, int32_t pct) {
    // SPEC §19.8-7: queued 100%, active floor(75%) of each resource (whole units -> * 1000 milli)
    const int64_t w = (cost.wood * static_cast<int64_t>(pct)) / 100;
    const int64_t s = (cost.stone * static_cast<int64_t>(pct)) / 100;
    const int64_t f = (cost.food * static_cast<int64_t>(pct)) / 100;
    const int64_t g = (cost.gold * static_cast<int64_t>(pct)) / 100;
    res.wood_milli += w * 1000;
    res.stone_milli += s * 1000;
    res.food_milli += f * 1000;
    res.gold_milli += g * 1000;
}

}  // namespace clashdev
