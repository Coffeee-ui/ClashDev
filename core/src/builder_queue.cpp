#include <clashdev/builder_queue.h>
#include <clashdev/economy.h>
#include <clashdev/math.h>

#include <algorithm>
#include <set>

namespace clashdev {
namespace {

int32_t countBuildingsOfType(const GameState& state, const std::string& type) {
    int32_t count = 0;
    for (const auto& b : state.buildings) {
        if (b.type == type) {
            ++count;
        }
    }
    return count;
}

bool footprintsOverlap(int32_t ax, int32_t ay, int32_t aw, int32_t ah,
                       int32_t bx, int32_t by, int32_t bw, int32_t bh) {
    return ax < (bx + bw) && (ax + aw) > bx &&
           ay < (by + bh) && (ay + ah) > by;
}

bool isBuildingTargetedInQueue(const GameState& state, const std::string& buildingId) {
    for (const auto& q : state.upgrade_queue) {
        if (q.building_id == buildingId) {
            return true;
        }
        if (std::find(q.building_ids.begin(), q.building_ids.end(), buildingId) != q.building_ids.end()) {
            return true;
        }
    }
    return false;
}

bool hasActiveOrQueuedThUpgrade(const GameState& state) {
    for (const auto& p : state.active_projects) {
        if (p.building_type == "town_hall") {
            return true;
        }
    }
    for (const auto& q : state.upgrade_queue) {
        if (q.building_type == "town_hall") {
            return true;
        }
    }
    return false;
}

int32_t resolveRequiredProjectThLevel(const GameState& state, const std::string& reqProjectId) {
    if (reqProjectId.empty()) {
        return 0;
    }
    for (const auto& p : state.active_projects) {
        if (p.project_id == reqProjectId && p.building_type == "town_hall") {
            return p.target_level;
        }
    }
    for (const auto& q : state.upgrade_queue) {
        if (q.queue_id == reqProjectId && q.building_type == "town_hall") {
            return q.target_level;
        }
    }
    return 0;
}

int32_t countIdleBuilders(const GameState& state) {
    int32_t idle = 0;
    for (const auto& b : state.builders) {
        if (b.assigned_project_id.empty()) {
            ++idle;
        }
    }
    return idle;
}

std::vector<std::string> sortedIdleBuilderIds(const GameState& state) {
    std::vector<std::string> ids;
    for (const auto& b : state.builders) {
        if (b.assigned_project_id.empty()) {
            ids.push_back(b.id);
        }
    }
    std::sort(ids.begin(), ids.end(), [](const std::string& a, const std::string& b) {
        return entityOrderKey(a) < entityOrderKey(b);
    });
    return ids;
}

void syncProjectDispatchWait(ActiveProject& proj, const GameState& state) {
    int32_t working = 0;
    int64_t minWait = INT64_MAX;
    for (const auto& bid : proj.assigned_builder_ids) {
        const Builder* b = state.findBuilder(bid);
        if (!b) continue;
        if (b->dispatch_wait_ms <= 0) {
            ++working;
        } else if (b->dispatch_wait_ms < minWait) {
            minWait = b->dispatch_wait_ms;
        }
    }
    if (working > 0 || proj.assigned_builder_ids.empty()) {
        proj.dispatch_wait_ms = 0;
    } else {
        proj.dispatch_wait_ms = (minWait == INT64_MAX) ? 0 : minWait;
    }
}

int32_t countWorkingBuilders(const ActiveProject& proj, const GameState& state) {
    int32_t k = 0;
    for (const auto& bid : proj.assigned_builder_ids) {
        const Builder* b = state.findBuilder(bid);
        if (b && b->dispatch_wait_ms <= 0) {
            ++k;
        }
    }
    return k;
}

void removeBuildingsByIds(GameState& state, const std::vector<std::string>& ids) {
    state.buildings.erase(
        std::remove_if(state.buildings.begin(), state.buildings.end(),
                       [&](const Building& b) {
                           return std::find(ids.begin(), ids.end(), b.id) != ids.end();
                       }),
        state.buildings.end());
}

void removeBuildingById(GameState& state, const std::string& id) {
    state.buildings.erase(
        std::remove_if(state.buildings.begin(), state.buildings.end(),
                       [&](const Building& b) { return b.id == id; }),
        state.buildings.end());
}

void cascadeCancelDependents(GameState& state, const GameConfig& config, const std::string& completedOrCancelledId) {
    std::vector<std::string> toCancel;
    for (const auto& q : state.upgrade_queue) {
        if (q.requires_project_id == completedOrCancelledId) {
            toCancel.push_back(q.queue_id);
        }
    }
    for (const auto& qid : toCancel) {
        BuilderQueue::cancel(state, config, qid);
    }
}

void completeProject(GameState& state, const GameConfig& config, const ActiveProject& proj,
                     std::vector<BuilderEvent>& events) {
    if (proj.action == "construct") {
        if (Building* b = state.findBuilding(proj.building_id)) {
            b->level = 1;
            b->state = "active";
        }
        if (proj.building_type == "builder_hut") {
            // Starter has chief + b_1 (size 2); hut #2 adds b_2, ..., hut #5 adds b_5.
            Builder nb;
            nb.id = "b_" + std::to_string(state.builders.size());
            nb.type = "builder";
            state.builders.push_back(nb);
        }
    } else if (proj.action == "construct_batch") {
        for (const auto& bid : proj.building_ids) {
            if (Building* b = state.findBuilding(bid)) {
                b->level = 1;
                b->state = "active";
            }
        }
    } else if (proj.action == "upgrade") {
        if (Building* b = state.findBuilding(proj.building_id)) {
            b->level = proj.target_level;
            b->state = "active";
        }
        if (proj.building_type == "town_hall") {
            state.town_hall_level = proj.target_level;
            BuilderQueue::recomputeOverCap(state, config);
        }
    } else if (proj.action == "upgrade_batch") {
        for (const auto& bid : proj.building_ids) {
            if (Building* b = state.findBuilding(bid)) {
                b->level = proj.target_level;
                b->state = "active";
            }
        }
    } else if (proj.action == "rebuild") {
        if (Building* b = state.findBuilding(proj.building_id)) {
            b->level = 1;
            b->state = "active";
        }
    }

    for (const auto& builderId : proj.assigned_builder_ids) {
        if (Builder* builder = state.findBuilder(builderId)) {
            builder->assigned_project_id.clear();
            builder->dispatch_wait_ms = 0;
        }
    }

    // Clear fulfilled dependencies in upgrade_queue
    for (auto& q : state.upgrade_queue) {
        if (q.requires_project_id == proj.project_id) {
            q.requires_project_id.clear();
        }
    }

    events.push_back(BuilderEvent{"PROJECT_DONE", proj.project_id});
}

bool isQueueEntryRunnable(const GameState& state, const QueueEntry& q) {
    if (!q.requires_project_id.empty()) {
        return false;
    }
    if (q.building_type == "town_hall") {
        for (const auto& p : state.active_projects) {
            if (p.building_type == "town_hall") {
                return false;
            }
        }
        return true;
    }
    if (q.action == "upgrade" || q.action == "upgrade_batch") {
        return q.target_level <= state.town_hall_level;
    }
    if (q.action == "rebuild") {
        return state.town_hall_level >= 2;
    }
    return true;
}

ErrorCode validateTerrainAndOverlap(const GameState& state,
                                    const GameConfig& config,
                                    const BuildingDef& def,
                                    int32_t x,
                                    int32_t y,
                                    const std::string& ignoreBuildingId) {
    if (def.id == "fishing_port") {
        if (x < 0 || y < 0 ||
            x + def.width > config.constants().map_w ||
            y + def.height > config.constants().map_h) {
            return ErrorCode::ERR_BAD_TERRAIN;
        }
        if (!config.isFootprintInTerrain(x, y, def.width, def.height, TerrainType::Shore) ||
            !config.isAdjacentToTerrain(x, y, def.width, def.height, TerrainType::Water)) {
            return ErrorCode::ERR_NEEDS_COAST;
        }
    } else {
        if (!config.isFootprintInTerrain(x, y, def.width, def.height, TerrainType::Grass)) {
            return ErrorCode::ERR_BAD_TERRAIN;
        }
        if (def.id == "miner" &&
            !config.isAdjacentToTerrain(x, y, def.width, def.height, TerrainType::Rock)) {
            return ErrorCode::ERR_NEEDS_QUARRY;
        }
    }

    for (const auto& existing : state.buildings) {
        if (!ignoreBuildingId.empty() && existing.id == ignoreBuildingId) {
            continue;
        }
        const BuildingDef* exDef = config.findBuilding(existing.type);
        const int32_t ew = exDef ? exDef->width : 1;
        const int32_t eh = exDef ? exDef->height : 1;
        if (footprintsOverlap(x, y, def.width, def.height, existing.grid_x, existing.grid_y, ew, eh)) {
            return ErrorCode::ERR_OVERLAP;
        }
    }

    return ErrorCode::OK;
}

int32_t clampDesiredBuilders(int32_t desired, const GameState& state) {
    const int32_t maxB = std::max<int32_t>(1, static_cast<int32_t>(state.builders.size()));
    return std::max<int32_t>(1, std::min<int32_t>(desired, maxB));
}

ErrorCode submitProject(GameState& state,
                        const GameConfig& config,
                        const std::string& buildingId,
                        const std::vector<std::string>& buildingIds,
                        const std::string& buildingType,
                        const std::string& action,
                        int32_t targetLevel,
                        int32_t gridX,
                        int32_t gridY,
                        int32_t desiredBuilders,
                        const std::string& requiresProjectId,
                        const ResourceBundle& cost,
                        int64_t workTotalMs,
                        std::string* outProjectId) {
    const int32_t idleCount = countIdleBuilders(state);
    const bool mustQueue = !requiresProjectId.empty() || idleCount == 0;
    const int32_t queueCap = config.thLimit(state.town_hall_level).queue_slots;

    if (mustQueue) {
        if (static_cast<int32_t>(state.upgrade_queue.size()) >= queueCap) {
            return ErrorCode::ERR_QUEUE_FULL;
        }
    }

    if (!canAfford(state.resources, cost)) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }

