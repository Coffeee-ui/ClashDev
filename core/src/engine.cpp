#include <clashdev/engine.h>
#include <clashdev/builder_queue.h>
#include <clashdev/economy.h>
#include <clashdev/math.h>
#include <clashdev/offline.h>
#include <clashdev/save_codec.h>

#include <algorithm>
#include <nlohmann/json.hpp>

namespace clashdev {
namespace {

uint64_t fnv1a64(const std::string& text) {
    uint64_t h = 14695981039346656037ULL;
    for (unsigned char c : text) {
        h ^= static_cast<uint64_t>(c);
        h *= 1099511628211ULL;
    }
    return h;
}

std::string makeDeterministicUuidV4(uint64_t seed) {
    Rng r{seed};
    const uint64_t hi = (r.next() & 0xFFFFFFFFFFFF0FFFULL) | 0x0000000000004000ULL;
    const uint64_t lo = (r.next() & 0x3FFFFFFFFFFFFFFFULL) | 0x8000000000000000ULL;
    static constexpr char hex[] = "0123456789abcdef";
    auto appendHex = [&](std::string& out, uint64_t val, int digits) {
        for (int i = digits - 1; i >= 0; --i) {
            out.push_back(hex[(val >> static_cast<uint64_t>(i * 4)) & 0xFu]);
        }
    };
    std::string uuid;
    uuid.reserve(36);
    appendHex(uuid, (hi >> 32) & 0xFFFFFFFFULL, 8);
    uuid.push_back('-');
    appendHex(uuid, (hi >> 16) & 0xFFFFULL, 4);
    uuid.push_back('-');
    appendHex(uuid, hi & 0xFFFFULL, 4);
    uuid.push_back('-');
    appendHex(uuid, (lo >> 48) & 0xFFFFULL, 4);
    uuid.push_back('-');
    appendHex(uuid, lo & 0xFFFFFFFFFFFFULL, 12);
    return uuid;
}

int32_t workerSlotsForBuilding(const GameState& state, const Building& b) {
    if (b.state != "active") {
        return 0;
    }
    if (b.type == "farm" || b.type == "fishing_port") {
        return 1;
    }
    if (b.type == "ancient_gold_mine") {
        return b.level;
    }
    (void)state;
    return 0;
}

std::string expectedBuildingTypeForWorker(const std::string& workerType) {
    if (workerType == "farmer") return "farm";
    if (workerType == "fisherman") return "fishing_port";
    if (workerType == "gold_miner") return "ancient_gold_mine";
    return "";
}

nlohmann::json summaryToJson(const OfflineSummary& s) {
    return nlohmann::json{
        {"dt_raw_sec", s.dt_raw_sec},
        {"show_modal", s.show_modal},
        {"gained", {
            {"wood_milli", s.gained.wood_milli},
            {"stone_milli", s.gained.stone_milli},
            {"food_milli", s.gained.food_milli},
            {"gold_milli", s.gained.gold_milli},
            {"wood", s.gained.wood_milli / 1000},
            {"stone", s.gained.stone_milli / 1000},
            {"food", s.gained.food_milli / 1000},
            {"gold", s.gained.gold_milli / 1000}
        }},
        {"finished_buildings", s.finished_buildings},
        {"troops_trained", s.troops_trained},
        {"troops_healed", s.troops_healed},
        {"workers_upgraded", s.workers_upgraded},
        {"raid_ready", s.raid_ready}
    };
}

}  // namespace

Engine::Engine(GameConfig config) : config_(std::move(config)) {}

Engine::Result Engine::makeResult(ErrorCode code, const std::string& dataJson) const {
    Result r;
    r.ok = (code == ErrorCode::OK);
    r.code = errorCodeToString(code);
    r.dataJson = dataJson;
    return r;
}

Engine::Result Engine::execute(const std::string& cmdJson) {
    const nlohmann::json j = nlohmann::json::parse(cmdJson, nullptr, false);
    if (j.is_discarded() || !j.is_object() || !j.contains("cmd") || !j["cmd"].is_string()) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    const std::string cmd = j["cmd"].get<std::string>();
    if (cmd == "NEW_GAME") {
        return cmdNewGame(cmdJson);
    }
    if (!has_state_) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }

    if (cmd == "PLACE_BUILDING") {
        if (!j.contains("type") || !j["type"].is_string() ||
            !j.contains("x") || !j["x"].is_number_integer() ||
            !j.contains("y") || !j["y"].is_number_integer()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const std::string type = j["type"].get<std::string>();
        const int32_t x = j["x"].get<int32_t>();
        const int32_t y = j["y"].get<int32_t>();
        const int32_t desired = j.value("desired_builders", 1);
        const std::string req = (j.contains("requires_project_id") && j["requires_project_id"].is_string())
                                    ? j["requires_project_id"].get<std::string>()
                                    : "";
        std::string projId;
        const ErrorCode err = BuilderQueue::placeBuilding(state_, config_, type, x, y, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "PLACE_WALL_LINE") {
        if (!j.contains("tiles") || !j["tiles"].is_array()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::vector<std::pair<int32_t, int32_t>> tiles;
        for (const auto& t : j["tiles"]) {
            if (!t.is_array() || t.size() != 2 || !t[0].is_number_integer() || !t[1].is_number_integer()) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            tiles.emplace_back(t[0].get<int32_t>(), t[1].get<int32_t>());
        }
        const int32_t desired = j.value("desired_builders", 1);
        const std::string req = (j.contains("requires_project_id") && j["requires_project_id"].is_string())
                                    ? j["requires_project_id"].get<std::string>()
                                    : "";
        std::string projId;
        const ErrorCode err = BuilderQueue::placeWallLine(state_, config_, tiles, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "MOVE_BUILDING") {
        if (!j.contains("id") || !j["id"].is_string() ||
            !j.contains("x") || !j["x"].is_number_integer() ||
            !j.contains("y") || !j["y"].is_number_integer()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const ErrorCode err = BuilderQueue::moveBuilding(
            state_, config_, j["id"].get<std::string>(), j["x"].get<int32_t>(), j["y"].get<int32_t>());
        return makeResult(err);
    }

    if (cmd == "UPGRADE_BUILDING") {
        if (!j.contains("id") || !j["id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const int32_t desired = j.value("desired_builders", 1);
        const std::string req = (j.contains("requires_project_id") && j["requires_project_id"].is_string())
                                    ? j["requires_project_id"].get<std::string>()
                                    : "";
        std::string projId;
        const ErrorCode err = BuilderQueue::upgradeBuilding(
            state_, config_, j["id"].get<std::string>(), desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "UPGRADE_WALL_BATCH") {
        if (!j.contains("ids") || !j["ids"].is_array()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::vector<std::string> ids;
        for (const auto& el : j["ids"]) {
            if (!el.is_string()) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            ids.push_back(el.get<std::string>());
        }
        const int32_t desired = j.value("desired_builders", 1);
        const std::string req = (j.contains("requires_project_id") && j["requires_project_id"].is_string())
                                    ? j["requires_project_id"].get<std::string>()
                                    : "";
        std::string projId;
        const ErrorCode err = BuilderQueue::upgradeWallBatch(state_, config_, ids, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "REBUILD_GOLD_MINE") {
        const int32_t desired = j.value("desired_builders", 1);
        const std::string req = (j.contains("requires_project_id") && j["requires_project_id"].is_string())
                                    ? j["requires_project_id"].get<std::string>()
                                    : "";
        std::string projId;
        const ErrorCode err = BuilderQueue::rebuildGoldMine(state_, config_, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "CANCEL_PROJECT") {
        if (!j.contains("project_id") || !j["project_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::cancel(state_, config_, j["project_id"].get<std::string>()));
    }

    if (cmd == "SET_DESIRED_BUILDERS") {
        if (!j.contains("project_id") || !j["project_id"].is_string() ||
            !j.contains("n") || !j["n"].is_number_integer()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::setDesiredBuilders(
            state_, config_, j["project_id"].get<std::string>(), j["n"].get<int32_t>()));
    }

    if (cmd == "ADD_BUILDER") {
        if (!j.contains("project_id") || !j["project_id"].is_string() ||
            !j.contains("builder_id") || !j["builder_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::addBuilder(
            state_, config_, j["project_id"].get<std::string>(), j["builder_id"].get<std::string>()));
    }

    if (cmd == "REMOVE_BUILDER") {
        if (!j.contains("project_id") || !j["project_id"].is_string() ||
            !j.contains("builder_id") || !j["builder_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::removeBuilder(
            state_, j["project_id"].get<std::string>(), j["builder_id"].get<std::string>()));
    }

    if (cmd == "REORDER_QUEUE") {
        if (!j.contains("queue_id") || !j["queue_id"].is_string() ||
            !j.contains("new_index") || !j["new_index"].is_number_integer()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::reorderQueue(
            state_, j["queue_id"].get<std::string>(), j["new_index"].get<int32_t>()));
    }

    if (cmd == "FINISH_NOW") {
        if (!j.contains("target") || !j["target"].is_string() ||
            !j.contains("id") || !j["id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const std::string target = j["target"].get<std::string>();
        if (target == "project") {
            return makeResult(BuilderQueue::finishNow(state_, config_, j["id"].get<std::string>()));
        }
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    if (cmd == "HIRE_WORKER") {
        if (!j.contains("kind") || !j["kind"].is_string() ||
            !j.contains("building_id") || !j["building_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return cmdHireWorker(j["kind"].get<std::string>(), j["building_id"].get<std::string>());
    }

    if (cmd == "ASSIGN_WORKER") {
        if (!j.contains("worker_id") || !j["worker_id"].is_string() ||
            !j.contains("building_id") || !j["building_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return cmdAssignWorker(j["worker_id"].get<std::string>(), j["building_id"].get<std::string>());
    }

    if (cmd == "UPGRADE_WORKER") {
        if (!j.contains("worker_id") || !j["worker_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return cmdUpgradeWorker(j["worker_id"].get<std::string>());
    }

    if (cmd == "SET_SETTING") {
        if (!j.contains("key") || !j["key"].is_string() || !j.contains("value")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return cmdSetSetting(j["key"].get<std::string>(), j["value"].dump());
    }

    if (cmd == "TUTORIAL_ADVANCE") {
        if (!j.contains("step") || !j["step"].is_number_integer()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        state_.tutorial.step = j["step"].get<int32_t>();
        if (j.contains("completed") && j["completed"].is_boolean()) {
            state_.tutorial.completed = j["completed"].get<bool>();
        }
        return makeResult(ErrorCode::OK);
    }

    return makeResult(ErrorCode::ERR_UNKNOWN_CMD);
}

Engine::Result Engine::cmdNewGame(const std::string& cmdJson) {
    if (has_state_) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    const nlohmann::json j = nlohmann::json::parse(cmdJson, nullptr, false);
    if (!j.contains("chief_name") || !j["chief_name"].is_string() ||
        !j.contains("village_name") || !j["village_name"].is_string() ||
        !j.contains("crest_id") || !j["crest_id"].is_string()) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    const std::string chiefName = j["chief_name"].get<std::string>();
    const std::string villageName = j["village_name"].get<std::string>();
    const std::string crestId = j["crest_id"].get<std::string>();

    if (chiefName.size() < 3 || chiefName.size() > 16 ||
        villageName.size() < 3 || villageName.size() > 20 ||
        !config_.hasCrest(crestId)) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    GameState st;
    const uint64_t nameHash = fnv1a64(chiefName + "|" + villageName + "|" + crestId);
    st.meta.save_version = 1;
    st.meta.schema_version = config_.schemaVersion();
    st.meta.engine_version = config_.engineMinVersion();
    st.meta.player_id = makeDeterministicUuidV4(nameHash);
    st.meta.chief_name = chiefName;
    st.meta.village_name = villageName;
    st.meta.crest_id = crestId;
    st.meta.lan_enabled = j.value("lan_enabled", false);

    st.rng.next_entity_id = 1;
    st.rng.state = hash64(fnv1a64(st.meta.player_id));
    st.town_hall_level = 1;

    const StarterConfig& sc = config_.starter();
    st.resources.wood_milli = sc.resources.wood * 1000;
    st.resources.stone_milli = sc.resources.stone * 1000;
    st.resources.food_milli = sc.resources.food * 1000;
    st.resources.gold_milli = sc.resources.gold * 1000;

    // Starter builders: Chief + 1 Builder (for starter Builder Hut #1)
    st.builders.push_back(Builder{"chief", "chief", "", 0});
    st.builders.push_back(Builder{"b_1", "builder", "", 0});

    for (const auto& sb : sc.buildings) {
        Building b;
        b.id = st.allocateId("bld_");
        b.type = sb.type;
        b.level = 1;
        b.grid_x = sb.x;
        b.grid_y = sb.y;
        b.state = "active";
        st.buildings.push_back(b);
    }

    if (!sc.gold_mine_state.empty()) {
        Building gm;
        gm.id = st.allocateId("bld_");
        gm.type = "ancient_gold_mine";
        gm.level = 0;
        gm.grid_x = sc.gold_mine_x;
        gm.grid_y = sc.gold_mine_y;
        gm.state = sc.gold_mine_state;
        st.buildings.push_back(gm);
    }

    for (const auto& sw : sc.workers) {
        Worker w;
        w.id = st.allocateId("w_");
        w.type = sw.type;
        w.level = sw.level;
        for (auto& b : st.buildings) {
            if (b.type == sw.building_type) {
                w.assigned_building_id = b.id;
                b.assigned_worker_ids.push_back(w.id);
                break;
            }
        }
        st.workers.push_back(w);
    }

    st.army.hero.id = "hero_01";
    st.army.hero.level = 1;
    st.army.hero.current_hp = config_.heroBaseHp();
    st.army.hero.state = "stationed";

    for (const auto& sa : sc.army) {
        const UnitBaseDef* udef = config_.findUnit(sa.type);
        const int32_t hp = udef ? udef->base_hp : 0;
        for (int32_t i = 0; i < sa.count; ++i) {
            TroopState t;
            t.id = st.allocateId("u_");
            t.type = sa.type;
            t.level = 1;
            t.current_hp = hp;
            t.state = "stationed";
            st.army.troops.push_back(t);
        }
    }

    st.raid_state.state = "countdown";
    st.raid_state.wave_number = 1;
    st.raid_state.seconds_until_next_raid = config_.constants().raid_interval_sec;
    st.raid_state.is_boss_wave_next = false;

    state_ = std::move(st);
    has_state_ = true;
    tick_accum_ms_ = 0;
    second_accum_ms_ = 0;
    BuilderQueue::recomputeOverCap(state_, config_);
    return makeResult(ErrorCode::OK, nlohmann::json{{"player_id", state_.meta.player_id}}.dump());
}

Engine::Result Engine::cmdHireWorker(const std::string& kind, const std::string& buildingId) {
    const auto costIt = config_.constants().worker_hire_cost.find(kind);
    if (costIt == config_.constants().worker_hire_cost.end()) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }
    Building* b = state_.findBuilding(buildingId);
    if (!b) {
        return makeResult(ErrorCode::ERR_NOT_FOUND);
    }
    if (b->type != expectedBuildingTypeForWorker(kind)) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }
    if (b->state != "active") {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    const int32_t slots = workerSlotsForBuilding(state_, *b);
    if (static_cast<int32_t>(b->assigned_worker_ids.size()) >= slots) {
        return makeResult(ErrorCode::ERR_NO_SLOT);
    }
    const ResourceBundle cost{
        costIt->second.wood, costIt->second.stone, costIt->second.food, costIt->second.gold
    };
    if (!canAfford(state_.resources, cost)) {
        return makeResult(ErrorCode::ERR_INSUFFICIENT_RESOURCES);
    }
    deductCost(state_.resources, cost);

    Worker w;
    w.id = state_.allocateId("w_");
    w.type = kind;
    w.level = 1;
    w.assigned_building_id = b->id;
    b->assigned_worker_ids.push_back(w.id);
    state_.workers.push_back(w);
    return makeResult(ErrorCode::OK, nlohmann::json{{"worker_id", w.id}}.dump());
}

Engine::Result Engine::cmdAssignWorker(const std::string& workerId, const std::string& buildingId) {
    Worker* w = state_.findWorker(workerId);
    if (!w) {
        return makeResult(ErrorCode::ERR_NOT_FOUND);
    }
    Building* target = state_.findBuilding(buildingId);
    if (!target) {
        return makeResult(ErrorCode::ERR_NOT_FOUND);
    }
    if (target->type != expectedBuildingTypeForWorker(w->type)) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }
    if (target->state != "active") {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    if (w->assigned_building_id == target->id) {
        return makeResult(ErrorCode::OK);
    }
    const int32_t slots = workerSlotsForBuilding(state_, *target);
    if (static_cast<int32_t>(target->assigned_worker_ids.size()) >= slots) {
        return makeResult(ErrorCode::ERR_NO_SLOT);
    }

    if (!w->assigned_building_id.empty()) {
        if (Building* oldB = state_.findBuilding(w->assigned_building_id)) {
            oldB->assigned_worker_ids.erase(
                std::remove(oldB->assigned_worker_ids.begin(), oldB->assigned_worker_ids.end(), w->id),
                oldB->assigned_worker_ids.end());
        }
    }
    w->assigned_building_id = target->id;
    target->assigned_worker_ids.push_back(w->id);
    return makeResult(ErrorCode::OK);
}

Engine::Result Engine::cmdUpgradeWorker(const std::string& workerId) {
    Worker* w = state_.findWorker(workerId);
    if (!w) {
        return makeResult(ErrorCode::ERR_NOT_FOUND);
    }
    if (w->upgrade_remaining_ms > 0) {
        return makeResult(ErrorCode::ERR_BUSY);
    }
    const int32_t targetLevel = w->level + 1;
    if (targetLevel > state_.town_hall_level) {
        return makeResult(ErrorCode::ERR_TH_REQUIRED);
    }
    const ResourceBundle cost{0, 0, config_.workerUpgradeFood(targetLevel), 0};
    if (!canAfford(state_.resources, cost)) {
        return makeResult(ErrorCode::ERR_INSUFFICIENT_RESOURCES);
    }
    deductCost(state_.resources, cost);
    w->upgrade_remaining_ms = static_cast<int64_t>(config_.workerUpgradeTimeSec(targetLevel)) * 1000;
    return makeResult(ErrorCode::OK);
}

Engine::Result Engine::cmdSetSetting(const std::string& key, const std::string& valueJson) {
    const nlohmann::json val = nlohmann::json::parse(valueJson, nullptr, false);
    if (val.is_discarded()) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }
    if (key == "sfx_volume") {
        if (!val.is_number_integer()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        const int32_t v = val.get<int32_t>();
        if (v < 0 || v > 100) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.sfx_volume = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "music_volume") {
        if (!val.is_number_integer()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        const int32_t v = val.get<int32_t>();
        if (v < 0 || v > 100) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.music_volume = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "haptics") {
        if (!val.is_boolean()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.haptics = val.get<bool>();
        return makeResult(ErrorCode::OK);
    }
    if (key == "colorblind") {
        if (!val.is_boolean()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.colorblind = val.get<bool>();
        return makeResult(ErrorCode::OK);
    }
    if (key == "text_scale") {
        if (!val.is_number_integer()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        const int32_t v = val.get<int32_t>();
        if (v != 100 && v != 115 && v != 130) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.text_scale = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "lan_enabled") {
        if (!val.is_boolean()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.meta.lan_enabled = val.get<bool>();
        return makeResult(ErrorCode::OK);
    }
    if (key == "auto_update_check") {
        if (!val.is_boolean()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.auto_update_check = val.get<bool>();
        return makeResult(ErrorCode::OK);
    }
    return makeResult(ErrorCode::ERR_BAD_PARAMS);
}

void Engine::advanceWorkerUpgrades(int64_t dtMs, std::vector<std::string>& outCompletedWorkers) {
    std::vector<size_t> upgrading;
    for (size_t i = 0; i < state_.workers.size(); ++i) {
        if (state_.workers[i].upgrade_remaining_ms > 0) {
            upgrading.push_back(i);
        }
    }
    std::sort(upgrading.begin(), upgrading.end(), [&](size_t a, size_t b) {
        return entityOrderKey(state_.workers[a].id) < entityOrderKey(state_.workers[b].id);
    });
    const size_t cap = std::min<size_t>(
        upgrading.size(),
        static_cast<size_t>(std::max<int32_t>(0, config_.constants().worker_max_concurrent_upgrades)));
    for (size_t i = 0; i < cap; ++i) {
        Worker& w = state_.workers[upgrading[i]];
        w.upgrade_remaining_ms = std::max<int64_t>(0, w.upgrade_remaining_ms - dtMs);
        if (w.upgrade_remaining_ms == 0) {
            w.level += 1;
            outCompletedWorkers.push_back(w.id);
        }
    }
}

std::string Engine::advance(int64_t dtMs) {
    nlohmann::json events = nlohmann::json::array();
    if (!has_state_ || dtMs <= 0) {
        return events.dump();
    }

    const int64_t stepMs = config_.constants().tick_ms;
    tick_accum_ms_ += dtMs;
    while (tick_accum_ms_ >= stepMs) {
        tick_accum_ms_ -= stepMs;

        // Accumulate 1 second at the start of each 1000ms interval so rate boundaries align with OfflineResolver.
        if (second_accum_ms_ == 0) {
            accumulate(state_, config_, 1, 100);
        }

        const auto bEvents = BuilderQueue::tick(state_, config_, stepMs);
        for (const auto& ev : bEvents) {
            events.push_back({{"type", ev.type}, {"id", ev.id}});
        }

        std::vector<std::string> doneWorkers;
        advanceWorkerUpgrades(stepMs, doneWorkers);
        for (const auto& wid : doneWorkers) {
            events.push_back({{"type", "WORKER_UPGRADE_DONE"}, {"id", wid}});
        }

        second_accum_ms_ += stepMs;
        if (second_accum_ms_ >= 1000) {
            second_accum_ms_ -= 1000;
            if (state_.raid_state.state == "countdown" && state_.raid_state.seconds_until_next_raid > 0) {
                state_.raid_state.seconds_until_next_raid -= 1;
                if (state_.raid_state.seconds_until_next_raid == 0) {
                    state_.raid_state.state = "ready";
                    events.push_back({{"type", "RAID_READY"}});
                }
            }
        }
    }
    return events.dump();
}

std::string Engine::resolveOffline(int64_t sec) {
    if (!has_state_) {
        return "{}";
    }
    const OfflineSummary sum = OfflineResolver::resolve(state_, config_, sec);
    return summaryToJson(sum).dump();
}

std::string Engine::query(const std::string& name, const std::string& argsJson) {
    (void)argsJson;
    if (!has_state_) {
        return "{}";
    }

    if (name == "hud") {
        int32_t busyBuilders = 0;
        for (const auto& b : state_.builders) {
            if (!b.assigned_project_id.empty()) {
                ++busyBuilders;
            }
        }
        return nlohmann::json{
            {"chief_name", state_.meta.chief_name},
            {"village_name", state_.meta.village_name},
            {"crest_id", state_.meta.crest_id},
            {"town_hall_level", state_.town_hall_level},
            {"builders_busy", busyBuilders},
            {"builders_total", static_cast<int32_t>(state_.builders.size())},
            {"queue_waiting", static_cast<int32_t>(state_.upgrade_queue.size())},
            {"queue_capacity", config_.thLimit(state_.town_hall_level).queue_slots},
            {"resources", {
                {"wood", state_.resources.wood_milli / 1000},
                {"stone", state_.resources.stone_milli / 1000},
                {"food", state_.resources.food_milli / 1000},
                {"gold", state_.resources.gold_milli / 1000},
                {"wood_milli", state_.resources.wood_milli},
                {"stone_milli", state_.resources.stone_milli},
                {"food_milli", state_.resources.food_milli},
                {"gold_milli", state_.resources.gold_milli}
            }},
            {"rates_per_hour_milli", {
                {"wood", ratePerHourMilli(state_, config_, Resource::Wood)},
                {"stone", ratePerHourMilli(state_, config_, Resource::Stone)},
                {"food", ratePerHourMilli(state_, config_, Resource::Food)},
                {"gold", ratePerHourMilli(state_, config_, Resource::Gold)}
            }},
            {"raid", {
                {"state", state_.raid_state.state},
                {"wave_number", state_.raid_state.wave_number},
                {"seconds_until_next_raid", state_.raid_state.seconds_until_next_raid},
                {"is_boss_wave_next", state_.raid_state.is_boss_wave_next}
            }}
        }.dump();
    }

    if (name == "buildings") {
        nlohmann::json arr = nlohmann::json::array();
        for (const auto& b : state_.buildings) {
            arr.push_back({
                {"id", b.id},
                {"type", b.type},
                {"level", b.level},
                {"grid_x", b.grid_x},
                {"grid_y", b.grid_y},
                {"state", b.state},
                {"assigned_worker_ids", b.assigned_worker_ids}
            });
        }
        nlohmann::json overCap = nlohmann::json::object();
        for (const auto& kv : state_.over_cap_types) {
            overCap[kv.first] = kv.second;
        }
        return nlohmann::json{{"buildings", arr}, {"over_cap", overCap}}.dump();
    }

    if (name == "queue") {
        nlohmann::json active = nlohmann::json::array();
        for (const auto& p : state_.active_projects) {
            nlohmann::json pj = {
                {"project_id", p.project_id},
                {"building_id", p.building_id},
                {"building_type", p.building_type},
                {"action", p.action},
                {"target_level", p.target_level},
                {"work_remaining_ms", p.work_remaining_ms},
                {"display_remaining_sec", BuilderQueue::displayRemainingSec(p, state_, config_)},
                {"desired_builders", p.desired_builders},
                {"assigned_builder_ids", p.assigned_builder_ids},
                {"paused", p.paused}
            };
            if (!p.building_ids.empty()) {
                pj["building_ids"] = p.building_ids;
            }
            active.push_back(pj);
        }
        nlohmann::json waiting = nlohmann::json::array();
        for (const auto& q : state_.upgrade_queue) {
            nlohmann::json qj = {
                {"queue_id", q.queue_id},
                {"building_id", q.building_id},
                {"building_type", q.building_type},
                {"action", q.action},
                {"target_level", q.target_level},
                {"desired_builders", q.desired_builders},
                {"requires_project_id", q.requires_project_id.empty() ? nlohmann::json(nullptr)
                                                                      : nlohmann::json(q.requires_project_id)},
                {"work_total_ms", q.work_total_ms}
            };
            if (!q.building_ids.empty()) {
                qj["building_ids"] = q.building_ids;
            }
            waiting.push_back(qj);
        }
        return nlohmann::json{
            {"waiting_count", static_cast<int32_t>(state_.upgrade_queue.size())},
            {"queue_capacity", config_.thLimit(state_.town_hall_level).queue_slots},
            {"active_projects", active},
            {"upgrade_queue", waiting}
        }.dump();
    }

    if (name == "settings") {
        return nlohmann::json{
            {"sfx_volume", state_.settings.sfx_volume},
            {"music_volume", state_.settings.music_volume},
            {"haptics", state_.settings.haptics},
            {"colorblind", state_.settings.colorblind},
            {"text_scale", state_.settings.text_scale},
            {"lan_enabled", state_.meta.lan_enabled},
            {"auto_update_check", state_.settings.auto_update_check}
        }.dump();
    }

    if (name == "tutorial") {
        return nlohmann::json{
            {"completed", state_.tutorial.completed},
            {"step", state_.tutorial.step}
        }.dump();
    }

    if (name == "welcome_back") {
        if (!state_.has_pending_offline_summary) {
            return "null";
        }
        return summaryToJson(state_.pending_offline_summary).dump();
    }

    return "{}";
}

std::string Engine::serializeSave() {
    if (!has_state_) {
        return "";
    }
    return serializeWithChecksum(state_);
}

int32_t Engine::loadSave(const std::string& saveJson) {
    GameState loaded;
    const ErrorCode err = loadWithChecksum(saveJson, loaded);
    if (err != ErrorCode::OK) {
        return errorCodeIndex(err);
    }
    state_ = std::move(loaded);
    has_state_ = true;
    tick_accum_ms_ = 0;
    second_accum_ms_ = 0;
    BuilderQueue::recomputeOverCap(state_, config_);
    return 0;
}

}  // namespace clashdev