    deductCost(state.resources, cost);

    const int32_t clampedDesired = clampDesiredBuilders(desiredBuilders, state);
    if (!mustQueue) {
        ActiveProject proj;
        proj.project_id = state.allocateId("proj_");
        proj.building_id = buildingId;
        proj.building_ids = buildingIds;
        proj.building_type = buildingType;
        proj.action = action;
        proj.target_level = targetLevel;
        proj.work_remaining_ms = workTotalMs;
        proj.work_carry = 0;
        proj.desired_builders = clampedDesired;
        proj.paused = false;
        proj.paid_cost = cost;

        const std::vector<std::string> idleIds = sortedIdleBuilderIds(state);
        const int32_t take = std::min<int32_t>(clampedDesired, static_cast<int32_t>(idleIds.size()));
        const int64_t delayMs = static_cast<int64_t>(config.constants().builder_dispatch_delay_sec) * 1000;
        for (int32_t i = 0; i < take; ++i) {
            proj.assigned_builder_ids.push_back(idleIds[static_cast<size_t>(i)]);
            if (Builder* b = state.findBuilder(idleIds[static_cast<size_t>(i)])) {
                b->assigned_project_id = proj.project_id;
                b->dispatch_wait_ms = delayMs;
            }
        }
        proj.dispatch_wait_ms = (take > 0) ? delayMs : 0;
        if (outProjectId) *outProjectId = proj.project_id;
        state.active_projects.push_back(proj);
    } else {
        QueueEntry entry;
        entry.queue_id = state.allocateId("q_");
        entry.building_id = buildingId;
        entry.building_ids = buildingIds;
        entry.building_type = buildingType;
        entry.action = action;
        entry.target_level = targetLevel;
        entry.grid_x = gridX;
        entry.grid_y = gridY;
        entry.desired_builders = clampedDesired;
        entry.requires_project_id = requiresProjectId;
        entry.reserved_cost = cost;
        entry.work_total_ms = workTotalMs;
        if (outProjectId) *outProjectId = entry.queue_id;
        state.upgrade_queue.push_back(entry);
    }

    return ErrorCode::OK;
}

}  // namespace

ErrorCode BuilderQueue::validatePlacement(const GameState& state,
                                          const GameConfig& config,
                                          const std::string& type,
                                          int32_t x,
                                          int32_t y,
                                          const std::string& ignoreBuildingId) {
    const BuildingDef* def = config.findBuilding(type);
    if (!def) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    if (def->hasTag("enemy_only") || type == "town_hall" || type == "ancient_gold_mine") {
        return ErrorCode::ERR_NOT_PLACEABLE;
    }

    if (ignoreBuildingId.empty()) {
        const int32_t existing = countBuildingsOfType(state, type);
        const int32_t cap = config.thLimit(state.town_hall_level).capFor(type);
        if (existing >= cap) {
            return ErrorCode::ERR_LIMIT;
        }
    }

    return validateTerrainAndOverlap(state, config, *def, x, y, ignoreBuildingId);
}

ErrorCode BuilderQueue::placeBuilding(GameState& state,
                                      const GameConfig& config,
                                      const std::string& type,
                                      int32_t x,
                                      int32_t y,
                                      int32_t desiredBuilders,
                                      const std::string& requiresProjectId,
                                      std::string* outProjectId) {
    const BuildingDef* def = config.findBuilding(type);
    if (!def) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    if (def->hasTag("enemy_only") || type == "town_hall" || type == "ancient_gold_mine") {
        return ErrorCode::ERR_NOT_PLACEABLE;
    }

    int32_t effectiveTh = state.town_hall_level;
    if (!requiresProjectId.empty()) {
        const int32_t reqTh = resolveRequiredProjectThLevel(state, requiresProjectId);
        if (reqTh <= state.town_hall_level) {
            return ErrorCode::ERR_TH_REQUIRED;
        }
        effectiveTh = reqTh;
    }

    const int32_t existing = countBuildingsOfType(state, type);
    const int32_t cap = config.thLimit(effectiveTh).capFor(type);
    if (existing >= cap) {
        return ErrorCode::ERR_LIMIT;
    }

    const ErrorCode terrainErr = validateTerrainAndOverlap(state, config, *def, x, y, "");
    if (terrainErr != ErrorCode::OK) {
        return terrainErr;
    }

    ResourceCost rc;
    int32_t timeSec = 0;
    if (type == "builder_hut") {
        const int32_t hutNumber = existing + 1;
        rc = config.builderHutCost(hutNumber);
        timeSec = config.builderHutTimeSec(hutNumber);
    } else {
        rc = config.scaledCost(type, 1);
        timeSec = config.scaledBuildTimeSec(type, 1);
    }
    const ResourceBundle cost{rc.wood, rc.stone, rc.food, rc.gold};

    // Check queue / resource preconditions before allocating building ID
    const int32_t idleCount = countIdleBuilders(state);
    const bool mustQueue = !requiresProjectId.empty() || idleCount == 0;
    if (mustQueue && static_cast<int32_t>(state.upgrade_queue.size()) >= config.thLimit(state.town_hall_level).queue_slots) {
        return ErrorCode::ERR_QUEUE_FULL;
    }
    if (!canAfford(state.resources, cost)) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }

    Building b;
    b.id = state.allocateId("bld_");
    b.type = type;
    b.level = 0;
    b.grid_x = x;
    b.grid_y = y;
    b.state = "constructing";
    state.buildings.push_back(b);

    const ErrorCode subErr = submitProject(state, config, b.id, {}, type, "construct", 1,
                                           x, y, desiredBuilders, requiresProjectId,
                                           cost, static_cast<int64_t>(timeSec) * 1000, outProjectId);
    if (subErr != ErrorCode::OK) {
        removeBuildingById(state, b.id);
    }
    return subErr;
}

ErrorCode BuilderQueue::placeWallLine(GameState& state,
                                      const GameConfig& config,
                                      const std::vector<std::pair<int32_t, int32_t>>& tiles,
                                      int32_t desiredBuilders,
                                      const std::string& requiresProjectId,
                                      std::string* outProjectId) {
    if (tiles.empty()) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    const BuildingDef* def = config.findBuilding("wall");
    if (!def) {
        return ErrorCode::ERR_INTERNAL;
    }

    int32_t effectiveTh = state.town_hall_level;
    if (!requiresProjectId.empty()) {
        const int32_t reqTh = resolveRequiredProjectThLevel(state, requiresProjectId);
        if (reqTh <= state.town_hall_level) {
            return ErrorCode::ERR_TH_REQUIRED;
        }
        effectiveTh = reqTh;
    }

    const int32_t existingWalls = countBuildingsOfType(state, "wall");
    const int32_t cap = config.thLimit(effectiveTh).capFor("wall");
    if (existingWalls + static_cast<int32_t>(tiles.size()) > cap) {
        return ErrorCode::ERR_LIMIT;
    }

    std::set<std::pair<int32_t, int32_t>> seen;
    for (const auto& t : tiles) {
        if (!seen.insert(t).second) {
            return ErrorCode::ERR_OVERLAP;
        }
        const ErrorCode err = validateTerrainAndOverlap(state, config, *def, t.first, t.second, "");
        if (err != ErrorCode::OK) {
            return err;
        }
    }

    const ResourceCost unitCost = config.scaledCost("wall", 1);
    const int32_t unitTimeSec = config.scaledBuildTimeSec("wall", 1);
    const int64_t count = static_cast<int64_t>(tiles.size());
    const ResourceBundle totalCost{
        unitCost.wood * count,
        unitCost.stone * count,
        unitCost.food * count,
        unitCost.gold * count
    };
    const int64_t totalWorkMs = static_cast<int64_t>(unitTimeSec) * count * 1000;

    const int32_t idleCount = countIdleBuilders(state);
    const bool mustQueue = !requiresProjectId.empty() || idleCount == 0;
    if (mustQueue && static_cast<int32_t>(state.upgrade_queue.size()) >= config.thLimit(state.town_hall_level).queue_slots) {
        return ErrorCode::ERR_QUEUE_FULL;
    }
    if (!canAfford(state.resources, totalCost)) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }

    std::vector<std::string> ids;
    ids.reserve(tiles.size());
    for (const auto& t : tiles) {
        Building w;
        w.id = state.allocateId("bld_");
        w.type = "wall";
        w.level = 0;
        w.grid_x = t.first;
        w.grid_y = t.second;
        w.state = "constructing";
        ids.push_back(w.id);
        state.buildings.push_back(w);
    }

    const ErrorCode subErr = submitProject(state, config, ids.front(), ids, "wall", "construct_batch", 1,
                                           tiles.front().first, tiles.front().second,
                                           desiredBuilders, requiresProjectId, totalCost, totalWorkMs, outProjectId);
    if (subErr != ErrorCode::OK) {
        removeBuildingsByIds(state, ids);
    }
    return subErr;
}

ErrorCode BuilderQueue::moveBuilding(GameState& state,
                                     const GameConfig& config,
                                     const std::string& buildingId,
                                     int32_t x,
                                     int32_t y) {
    Building* b = state.findBuilding(buildingId);
    if (!b) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    if (b->state == "constructing" || b->state == "upgrading") {
        return ErrorCode::ERR_BUSY;
    }
    if (b->type == "ancient_gold_mine") {
        return ErrorCode::ERR_NOT_PLACEABLE;
    }

    const BuildingDef* def = config.findBuilding(b->type);
    if (!def) {
        return ErrorCode::ERR_INTERNAL;
    }
    const ErrorCode err = validateTerrainAndOverlap(state, config, *def, x, y, b->id);
    if (err != ErrorCode::OK) {
        return err;
    }
    b->grid_x = x;
    b->grid_y = y;
    return ErrorCode::OK;
}

ErrorCode BuilderQueue::upgradeBuilding(GameState& state,
                                        const GameConfig& config,
                                        const std::string& buildingId,
                                        int32_t desiredBuilders,
                                        const std::string& requiresProjectId,
                                        std::string* outProjectId) {
    Building* b = state.findBuilding(buildingId);
    if (!b) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    const BuildingDef* def = config.findBuilding(b->type);
    if (!def || !def->has_levels) {
        return ErrorCode::ERR_MAX_LEVEL;
    }
    if (b->type == "town_hall" && hasActiveOrQueuedThUpgrade(state)) {
        return ErrorCode::ERR_TH_BUSY;
    }
    if (b->state == "ruined") {
        return ErrorCode::ERR_WRONG_STATE;
    }
    if (b->state != "active" || isBuildingTargetedInQueue(state, b->id)) {
        return ErrorCode::ERR_BUSY;
    }

    const int32_t targetLevel = b->level + 1;
    const int32_t maxTh = config.maxTownHallLevel();
    if (targetLevel > maxTh) {
        return ErrorCode::ERR_MAX_LEVEL;
    }

    if (b->type != "town_hall") {
        const int32_t currentCap = (b->type == "ancient_gold_mine")
                                       ? config.thLimit(state.town_hall_level).gold_mine_cap
                                       : state.town_hall_level;
        if (targetLevel > currentCap) {
            const int32_t reqTh = resolveRequiredProjectThLevel(state, requiresProjectId);
            const int32_t reqCap = (b->type == "ancient_gold_mine")
                                       ? config.thLimit(reqTh).gold_mine_cap
                                       : reqTh;
            if (reqTh == 0 || targetLevel > reqCap) {
                return ErrorCode::ERR_TH_REQUIRED;
            }
        }
    }

    const ResourceCost rc = config.scaledCost(b->type, targetLevel);
    const int32_t timeSec = config.scaledBuildTimeSec(b->type, targetLevel);
    const ResourceBundle cost{rc.wood, rc.stone, rc.food, rc.gold};

    const bool willStartActive = requiresProjectId.empty() && countIdleBuilders(state) > 0;
    const ErrorCode err = submitProject(state, config, b->id, {}, b->type, "upgrade", targetLevel,
                                        b->grid_x, b->grid_y, desiredBuilders, requiresProjectId,
                                        cost, static_cast<int64_t>(timeSec) * 1000, outProjectId);
    if (err == ErrorCode::OK && willStartActive) {
        b->state = "upgrading";
    }
    return err;
}

ErrorCode BuilderQueue::upgradeWallBatch(GameState& state,
                                         const GameConfig& config,
                                         const std::vector<std::string>& ids,
                                         int32_t desiredBuilders,
                                         const std::string& requiresProjectId,
                                         std::string* outProjectId) {
    if (ids.empty() || ids.size() > 25u) {
        return ErrorCode::ERR_BAD_PARAMS;
    }

    std::set<std::string> uniqueIds;
    int32_t commonLevel = -1;
    int32_t firstX = 0;
    int32_t firstY = 0;
    for (size_t i = 0; i < ids.size(); ++i) {
        if (!uniqueIds.insert(ids[i]).second) {
            return ErrorCode::ERR_BAD_PARAMS;
        }
        const Building* b = state.findBuilding(ids[i]);
        if (!b) {
            return ErrorCode::ERR_NOT_FOUND;
        }
        if (b->type != "wall") {
            return ErrorCode::ERR_BAD_PARAMS;
        }
        if (b->state != "active" || isBuildingTargetedInQueue(state, b->id)) {
            return ErrorCode::ERR_BUSY;
        }
        if (i == 0) {
            commonLevel = b->level;
            firstX = b->grid_x;
            firstY = b->grid_y;
        } else if (b->level != commonLevel) {
            return ErrorCode::ERR_BAD_PARAMS;
        }
    }

    const int32_t targetLevel = commonLevel + 1;
    if (targetLevel > config.maxTownHallLevel()) {
        return ErrorCode::ERR_MAX_LEVEL;
    }
    if (targetLevel > state.town_hall_level) {
        const int32_t reqTh = resolveRequiredProjectThLevel(state, requiresProjectId);
        if (reqTh == 0 || targetLevel > reqTh) {
            return ErrorCode::ERR_TH_REQUIRED;
        }
    }

    const ResourceCost unitCost = config.scaledCost("wall", targetLevel);
    const int32_t unitTimeSec = config.scaledBuildTimeSec("wall", targetLevel);
    const int64_t count = static_cast<int64_t>(ids.size());
    const ResourceBundle totalCost{
        unitCost.wood * count,
        unitCost.stone * count,
        unitCost.food * count,
        unitCost.gold * count
    };
    const int64_t totalWorkMs = static_cast<int64_t>(unitTimeSec) * count * 1000;

    const bool willStartActive = requiresProjectId.empty() && countIdleBuilders(state) > 0;
    const ErrorCode err = submitProject(state, config, ids.front(), ids, "wall", "upgrade_batch", targetLevel,
                                        firstX, firstY, desiredBuilders, requiresProjectId,
                                        totalCost, totalWorkMs, outProjectId);
    if (err == ErrorCode::OK && willStartActive) {
        for (const auto& id : ids) {
            if (Building* b = state.findBuilding(id)) {
                b->state = "upgrading";
            }
        }
    }
    return err;
}

ErrorCode BuilderQueue::rebuildGoldMine(GameState& state,
                                        const GameConfig& config,
                                        int32_t desiredBuilders,
                                        const std::string& requiresProjectId,
                                        std::string* outProjectId) {
    Building* mine = nullptr;
    for (auto& b : state.buildings) {
        if (b.type == "ancient_gold_mine") {
            mine = &b;
            break;
        }
    }
    if (!mine) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    if (mine->state != "ruined" || isBuildingTargetedInQueue(state, mine->id)) {
        return ErrorCode::ERR_WRONG_STATE;
    }

    if (config.thLimit(state.town_hall_level).gold_mine_cap < 1) {
        const int32_t reqTh = resolveRequiredProjectThLevel(state, requiresProjectId);
        if (reqTh == 0 || config.thLimit(reqTh).gold_mine_cap < 1) {
            return ErrorCode::ERR_TH_REQUIRED;
        }
    }

    const BuildingDef* def = config.findBuilding("ancient_gold_mine");
    if (!def || !def->has_rebuild) {
        return ErrorCode::ERR_INTERNAL;
    }
    const ResourceBundle cost{
        def->rebuild_cost.wood,
        def->rebuild_cost.stone,
        def->rebuild_cost.food,
        def->rebuild_cost.gold
    };
    const int64_t workMs = static_cast<int64_t>(def->rebuild_time_sec) * 1000;

    const bool willStartActive = requiresProjectId.empty() && countIdleBuilders(state) > 0;
    const ErrorCode err = submitProject(state, config, mine->id, {}, "ancient_gold_mine", "rebuild", 1,
                                        mine->grid_x, mine->grid_y, desiredBuilders, requiresProjectId,
                                        cost, workMs, outProjectId);
    if (err == ErrorCode::OK && willStartActive) {
        mine->state = "constructing";
    }
    return err;
}

ErrorCode BuilderQueue::cancel(GameState& state, const GameConfig& config, const std::string& projectId) {
    for (size_t i = 0; i < state.active_projects.size(); ++i) {
        if (state.active_projects[i].project_id == projectId) {
            const ActiveProject proj = state.active_projects[i];
            refundCost(state.resources, proj.paid_cost, config.constants().cancel_refund_active_pct);

            for (const auto& bid : proj.assigned_builder_ids) {
                if (Builder* builder = state.findBuilder(bid)) {
                    builder->assigned_project_id.clear();
                    builder->dispatch_wait_ms = 0;
                }
            }

            if (proj.action == "construct") {
                removeBuildingById(state, proj.building_id);
            } else if (proj.action == "construct_batch") {
                removeBuildingsByIds(state, proj.building_ids);
            } else if (proj.action == "upgrade") {
                if (Building* b = state.findBuilding(proj.building_id)) {
                    b->state = "active";
                }
            } else if (proj.action == "upgrade_batch") {
                for (const auto& bid : proj.building_ids) {
                    if (Building* b = state.findBuilding(bid)) {
                        b->state = "active";
                    }
                }
            } else if (proj.action == "rebuild") {
                if (Building* b = state.findBuilding(proj.building_id)) {
                    b->state = "ruined";
                }
            }

            state.active_projects.erase(state.active_projects.begin() + static_cast<ptrdiff_t>(i));
            cascadeCancelDependents(state, config, proj.project_id);
            dispatch(state, config);
            return ErrorCode::OK;
        }
    }

    for (size_t i = 0; i < state.upgrade_queue.size(); ++i) {
        if (state.upgrade_queue[i].queue_id == projectId) {
            const QueueEntry q = state.upgrade_queue[i];
            refundCost(state.resources, q.reserved_cost, config.constants().cancel_refund_queued_pct);

            if (q.action == "construct") {
                removeBuildingById(state, q.building_id);
            } else if (q.action == "construct_batch") {
                removeBuildingsByIds(state, q.building_ids);
            }

            state.upgrade_queue.erase(state.upgrade_queue.begin() + static_cast<ptrdiff_t>(i));
            cascadeCancelDependents(state, config, q.queue_id);
            return ErrorCode::OK;
        }
    }

    return ErrorCode::ERR_NOT_FOUND;
}

ErrorCode BuilderQueue::setDesiredBuilders(GameState& state,
                                           const GameConfig& config,
                                           const std::string& projectId,
                                           int32_t n) {
    if (n < 1 || n > static_cast<int32_t>(state.builders.size())) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    if (ActiveProject* proj = state.findActiveProject(projectId)) {
        proj->desired_builders = n;
        if (static_cast<int32_t>(proj->assigned_builder_ids.size()) > n) {
            // Trim excess builders from the end (returning them to idle)
            while (static_cast<int32_t>(proj->assigned_builder_ids.size()) > n) {
                const std::string bid = proj->assigned_builder_ids.back();
                proj->assigned_builder_ids.pop_back();
                if (Builder* b = state.findBuilder(bid)) {
                    b->assigned_project_id.clear();
                    b->dispatch_wait_ms = 0;
                }
            }
            syncProjectDispatchWait(*proj, state);
        } else {
            dispatch(state, config);
        }
        return ErrorCode::OK;
    }
    for (auto& q : state.upgrade_queue) {
        if (q.queue_id == projectId) {
            q.desired_builders = n;
            return ErrorCode::OK;
        }
    }
    return ErrorCode::ERR_NOT_FOUND;
}

ErrorCode BuilderQueue::addBuilder(GameState& state,
                                   const GameConfig& config,
                                   const std::string& projectId,
                                   const std::string& builderId) {
    ActiveProject* proj = state.findActiveProject(projectId);
    if (!proj) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    Builder* builder = state.findBuilder(builderId);
    if (!builder) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    if (!builder->assigned_project_id.empty()) {
        return ErrorCode::ERR_NO_FREE_BUILDER;
    }

    builder->assigned_project_id = proj->project_id;
    builder->dispatch_wait_ms = static_cast<int64_t>(config.constants().builder_dispatch_delay_sec) * 1000;
    proj->assigned_builder_ids.push_back(builder->id);
    if (static_cast<int32_t>(proj->assigned_builder_ids.size()) > proj->desired_builders) {
        proj->desired_builders = static_cast<int32_t>(proj->assigned_builder_ids.size());
    }
    proj->paused = false;
    syncProjectDispatchWait(*proj, state);
    return ErrorCode::OK;
}

ErrorCode BuilderQueue::removeBuilder(GameState& state,
                                      const std::string& projectId,
                                      const std::string& builderId) {
    ActiveProject* proj = state.findActiveProject(projectId);
    if (!proj) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    const auto it = std::find(proj->assigned_builder_ids.begin(), proj->assigned_builder_ids.end(), builderId);
    if (it == proj->assigned_builder_ids.end()) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    proj->assigned_builder_ids.erase(it);
    if (Builder* builder = state.findBuilder(builderId)) {
        builder->assigned_project_id.clear();
        builder->dispatch_wait_ms = 0;
    }
    proj->desired_builders = static_cast<int32_t>(proj->assigned_builder_ids.size());
    proj->paused = proj->assigned_builder_ids.empty();
    syncProjectDispatchWait(*proj, state);
    return ErrorCode::OK;
}

ErrorCode BuilderQueue::reorderQueue(GameState& state,
                                     const std::string& queueId,
                                     int32_t newIndex) {
    if (newIndex < 0 || newIndex >= static_cast<int32_t>(state.upgrade_queue.size())) {
        return ErrorCode::ERR_BAD_PARAMS;
    }
    int32_t oldIndex = -1;
    for (int32_t i = 0; i < static_cast<int32_t>(state.upgrade_queue.size()); ++i) {
        if (state.upgrade_queue[static_cast<size_t>(i)].queue_id == queueId) {
            oldIndex = i;
            break;
        }
    }
    if (oldIndex < 0) {
        return ErrorCode::ERR_NOT_FOUND;
    }
    if (oldIndex == newIndex) {
        return ErrorCode::OK;
    }

    auto candidate = state.upgrade_queue;
    QueueEntry moved = candidate[static_cast<size_t>(oldIndex)];
    candidate.erase(candidate.begin() + oldIndex);
    candidate.insert(candidate.begin() + newIndex, moved);

    // Verify no queued item appears before its queued dependency
    for (size_t i = 0; i < candidate.size(); ++i) {
        if (candidate[i].requires_project_id.empty()) {
            continue;
        }
        for (size_t j = i + 1; j < candidate.size(); ++j) {
            if (candidate[j].queue_id == candidate[i].requires_project_id) {
                return ErrorCode::ERR_BAD_PARAMS;
            }
        }
    }

    state.upgrade_queue = std::move(candidate);
    return ErrorCode::OK;
}

ErrorCode BuilderQueue::finishNow(GameState& state,
                                  const GameConfig& config,
                                  const std::string& projectId) {
    ActiveProject* proj = state.findActiveProject(projectId);
    if (!proj) {
        return ErrorCode::ERR_NOT_FOUND;
    }

    const int32_t remSec = displayRemainingSec(*proj, state, config);
    const int32_t perGold = config.constants().instant_finish_build_sec_per_gold;
    const int64_t goldCost = std::max<int64_t>(
        config.constants().instant_finish_min_gold,
        ceil_div(remSec, perGold));

    const ResourceBundle cost{0, 0, 0, goldCost};
    if (!canAfford(state.resources, cost)) {
        return ErrorCode::ERR_INSUFFICIENT_RESOURCES;
    }
    deductCost(state.resources, cost);

    const ActiveProject copy = *proj;
    state.active_projects.erase(
        std::remove_if(state.active_projects.begin(), state.active_projects.end(),
                       [&](const ActiveProject& p) { return p.project_id == projectId; }),
        state.active_projects.end());

    std::vector<BuilderEvent> dummy;
    completeProject(state, config, copy, dummy);
    dispatch(state, config);
    return ErrorCode::OK;
}

void BuilderQueue::dispatch(GameState& state, const GameConfig& config) {
    const int64_t delayMs = static_cast<int64_t>(config.constants().builder_dispatch_delay_sec) * 1000;
    while (true) {
        const std::vector<std::string> idleIds = sortedIdleBuilderIds(state);
        if (idleIds.empty()) {
            break;
        }

        // Priority (a): active project with lowest project_id whose assigned < desired
        ActiveProject* bestProj = nullptr;
        uint64_t bestKey = UINT64_MAX;
        for (auto& p : state.active_projects) {
            if (static_cast<int32_t>(p.assigned_builder_ids.size()) < p.desired_builders) {
                const uint64_t k = entityOrderKey(p.project_id);
                if (!bestProj || k < bestKey) {
                    bestProj = &p;
                    bestKey = k;
                }
            }
        }
        if (bestProj) {
            const std::string& bid = idleIds.front();
            bestProj->assigned_builder_ids.push_back(bid);
            bestProj->paused = false;
            if (Builder* b = state.findBuilder(bid)) {
                b->assigned_project_id = bestProj->project_id;
                b->dispatch_wait_ms = delayMs;
            }
            syncProjectDispatchWait(*bestProj, state);
            continue;
        }

        // Priority (b): first runnable queue entry in index order
        int32_t runIdx = -1;
        for (int32_t i = 0; i < static_cast<int32_t>(state.upgrade_queue.size()); ++i) {
            if (isQueueEntryRunnable(state, state.upgrade_queue[static_cast<size_t>(i)])) {
                runIdx = i;
                break;
            }
        }
        if (runIdx < 0) {
            break;
        }

        const QueueEntry q = state.upgrade_queue[static_cast<size_t>(runIdx)];
        state.upgrade_queue.erase(state.upgrade_queue.begin() + runIdx);

        ActiveProject proj;
        proj.project_id = state.allocateId("proj_");
        proj.building_id = q.building_id;
        proj.building_ids = q.building_ids;
        proj.building_type = q.building_type;
        proj.action = q.action;
        proj.target_level = q.target_level;
        proj.work_remaining_ms = q.work_total_ms;
        proj.work_carry = 0;
        proj.desired_builders = clampDesiredBuilders(q.desired_builders, state);
        proj.paused = false;
        proj.paid_cost = q.reserved_cost;

        const int32_t take = std::min<int32_t>(proj.desired_builders, static_cast<int32_t>(idleIds.size()));
        for (int32_t i = 0; i < take; ++i) {
            proj.assigned_builder_ids.push_back(idleIds[static_cast<size_t>(i)]);
            if (Builder* b = state.findBuilder(idleIds[static_cast<size_t>(i)])) {
                b->assigned_project_id = proj.project_id;
                b->dispatch_wait_ms = delayMs;
            }
        }
        proj.dispatch_wait_ms = (take > 0) ? delayMs : 0;

        if (proj.action == "upgrade") {
            if (Building* b = state.findBuilding(proj.building_id)) {
                b->state = "upgrading";
            }
        } else if (proj.action == "upgrade_batch") {
            for (const auto& bid : proj.building_ids) {
                if (Building* b = state.findBuilding(bid)) {
                    b->state = "upgrading";
                }
            }
        } else if (proj.action == "rebuild") {
            if (Building* b = state.findBuilding(proj.building_id)) {
                b->state = "constructing";
            }
        }

        // Rebind any queue entries depending on q.queue_id to the promoted proj.project_id
        for (auto& remainingQ : state.upgrade_queue) {
            if (remainingQ.requires_project_id == q.queue_id) {
                remainingQ.requires_project_id = proj.project_id;
            }
        }

        state.active_projects.push_back(proj);
    }
}

std::vector<BuilderEvent> BuilderQueue::tick(GameState& state, const GameConfig& config, int64_t dtMs) {
    std::vector<BuilderEvent> events;
    if (dtMs <= 0 || state.active_projects.empty()) {
        return events;
    }

    // Track per-project remaining ms from dtMs so a project finishing mid-interval
    // does not give a newly dispatched project more than the remaining sub-interval.
    std::map<std::string, int64_t> projBudget;
    for (const auto& p : state.active_projects) {
        projBudget[p.project_id] = dtMs;
    }

    while (true) {
        std::vector<std::string> order;
        order.reserve(state.active_projects.size());
        for (const auto& p : state.active_projects) {
            auto it = projBudget.find(p.project_id);
            if (it != projBudget.end() && it->second > 0) {
                order.push_back(p.project_id);
            }
        }
        if (order.empty()) {
            break;
        }
        std::sort(order.begin(), order.end(), [](const std::string& a, const std::string& b) {
            return entityOrderKey(a) < entityOrderKey(b);
        });

        std::vector<std::pair<ActiveProject, int64_t>> completed;
        for (const auto& pid : order) {
            ActiveProject* proj = state.findActiveProject(pid);
            if (!proj) continue;
            int64_t remMs = projBudget[pid];
            projBudget[pid] = 0;

            if (proj->paused || proj->assigned_builder_ids.empty()) {
                continue;
            }

            while (remMs > 0 && proj->work_remaining_ms > 0) {
                int64_t minWait = INT64_MAX;
                int32_t k = 0;
                for (const auto& bid : proj->assigned_builder_ids) {
                    const Builder* b = state.findBuilder(bid);
                    if (!b) continue;
                    if (b->dispatch_wait_ms <= 0) {
                        ++k;
                    } else if (b->dispatch_wait_ms < minWait) {
                        minWait = b->dispatch_wait_ms;
                    }
                }

                int64_t subMs = remMs;
                if (minWait < subMs) {
                    subMs = minWait;
                }

                int64_t usedMs = subMs;
                if (k > 0) {
                    const auto& speedTable = config.tables().builder_speed_bp;
                    const size_t idx = static_cast<size_t>(std::min<int32_t>(k, static_cast<int32_t>(speedTable.size())) - 1);
                    const int64_t speedBp = speedTable[idx];
                    const int64_t acc = subMs * speedBp + proj->work_carry;
                    const int64_t workDone = acc / 10000;
                    if (workDone >= proj->work_remaining_ms) {
                        const int64_t needed = proj->work_remaining_ms * 10000 - proj->work_carry;
                        usedMs = std::max<int64_t>(0, ceil_div(needed, speedBp));
                        const int64_t exactAcc = usedMs * speedBp + proj->work_carry;
                        proj->work_remaining_ms -= exactAcc / 10000;
                        proj->work_carry = exactAcc % 10000;
                    } else {
                        proj->work_remaining_ms -= workDone;
                        proj->work_carry = acc % 10000;
                    }
                }

                for (const auto& bid : proj->assigned_builder_ids) {
                    if (Builder* b = state.findBuilder(bid)) {
                        if (b->dispatch_wait_ms > 0) {
                            b->dispatch_wait_ms = std::max<int64_t>(0, b->dispatch_wait_ms - usedMs);
                        }
                    }
                }
                remMs -= usedMs;
                syncProjectDispatchWait(*proj, state);

                if (proj->work_remaining_ms <= 0) {
                    break;
                }
            }

            if (proj->work_remaining_ms <= 0) {
                completed.push_back({*proj, remMs});
            }
        }

        if (completed.empty()) {
            break;
        }

        // Complete in ascending project_id order and pass remaining sub-interval ms to newly dispatched projects
        int64_t minLeftoverMs = INT64_MAX;
        for (const auto& item : completed) {
            if (item.second < minLeftoverMs) {
                minLeftoverMs = item.second;
            }
            const std::string& pid = item.first.project_id;
            state.active_projects.erase(
                std::remove_if(state.active_projects.begin(), state.active_projects.end(),
                               [&](const ActiveProject& p) { return p.project_id == pid; }),
                state.active_projects.end());
            completeProject(state, config, item.first, events);
        }

        std::set<std::string> beforeIds;
        for (const auto& p : state.active_projects) {
            beforeIds.insert(p.project_id);
        }
        dispatch(state, config);
        if (minLeftoverMs > 0 && minLeftoverMs != INT64_MAX) {
            for (const auto& p : state.active_projects) {
                if (beforeIds.find(p.project_id) == beforeIds.end()) {
                    projBudget[p.project_id] = minLeftoverMs;
                }
            }
        }
    }

    return events;
}

int32_t BuilderQueue::displayRemainingSec(const ActiveProject& proj, const GameState& state, const GameConfig& config) {
    if (proj.work_remaining_ms <= 0) {
        return 0;
    }
    int32_t k = countWorkingBuilders(proj, state);
    if (k <= 0) {
        k = std::max<int32_t>(1, static_cast<int32_t>(proj.assigned_builder_ids.size()));
    }
    const auto& speedTable = config.tables().builder_speed_bp;
    const size_t idx = static_cast<size_t>(std::min<int32_t>(k, static_cast<int32_t>(speedTable.size())) - 1);
    const int64_t speedBp = speedTable[idx];
    const int64_t effMs = ceil_div(proj.work_remaining_ms * 10000, speedBp);
    const int64_t waitMs = (countWorkingBuilders(proj, state) == 0) ? proj.dispatch_wait_ms : 0;
    return static_cast<int32_t>(ceil_div(effMs + waitMs, 1000));
}

int64_t BuilderQueue::nextCompletionSec(const ActiveProject& proj, const GameState& state, const GameConfig& config) {
    if (proj.paused || proj.assigned_builder_ids.empty() || proj.work_remaining_ms <= 0) {
        return -1;
    }
    const int32_t k = countWorkingBuilders(proj, state);
    if (k <= 0) {
        return -1;
    }
    const auto& speedTable = config.tables().builder_speed_bp;
    const size_t idx = static_cast<size_t>(std::min<int32_t>(k, static_cast<int32_t>(speedTable.size())) - 1);
    const int64_t speedBp = speedTable[idx];
    const int64_t needed = proj.work_remaining_ms * 10000 - proj.work_carry;
    if (needed <= 0) {
        return 0;
    }
    const int64_t msNeeded = ceil_div(needed, speedBp);
    return ceil_div(msNeeded, 1000);
}

int64_t BuilderQueue::nextDispatchSec(const ActiveProject& proj, const GameState& state) {
    if (proj.paused) {
        return -1;
    }
    int64_t minWait = INT64_MAX;
    for (const auto& bid : proj.assigned_builder_ids) {
        const Builder* b = state.findBuilder(bid);
        if (b && b->dispatch_wait_ms > 0 && b->dispatch_wait_ms < minWait) {
            minWait = b->dispatch_wait_ms;
        }
    }
    if (minWait == INT64_MAX) {
        return -1;
    }
    return ceil_div(minWait, 1000);
}

void BuilderQueue::recomputeOverCap(GameState& state, const GameConfig& config) {
    state.over_cap_types.clear();
    const TownHallLimit& lim = config.thLimit(state.town_hall_level);
    for (const auto& kv : lim.building_caps) {
        const int32_t count = countBuildingsOfType(state, kv.first);
        if (count > kv.second) {
            state.over_cap_types[kv.first] = true;
        }
    }
}

}  // namespace clashdev
