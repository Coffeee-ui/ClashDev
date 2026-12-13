#include <clashdev/engine.h>
#include <clashdev/army.h>
#include <clashdev/battle.h>
#include <clashdev/builder_queue.h>
#include <clashdev/campaign.h>
#include <clashdev/economy.h>
#include <clashdev/math.h>
#include <clashdev/offline.h>
#include <clashdev/save_codec.h>
#include <clashdev/wave_director.h>
#include "json_helpers.h"

#include <algorithm>
#include <cstring>
#include <nlohmann/json.hpp>

namespace clashdev {
namespace {

uint64_t fnv1a64(const std::string& text) {
    uint64_t h = 14695981039346656037ULL;
    for (const char ch : text) {
        h ^= static_cast<uint64_t>(static_cast<unsigned char>(ch));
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

std::string workerKindForBuilding(const std::string& btype) {
    if (btype == "farm") return "farmer";
    if (btype == "fishing_port") return "fisherman";
    if (btype == "ancient_gold_mine") return "gold_miner";
    return "";
}

std::string buildCategoryForType(const std::string& type, const BuildingDef& def) {
    if (type == "wall") return "walls";
    if (def.hasTag("resource")) return "resource";
    if (def.hasTag("military")) return "military";
    if (def.hasTag("defense")) return "defense";
    return "other";
}

uint8_t buildingStateCode(const std::string& state) {
    if (state == "active") return 0;
    if (state == "constructing") return 1;
    if (state == "upgrading") return 2;
    if (state == "ruined") return 3;
    if (state == "damaged") return 4;
    return 0;
}

void writeU16Le(uint8_t* dst, uint16_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8u) & 0xFFu);
}

void writeU32Le(uint8_t* dst, uint32_t v) {
    dst[0] = static_cast<uint8_t>(v & 0xFFu);
    dst[1] = static_cast<uint8_t>((v >> 8u) & 0xFFu);
    dst[2] = static_cast<uint8_t>((v >> 16u) & 0xFFu);
    dst[3] = static_cast<uint8_t>((v >> 24u) & 0xFFu);
}

void writeI32Le(uint8_t* dst, int32_t v) {
    uint32_t u = 0;
    std::memcpy(&u, &v, sizeof(u));
    writeU32Le(dst, u);
}

void writeRenderRecord(uint8_t* dst,
                       uint32_t id,
                       uint16_t kind,
                       uint16_t typeId,
                       int32_t xMt,
                       int32_t yMt,
                       uint16_t wTiles,
                       uint16_t hTiles,
                       uint16_t hpBp,
                       uint8_t level,
                       uint8_t team,
                       uint8_t state,
                       uint8_t anim,
                       uint16_t flags) {
    writeU32Le(dst + 0, id);
    writeU16Le(dst + 4, kind);
    writeU16Le(dst + 6, typeId);
    writeI32Le(dst + 8, xMt);
    writeI32Le(dst + 12, yMt);
    writeU16Le(dst + 16, wTiles);
    writeU16Le(dst + 18, hTiles);
    writeU16Le(dst + 20, hpBp);
    dst[22] = level;
    dst[23] = team;
    dst[24] = state;
    dst[25] = anim;
    writeU16Le(dst + 26, flags);
    writeU32Le(dst + 28, 0u);
}

std::string hex64(uint64_t v) {
    static constexpr char hex[] = "0123456789abcdef";
    std::string out(16, '0');
    for (int i = 15; i >= 0; --i) {
        out[static_cast<size_t>(i)] = hex[v & 0xFULL];
        v >>= 4u;
    }
    return out;
}

bool parseUint64Strict(const std::string& s, uint64_t& out) {
    if (s.empty()) {
        return false;
    }
    uint64_t val = 0;
    for (char c : s) {
        if (c < '0' || c > '9') {
            return false;
        }
        const uint64_t d = static_cast<uint64_t>(c - '0');
        if (val > (UINT64_MAX - d) / 10ULL) {
            return false;
        }
        val = val * 10ULL + d;
    }
    out = val;
    return true;
}

BattleSetup buildLanBattleSetup(const BaseSnapshot& snap,
                                const GameConfig& config,
                                uint64_t seed,
                                const std::string& battleId,
                                int64_t epochMs,
                                const GameState* attackerState,
                                bool headlessVerify) {
    BattleSetup setup;
    setup.battle_id = battleId;
    setup.mode = BattleMode::LanAttack;
    setup.seed = seed;
    setup.difficulty_tier = 2;  // SPEC §21.6: LAN attack = DifficultyTier 2
    setup.duration_cap_sec = config.constants().battle_duration_sec;
    setup.now_epoch_ms = epochMs;
    setup.town_hall_level = attackerState ? attackerState->town_hall_level : snap.th_level;
    setup.has_terrain_blocks = true;
    setup.defender_player_id = snap.player_id;
    setup.defender_village_name = snap.village_name;
    setup.headless_verify = headlessVerify;

    int32_t bIdx = 1;
    for (const auto& sb : snap.buildings) {
        const BuildingDef* def = config.findBuildingByTypeId(sb.type_id);
        if (!def) continue;
        BattleBuildingInput bi;
        bi.id = "snap_b_" + std::to_string(bIdx++);
        bi.type = def->id;
        bi.level = sb.level;
        bi.grid_x = sb.grid_x;
        bi.grid_y = sb.grid_y;
        bi.max_hp = config.scaledHp(def->id, sb.level);
        bi.current_hp = bi.max_hp;
        setup.defender_buildings.push_back(std::move(bi));
    }

    int32_t uIdx = 1;
    for (const auto& sd : snap.defenders) {
        const UnitDef* udef = config.findUnitByTypeId(sd.type_id);
        if (!udef) continue;
        const int32_t maxHp = std::max<int32_t>(1, config.scaledUnitHp(udef->id, sd.level));
        TroopState ts;
        ts.id = "snap_u_" + std::to_string(uIdx++);
        ts.type = udef->id;
        ts.level = sd.level;
        ts.current_hp = static_cast<int32_t>(
            std::max<int64_t>(1LL, std::min<int64_t>(maxHp, mul_bp(maxHp, sd.hp_bp))));
        ts.state = "stationed";
        setup.defender_troops.push_back(std::move(ts));
    }

    if (snap.has_hero) {
        const int32_t maxHp = std::max<int32_t>(1, config.scaledHeroHp(snap.hero.level));
        setup.include_defender_hero = true;
        setup.defender_hero.id = "snap_hero_01";
        setup.defender_hero.level = snap.hero.level;
        setup.defender_hero.current_hp = static_cast<int32_t>(
            std::max<int64_t>(1LL, std::min<int64_t>(maxHp, mul_bp(maxHp, snap.hero.hp_bp))));
        setup.defender_hero.state = "stationed";
    }

    if (!headlessVerify && attackerState != nullptr) {
        setup.attacker_hero = attackerState->army.hero;
        setup.include_attacker_hero =
            (attackerState->army.hero.state == "stationed" || attackerState->army.hero.state == "away");
        setup.attacker_troops = attackerState->army.troops;
    }

    return setup;
}

void pruneLanAttackLog(std::vector<LanAttackLogEntry>& log, int64_t nowEpochMs) {
    if (nowEpochMs <= 0) {
        return;
    }
    static constexpr int64_t kDayMs = 86400000LL;
    log.erase(
        std::remove_if(log.begin(), log.end(), [&](const LanAttackLogEntry& entry) {
            return nowEpochMs >= entry.epoch_ms && (nowEpochMs - entry.epoch_ms) >= kDayMs;
        }),
        log.end());
}

nlohmann::json costToJson(const ResourceCost& c) {
    return nlohmann::json{
        {"wood", c.wood},
        {"stone", c.stone},
        {"food", c.food},
        {"gold", c.gold}
    };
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
Engine::~Engine() = default;
Engine::Engine(Engine&&) noexcept = default;
Engine& Engine::operator=(Engine&&) noexcept = default;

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
        std::string type;
        int32_t x = 0;
        int32_t y = 0;
        int32_t desired = 1;
        std::string req;
        if (!j.contains("type") || !json_util::tryGetString(j["type"], type) ||
            !j.contains("x") || !json_util::tryGetInt32(j["x"], x) ||
            !j.contains("y") || !json_util::tryGetInt32(j["y"], y) ||
            !json_util::readOptInt32(j, "desired_builders", desired, 1) ||
            !json_util::readOptString(j, "requires_project_id", req, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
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
            int32_t tx = 0;
            int32_t ty = 0;
            if (!t.is_array() || t.size() != 2 ||
                !json_util::tryGetInt32(t[0], tx) ||
                !json_util::tryGetInt32(t[1], ty)) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            tiles.emplace_back(tx, ty);
        }
        int32_t desired = 1;
        std::string req;
        if (!json_util::readOptInt32(j, "desired_builders", desired, 1) ||
            !json_util::readOptString(j, "requires_project_id", req, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::string projId;
        const ErrorCode err = BuilderQueue::placeWallLine(state_, config_, tiles, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "MOVE_BUILDING") {
        std::string id;
        int32_t x = 0;
        int32_t y = 0;
        if (!j.contains("id") || !json_util::tryGetString(j["id"], id) ||
            !j.contains("x") || !json_util::tryGetInt32(j["x"], x) ||
            !j.contains("y") || !json_util::tryGetInt32(j["y"], y)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const ErrorCode err = BuilderQueue::moveBuilding(state_, config_, id, x, y);
        return makeResult(err);
    }

    if (cmd == "UPGRADE_BUILDING") {
        std::string id;
        int32_t desired = 1;
        std::string req;
        if (!j.contains("id") || !json_util::tryGetString(j["id"], id) ||
            !json_util::readOptInt32(j, "desired_builders", desired, 1) ||
            !json_util::readOptString(j, "requires_project_id", req, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::string projId;
        const ErrorCode err = BuilderQueue::upgradeBuilding(state_, config_, id, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "UPGRADE_WALL_BATCH") {
        if (!j.contains("ids") || !j["ids"].is_array()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::vector<std::string> ids;
        for (const auto& el : j["ids"]) {
            std::string s;
            if (!json_util::tryGetString(el, s)) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            ids.push_back(std::move(s));
        }
        int32_t desired = 1;
        std::string req;
        if (!json_util::readOptInt32(j, "desired_builders", desired, 1) ||
            !json_util::readOptString(j, "requires_project_id", req, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::string projId;
        const ErrorCode err = BuilderQueue::upgradeWallBatch(state_, config_, ids, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "REBUILD_GOLD_MINE") {
        int32_t desired = 1;
        std::string req;
        if (!json_util::readOptInt32(j, "desired_builders", desired, 1) ||
            !json_util::readOptString(j, "requires_project_id", req, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::string projId;
        const ErrorCode err = BuilderQueue::rebuildGoldMine(state_, config_, desired, req, &projId);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"project_id", projId}}.dump() : "{}");
    }

    if (cmd == "CANCEL_PROJECT") {
        std::string pid;
        if (!j.contains("project_id") || !json_util::tryGetString(j["project_id"], pid)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::cancel(state_, config_, pid));
    }

    if (cmd == "SET_DESIRED_BUILDERS") {
        std::string pid;
        int32_t n = 0;
        if (!j.contains("project_id") || !json_util::tryGetString(j["project_id"], pid) ||
            !j.contains("n") || !json_util::tryGetInt32(j["n"], n)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::setDesiredBuilders(state_, config_, pid, n));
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
        std::string qid;
        int32_t newIdx = 0;
        if (!j.contains("queue_id") || !json_util::tryGetString(j["queue_id"], qid) ||
            !j.contains("new_index") || !json_util::tryGetInt32(j["new_index"], newIdx)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return makeResult(BuilderQueue::reorderQueue(state_, qid, newIdx));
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
        if (target == "training") {
            int32_t goldSpent = 0;
            const ErrorCode err = Army::finishTrainNow(state_, config_, j["id"].get<std::string>(), &goldSpent);
            return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"gold_spent", goldSpent}}.dump() : "{}");
        }
        if (target == "hero_recovery") {
            int32_t goldSpent = 0;
            const ErrorCode err = Army::finishHeroRecoveryNow(state_, config_, &goldSpent);
            return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"gold_spent", goldSpent}}.dump() : "{}");
        }
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    if (cmd == "TRAIN_UNIT") {
        std::string uType;
        int32_t count = 0;
        if (!j.contains("type") || !json_util::tryGetString(j["type"], uType) ||
            !j.contains("count") || !json_util::tryGetInt32(j["count"], count)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::vector<std::string> qIds;
        const ErrorCode err = Army::train(state_, config_, uType, count, &qIds);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{{"queue_ids", qIds}}.dump() : "{}");
    }

    if (cmd == "CANCEL_TRAIN") {
        if (!j.contains("queue_id") || !j["queue_id"].is_string()) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        ResourceBundle refund;
        const ErrorCode err = Army::cancelTrain(state_, config_, j["queue_id"].get<std::string>(), &refund);
        return makeResult(err);
    }

    if (cmd == "TRAIN_HERO_GOLD") {
        int64_t gold = 0;
        if (!j.contains("gold") || !json_util::tryGetInt64(j["gold"], gold)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        int32_t ups = 0;
        const ErrorCode err = Army::trainHeroGold(state_, config_, gold, &ups);
        return makeResult(err, err == ErrorCode::OK ? nlohmann::json{
            {"level", state_.army.hero.level},
            {"xp", state_.army.hero.xp},
            {"level_ups", ups}
        }.dump() : "{}");
    }

    if (cmd == "CALL_RAID_EARLY") {
        return startRaid(true);
    }

    if (cmd == "START_RAID") {
        return startRaid(false);
    }

    if (cmd == "BATTLE_BEGIN_CAMPAIGN") {
        int32_t levelId = 0;
        int64_t epochMs = state_.meta.last_saved_epoch_ms;
        if (!j.contains("level_id") || !json_util::tryGetInt32(j["level_id"], levelId) ||
            !json_util::readOptInt64(j, "epoch_ms", epochMs, state_.meta.last_saved_epoch_ms)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return startCampaign(levelId, epochMs);
    }

    if (cmd == "BATTLE_BEGIN_LAN") {
        if (!j.contains("snapshot") || !j.contains("seed")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        std::string snapJson;
        if (j["snapshot"].is_string()) {
            snapJson = j["snapshot"].get<std::string>();
        } else if (j["snapshot"].is_object()) {
            snapJson = j["snapshot"].dump();
        } else {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        uint64_t seed = 0;
        std::string seedStr;
        int64_t sSigned = 0;
        if (json_util::tryGetString(j["seed"], seedStr)) {
            if (!parseUint64Strict(seedStr, seed)) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
        } else if (j["seed"].is_number_unsigned()) {
            seed = j["seed"].get<uint64_t>();
        } else if (json_util::tryGetInt64(j["seed"], sSigned)) {
            if (sSigned < 0) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            seed = static_cast<uint64_t>(sSigned);
        } else {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        int64_t epochMs = state_.meta.last_saved_epoch_ms;
        std::string explicitBattleId;
        if (!json_util::readOptInt64(j, "epoch_ms", epochMs, state_.meta.last_saved_epoch_ms) ||
            !json_util::readOptString(j, "battle_id", explicitBattleId, "")) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        return startLanAttack(snapJson, seed, epochMs, explicitBattleId);
    }

    if (cmd == "DEPLOY_UNIT") {
        if (!battle_ || battle_->isEnded() || battle_->setup().mode == BattleMode::Raid) {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        std::string unitId;
        int32_t xMt = 0;
        int32_t yMt = 0;
        if (!j.contains("unit_id") || !json_util::tryGetString(j["unit_id"], unitId) ||
            !j.contains("x_mt") || !json_util::tryGetInt32(j["x_mt"], xMt) ||
            !j.contains("y_mt") || !json_util::tryGetInt32(j["y_mt"], yMt)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        const int32_t mapW = config_.constants().map_w;
        const int32_t mapH = config_.constants().map_h;
        if (xMt < 0 || yMt < 0 || xMt >= mapW * 1000 || yMt >= mapH * 1000) {
            return makeResult(ErrorCode::ERR_BAD_TERRAIN);
        }
        const int32_t tx = xMt / 1000;
        const int32_t ty = yMt / 1000;
        const int32_t edgeDist = std::min(std::min(tx, ty), std::min(mapW - 1 - tx, mapH - 1 - ty));
        if (edgeDist > 1 || (battle_->setup().has_terrain_blocks && !config_.isWalkableTile(tx, ty))) {
            return makeResult(ErrorCode::ERR_BAD_TERRAIN);
        }
        ErrorCode depErr = ErrorCode::OK;
        if (!battle_->canDeployUnit(unitId, &depErr)) {
            return makeResult(depErr);
        }
        int32_t depTypeId = 0;
        int32_t depLevel = 1;
        if (state_.army.hero.id == unitId) {
            state_.army.hero.state = "away";
            depTypeId = config_.hero().type_id;
            depLevel = state_.army.hero.level;
        } else {
            for (auto& t : state_.army.troops) {
                if (t.id == unitId) {
                    t.state = "away";
                    const UnitDef* udef = config_.findUnit(t.type);
                    depTypeId = udef ? udef->type_id : 0;
                    depLevel = t.level;
                    break;
                }
            }
        }
        const int32_t scheduledTick = battle_->tick();
        battle_->command(BattleCommand{
            BattleCommand::Type::DeployUnit, unitId, xMt, yMt, -1});
        return makeResult(ErrorCode::OK, nlohmann::json{
            {"tick", scheduledTick},
            {"unit_id", unitId},
            {"type_id", depTypeId},
            {"level", depLevel},
            {"x_mt", xMt},
            {"y_mt", yMt}
        }.dump());
    }

    if (cmd == "USE_HERO_RALLY") {
        if (!battle_ || battle_->isEnded()) {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        if (!battle_->heroAlive()) {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        if (!battle_->heroRallyReady()) {
            return makeResult(ErrorCode::ERR_COOLDOWN);
        }
        const int32_t rallyTick = battle_->tick();
        battle_->command(BattleCommand{BattleCommand::Type::UseHeroRally, "", 0, 0, -1});
        return makeResult(ErrorCode::OK, nlohmann::json{{"tick", rallyTick}}.dump());
    }

    if (cmd == "RETREAT") {
        if (!battle_ || battle_->isEnded()) {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        battle_->command(BattleCommand{BattleCommand::Type::Retreat, "", 0, 0, -1});
        // Apply retreat command immediately so battleResult() is ready right away
        battle_->step();
        return makeResult(ErrorCode::OK);
    }

    if (cmd == "COMMIT_BATTLE") {
        if (!battle_ || !battle_->isEnded()) {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        if (j.contains("epoch_ms") && j["epoch_ms"].is_number_integer()) {
            const int64_t ep = j["epoch_ms"].get<int64_t>();
            if (ep > 0) {
                battle_->setNowEpochMs(ep);
                if (ep > state_.meta.last_saved_epoch_ms) {
                    state_.meta.last_saved_epoch_ms = ep;
                }
            }
        }
        const std::string resStr = battleResult();
        const BattleResult res = battle_->buildResult(state_, config_);
        if (res.mode == BattleMode::LanAttack) {
            last_lan_battle_ = PendingLanBattle{
                res.battle_id,
                res.defender_player_id,
                res.stars,
                res.now_epoch_ms
            };
        }
        BattleSim::applyResultToGameState(state_, config_, res);
        battle_.reset();
        return makeResult(ErrorCode::OK, resStr);
    }

    if (cmd == "LAN_RESULT_APPLIED") {
        return cmdLanResultApplied(cmdJson);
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
        int32_t step = 0;
        if (!j.contains("step") || !json_util::tryGetInt32(j["step"], step)) {
            return makeResult(ErrorCode::ERR_BAD_PARAMS);
        }
        bool completed = state_.tutorial.completed;
        if (j.contains("completed") && !j["completed"].is_null()) {
            if (!json_util::tryGetBool(j["completed"], completed)) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
        }
        state_.tutorial.step = step;
        state_.tutorial.completed = completed;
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
    if (!json_util::readOptBool(j, "lan_enabled", st.meta.lan_enabled, false)) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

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
    sim_tick_ = 0;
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
        int32_t v = 0;
        if (!json_util::tryGetInt32(val, v) || v < 0 || v > 100) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.sfx_volume = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "music_volume") {
        int32_t v = 0;
        if (!json_util::tryGetInt32(val, v) || v < 0 || v > 100) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.music_volume = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "haptics") {
        bool v = false;
        if (!json_util::tryGetBool(val, v)) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.haptics = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "colorblind") {
        bool v = false;
        if (!json_util::tryGetBool(val, v)) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.settings.colorblind = v;
        return makeResult(ErrorCode::OK);
    }
    if (key == "text_scale") {
        int32_t v = 0;
        if (!json_util::tryGetInt32(val, v)) return makeResult(ErrorCode::ERR_BAD_PARAMS);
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
    if (key == "chief_name") {
        if (!val.is_string()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        std::string s = val.get<std::string>();
        const size_t first = s.find_first_not_of(" \t\r\n");
        const size_t last = s.find_last_not_of(" \t\r\n");
        const std::string trimmed =
            (first == std::string::npos) ? "" : s.substr(first, last - first + 1);
        if (trimmed.size() < 3 || trimmed.size() > 16) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.meta.chief_name = trimmed;
        return makeResult(ErrorCode::OK);
    }
    if (key == "village_name") {
        if (!val.is_string()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        std::string s = val.get<std::string>();
        const size_t first = s.find_first_not_of(" \t\r\n");
        const size_t last = s.find_last_not_of(" \t\r\n");
        const std::string trimmed =
            (first == std::string::npos) ? "" : s.substr(first, last - first + 1);
        if (trimmed.size() < 3 || trimmed.size() > 20) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.meta.village_name = trimmed;
        return makeResult(ErrorCode::OK);
    }
    if (key == "crest_id") {
        if (!val.is_string()) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        const std::string crest = val.get<std::string>();
        if (!config_.hasCrest(crest)) return makeResult(ErrorCode::ERR_BAD_PARAMS);
        state_.meta.crest_id = crest;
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
        ++sim_tick_;

        // Accumulate 1 second at the start of each 1000ms interval so rate boundaries align with OfflineResolver.
        if (second_accum_ms_ == 0) {
            accumulate(state_, config_, 1, 100);
        }

        const auto bEvents = BuilderQueue::tick(state_, config_, stepMs);
        for (const auto& ev : bEvents) {
            events.push_back({{"type", ev.type}, {"id", ev.id}});
        }

        const auto tEvents = Army::tickTraining(state_, config_, stepMs);
        for (const auto& ev : tEvents) {
            events.push_back({{"type", ev.type}, {"id", ev.id}});
        }

        const auto hEvents = Army::tickHealing(state_, config_, stepMs, true);
        for (const auto& ev : hEvents) {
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
                {"is_boss_wave_next", state_.raid_state.is_boss_wave_next},
                {"bds", bds(state_, config_)},
                {"can_call_early",
                 state_.raid_state.state == "countdown" &&
                 state_.raid_state.seconds_until_next_raid <=
                     (config_.constants().raid_interval_sec - config_.constants().call_early_after_sec)},
                {"grace_sec", config_.constants().raid_grace_after_modal_sec}
            }},
            {"army", {
                {"housing_used", Army::housingUsed(state_, config_)},
                {"housing_max", Army::housingMax(state_, config_)},
                {"hero_level", state_.army.hero.level},
                {"hero_state", state_.army.hero.state}
            }},
            {"battle", battle_ ? [&]() {
                const BattleMode m = battle_->setup().mode;
                const char* modeStr = (m == BattleMode::Campaign) ? "campaign"
                                    : (m == BattleMode::LanAttack) ? "lan_attack"
                                                                   : "raid";
                const CampaignLevelDef* clv = (m == BattleMode::Campaign)
                    ? config_.findCampaignLevel(battle_->setup().campaign_level_id)
                    : nullptr;
                const std::string lvName = (m == BattleMode::LanAttack)
                    ? battle_->setup().defender_village_name
                    : (clv ? clv->name : "");
                return nlohmann::json{
                    {"active", true},
                    {"ended", battle_->isEnded()},
                    {"battle_id", battle_->setup().battle_id},
                    {"mode", modeStr},
                    {"level_id", battle_->setup().campaign_level_id},
                    {"level_name", lvName},
                    {"timer_started", battle_->timerStarted()},
                    {"can_deploy", m != BattleMode::Raid && !battle_->isEnded()},
                    {"tick", battle_->tick()},
                    {"time_remaining_sec", battle_->timeRemainingSec()},
                    {"destruction_pct", battle_->destructionPct()},
                    {"stars", battle_->stars()},
                    {"wave_number", battle_->setup().wave_number},
                    {"is_boss_wave", battle_->setup().is_boss_wave},
                    {"hero_alive", battle_->heroAlive()},
                    {"hero_rally_ready", battle_->heroRallyReady()},
                    {"hero_rally_cd_sec", battle_->heroRallyCdSec()}
                };
            }() : nlohmann::json(nullptr)}
        }.dump();
    }

    if (name == "hero") {
        const HeroState& h = state_.army.hero;
        const int32_t maxLv = config_.thLimit(state_.town_hall_level).max_unit_lv;
        const int64_t nextThreshold = (h.level < maxLv)
                                          ? config_.cumulativeXpForLevel(h.level + 1)
                                          : config_.cumulativeXpForLevel(maxLv);
        const int32_t recSec = static_cast<int32_t>(ceil_div(h.recovery_remaining_ms, 1000));
        const int32_t finishGold = (h.state == "recovering" && h.recovery_remaining_ms > 0)
                                       ? Army::heroRecoveryGoldCost(h.recovery_remaining_ms, config_)
                                       : 0;
        return nlohmann::json{
            {"id", h.id},
            {"level", h.level},
            {"max_lv", maxLv},
            {"xp", h.xp},
            {"xp_next_threshold", nextThreshold},
            {"current_hp", h.current_hp},
            {"max_hp", config_.scaledHeroHp(h.level)},
            {"dmg", config_.scaledHeroDmg(h.level)},
            {"state", h.state},
            {"recovery_remaining_ms", h.recovery_remaining_ms},
            {"recovery_remaining_sec", recSec},
            {"recovery_finish_gold", finishGold},
            {"gold_to_xp", config_.hero().gold_to_xp},
            {"can_train_gold", (h.level < maxLv || h.xp < nextThreshold) && (state_.resources.gold_milli >= 1000)}
        }.dump();
    }

    if (name == "army") {
        const int32_t maxLv = config_.thLimit(state_.town_hall_level).max_unit_lv;
        nlohmann::json troopsArr = nlohmann::json::array();
        for (const auto& t : state_.army.troops) {
            const int32_t maxHp = config_.scaledUnitHp(t.type, t.level);
            const int32_t dmg = config_.scaledUnitDmg(t.type, t.level);
            const int64_t nextXp = (t.level < maxLv)
                                       ? config_.cumulativeXpForLevel(t.level + 1)
                                       : config_.cumulativeXpForLevel(maxLv);
            troopsArr.push_back({
                {"id", t.id},
                {"type", t.type},
                {"type_id", config_.findUnit(t.type) ? config_.findUnit(t.type)->type_id : 0},
                {"level", t.level},
                {"xp", t.xp},
                {"xp_next_threshold", nextXp},
                {"current_hp", t.current_hp},
                {"max_hp", maxHp},
                {"dmg", dmg},
                {"state", t.state},
                {"heal_remaining_ms", t.heal_remaining_ms},
                {"heal_remaining_sec", static_cast<int32_t>(ceil_div(t.heal_remaining_ms, 1000))},
                {"heal_blocked", t.heal_blocked}
            });
        }
        return nlohmann::json{
            {"housing_used", Army::housingUsed(state_, config_)},
            {"housing_max", Army::housingMax(state_, config_)},
            {"max_unit_lv", maxLv},
            {"max_barracks_lv", Army::maxBarracksLevel(state_)},
            {"bds", bds(state_, config_)},
            {"hero", nlohmann::json::parse(query("hero", "{}"), nullptr, false)},
            {"troops", troopsArr}
        }.dump();
    }

    if (name == "barracks") {
        const int32_t maxB = Army::maxBarracksLevel(state_);
        const int32_t hUsed = Army::housingUsed(state_, config_);
        const int32_t hMax = Army::housingMax(state_, config_);

        nlohmann::json queuesArr = nlohmann::json::array();
        std::vector<const Building*> bList;
        for (const auto& b : state_.buildings) {
            if (b.type == "barracks" && b.state != "constructing") {
                bList.push_back(&b);
            }
        }
        std::sort(bList.begin(), bList.end(), [](const Building* a, const Building* b) {
            return entityOrderKey(a->id) < entityOrderKey(b->id);
        });
        int32_t totalFreeSlots = 0;
        for (const Building* b : bList) {
            const int32_t cap = config_.constants().barracks_queue_base + b->level;
            nlohmann::json items = nlohmann::json::array();
            const auto qIt = state_.barracks_queues.find(b->id);
            int32_t curSize = 0;
            if (qIt != state_.barracks_queues.end()) {
                curSize = static_cast<int32_t>(qIt->second.size());
                for (size_t i = 0; i < qIt->second.size(); ++i) {
                    const auto& qi = qIt->second[i];
                    items.push_back({
                        {"queue_id", qi.queue_id},
                        {"unit_type", qi.unit_type},
                        {"remaining_ms", qi.remaining_ms},
                        {"display_remaining_sec", static_cast<int32_t>(ceil_div(qi.remaining_ms, 1000))},
                        {"finish_gold", Army::trainGoldCost(qi.remaining_ms, config_)},
                        {"started", i == 0}
                    });
                }
            }
            totalFreeSlots += std::max<int32_t>(0, cap - curSize);
            queuesArr.push_back({
                {"building_id", b->id},
                {"level", b->level},
                {"capacity", cap},
                {"items", items}
            });
        }

        static const char* kUnitOrder[] = {
            "swordsman", "spearman", "archer", "spartan",
            "crossbowman", "light_cavalry", "knight", "heavy_cavalry"
        };
        nlohmann::json catalog = nlohmann::json::array();
        for (const char* uName : kUnitOrder) {
            const UnitDef* u = config_.findUnit(uName);
            if (!u) continue;
            const ResourceBundle costB{u->train_cost.wood, u->train_cost.stone, u->train_cost.food, u->train_cost.gold};
            std::string reason;
            if (maxB < u->unlock_barracks_lv) {
                reason = "ERR_LOCKED";
            } else if (hUsed + u->housing > hMax) {
                reason = "ERR_HOUSING_FULL";
            } else if (totalFreeSlots <= 0) {
                reason = "ERR_QUEUE_FULL";
            } else if (!canAfford(state_.resources, costB)) {
                reason = "ERR_INSUFFICIENT_RESOURCES";
            }
            catalog.push_back({
                {"type", u->id},
                {"type_id", u->type_id},
                {"unlock_barracks_lv", u->unlock_barracks_lv},
                {"unlocked", maxB >= u->unlock_barracks_lv},
                {"housing", u->housing},
                {"cost", costToJson(u->train_cost)},
                {"train_time_sec", u->train_time_sec},
                {"base_hp", u->base_hp},
                {"base_dmg", u->base_dmg},
                {"can_train", reason.empty()},
                {"disabled_reason", reason}
            });
        }
        return nlohmann::json{
            {"housing_used", hUsed},
            {"housing_max", hMax},
            {"max_barracks_lv", maxB},
            {"queues", queuesArr},
            {"catalog", catalog}
        }.dump();
    }

    if (name == "battle_cards") {
        nlohmann::json cards = nlohmann::json::array();
        if (battle_) {
            struct CardBucket {
                std::string type;
                int32_t type_id = 0;
                int32_t level = 1;
                bool is_hero = false;
                int32_t total = 0;
                std::vector<std::string> available_ids;
            };
            std::map<std::pair<std::string, int32_t>, CardBucket> buckets;
            const auto& cardPool = (battle_->setup().mode == BattleMode::LanAttack)
                                       ? battle_->reserveAttackers()
                                       : battle_->units();
            for (const auto& u : cardPool) {
                if (!u.is_player_owned) continue;
                const std::pair<std::string, int32_t> key{u.type, u.level};
                auto& b = buckets[key];
                b.type = u.type;
                b.type_id = u.type_id;
                b.level = u.level;
                b.is_hero = u.is_hero;
                b.total += 1;
                if (!u.deployed) {
                    b.available_ids.push_back(u.source_id);
                }
            }
            auto appendCard = [&](const CardBucket& b) {
                cards.push_back({
                    {"type", b.type},
                    {"type_id", b.type_id},
                    {"level", b.level},
                    {"is_hero", b.is_hero},
                    {"remaining", static_cast<int32_t>(b.available_ids.size())},
                    {"total", b.total},
                    {"unit_ids", b.available_ids}
                });
            };
            for (const auto& kv : buckets) {
                if (kv.second.is_hero) {
                    appendCard(kv.second);
                }
            }
            for (const auto& kv : buckets) {
                if (!kv.second.is_hero) {
                    appendCard(kv.second);
                }
            }
        }
        return nlohmann::json{{"cards", cards}}.dump();
    }

    if (name == "campaign_map") {
        const nlohmann::json args = nlohmann::json::parse(argsJson, nullptr, false);
        int64_t epochMs = state_.meta.last_saved_epoch_ms;
        if (args.is_object() && args.contains("epoch_ms") && args["epoch_ms"].is_number_integer()) {
            const int64_t reqEp = args["epoch_ms"].get<int64_t>();
            if (reqEp > 0) {
                epochMs = reqEp;
            }
        }
        int32_t deployableCount = (state_.army.hero.state == "stationed") ? 1 : 0;
        for (const auto& t : state_.army.troops) {
            if (t.state == "stationed") {
                ++deployableCount;
            }
        }
        int32_t totalStars = 0;
        nlohmann::json levelsArr = nlohmann::json::array();
        for (const auto& lv : config_.campaignLevels()) {
            const std::string key = std::to_string(lv.id);
            const bool unlocked = CampaignRules::isUnlocked(state_, lv.id);
            int32_t stars = 0;
            const auto stIt = state_.campaign_progress.stars_by_level.find(key);
            if (stIt != state_.campaign_progress.stars_by_level.end()) {
                stars = stIt->second;
            }
            totalStars += stars;
            int32_t claimedPct = 0;
            const auto clIt = state_.campaign_progress.loot_claimed_pct_by_level.find(key);
            if (clIt != state_.campaign_progress.loot_claimed_pct_by_level.end()) {
                claimedPct = clIt->second;
            }
            const CampaignLootOutcome preview3 = CampaignRules::lootFor(state_, config_, lv, 3, epochMs);

            std::map<std::pair<std::string, int32_t>, int32_t> defCounts;
            for (const auto& s : lv.structures) {
                if (s.type == "archer_tower" || s.type == "cannon" || s.type == "mortar") {
                    defCounts[{s.type, s.level}] += 1;
                }
            }
            nlohmann::json defArr = nlohmann::json::array();
            for (const auto& kv : defCounts) {
                defArr.push_back({
                    {"type", kv.first.first},
                    {"level", kv.first.second},
                    {"count", kv.second}
                });
            }

            std::map<std::pair<std::string, int32_t>, int32_t> monCounts;
            for (const auto& m : lv.monsters) {
                monCounts[{m.type, m.level}] += 1;
            }
            nlohmann::json monArr = nlohmann::json::array();
            for (const auto& kv : monCounts) {
                monArr.push_back({
                    {"type", kv.first.first},
                    {"level", kv.first.second},
                    {"count", kv.second}
                });
            }

            std::string disabledReason;
            if (!unlocked) {
                disabledReason = "ERR_LOCKED";
            } else if (deployableCount == 0) {
                disabledReason = "ERR_WRONG_STATE";
            }

            levelsArr.push_back({
                {"id", lv.id},
                {"act", lv.act},
                {"name", lv.name},
                {"recommended_th", lv.recommended_th},
                {"difficulty_tier", lv.difficulty_tier},
                {"is_boss", lv.is_boss},
                {"tent", lv.tent},
                {"unlocked", unlocked},
                {"stars", stars},
                {"loot_claimed_pct", claimedPct},
                {"is_replay", preview3.is_replay},
                {"replay_fatigue_bp", preview3.fatigue_bp},
                {"first_clear_loot", costToJson(lv.first_clear_loot)},
                {"preview_loot_3star", {
                    {"wood", preview3.loot.wood},
                    {"stone", preview3.loot.stone},
                    {"food", preview3.loot.food},
                    {"gold", preview3.loot.gold}
                }},
                {"wall_level", lv.walls.level},
                {"wall_count", static_cast<int32_t>(lv.walls.tiles.size())},
                {"defenses", defArr},
                {"monsters", monArr},
                {"can_battle", disabledReason.empty()},
                {"disabled_reason", disabledReason}
            });
        }
        return nlohmann::json{
            {"highest_unlocked_level", state_.campaign_progress.highest_unlocked_level},
            {"total_stars", totalStars},
            {"max_stars", static_cast<int32_t>(config_.campaignLevels().size()) * 3},
            {"player_th_level", state_.town_hall_level},
            {"deployable_count", deployableCount},
            {"levels", levelsArr}
        }.dump();
    }

    if (name == "buildings") {
        nlohmann::json arr = nlohmann::json::array();
        for (const auto& b : state_.buildings) {
            const BuildingDef* def = config_.findBuilding(b.type);
            arr.push_back({
                {"id", b.id},
                {"type", b.type},
                {"type_id", def ? def->type_id : 0},
                {"w", def ? def->width : 1},
                {"h", def ? def->height : 1},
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

    if (name == "build_menu") {
        static const char* kMenuOrder[] = {
            "farm", "fishing_port", "woodcutter", "miner",
            "barracks", "archer_tower", "cannon", "mortar",
            "wall", "builder_hut"
        };
        const TownHallLimit& lim = config_.thLimit(state_.town_hall_level);
        int32_t idleBuilders = 0;
        for (const auto& b : state_.builders) {
            if (b.assigned_project_id.empty()) {
                ++idleBuilders;
            }
        }
        const bool queueFull = (idleBuilders == 0) &&
                               (static_cast<int32_t>(state_.upgrade_queue.size()) >= lim.queue_slots);

        nlohmann::json items = nlohmann::json::array();
        for (const char* btype : kMenuOrder) {
            const BuildingDef* def = config_.findBuilding(btype);
            if (!def) continue;
            int32_t used = 0;
            for (const auto& b : state_.buildings) {
                if (b.type == btype) ++used;
            }
            const int32_t cap = lim.capFor(btype);
            const ResourceCost rc = (std::string(btype) == "builder_hut")
                                        ? config_.builderHutCost(used + 1)
                                        : config_.scaledCost(btype, 1);
            const int32_t timeSec = (std::string(btype) == "builder_hut")
                                        ? config_.builderHutTimeSec(used + 1)
                                        : config_.scaledBuildTimeSec(btype, 1);
            const ResourceBundle bundle{rc.wood, rc.stone, rc.food, rc.gold};
            const bool affordable = canAfford(state_.resources, bundle);
            const bool overCap = state_.over_cap_types.count(btype) > 0 && state_.over_cap_types.at(btype);

            std::string disabledReason;
            if (used >= cap) {
                disabledReason = "ERR_LIMIT";
            } else if (queueFull) {
                disabledReason = "ERR_QUEUE_FULL";
            } else if (!affordable) {
                disabledReason = "ERR_INSUFFICIENT_RESOURCES";
            }

            items.push_back({
                {"type", def->id},
                {"type_id", def->type_id},
                {"category", buildCategoryForType(def->id, *def)},
                {"w", def->width},
                {"h", def->height},
                {"used", used},
                {"limit", cap},
                {"over_cap", overCap},
                {"cost", costToJson(rc)},
                {"build_time_sec", timeSec},
                {"enabled", disabledReason.empty()},
                {"disabled_reason", disabledReason}
            });
        }

        nlohmann::json out = {{"items", items}};
        const nlohmann::json args = nlohmann::json::parse(argsJson, nullptr, false);
        if (args.is_object() && args.contains("check_type") && args.contains("x") && args.contains("y")) {
            std::string checkType;
            int32_t x = 0;
            int32_t y = 0;
            std::string ignoreId;
            if (json_util::tryGetString(args["check_type"], checkType) &&
                json_util::tryGetInt32(args["x"], x) &&
                json_util::tryGetInt32(args["y"], y) &&
                json_util::readOptString(args, "ignore_id", ignoreId, "")) {
                const ErrorCode valErr = BuilderQueue::validatePlacement(state_, config_, checkType, x, y, ignoreId);
                out["placement_check"] = {
                    {"valid", valErr == ErrorCode::OK},
                    {"code", errorCodeToString(valErr)}
                };
            }
        }
        return out.dump();
    }

    if (name == "building_info") {
        const nlohmann::json args = nlohmann::json::parse(argsJson, nullptr, false);
        const Building* target = nullptr;
        if (args.is_object()) {
            std::string bid;
            int32_t tx = 0;
            int32_t ty = 0;
            if (args.contains("id") && json_util::tryGetString(args["id"], bid)) {
                target = state_.findBuilding(bid);
            } else if (args.contains("x") && args.contains("y") &&
                       json_util::tryGetInt32(args["x"], tx) &&
                       json_util::tryGetInt32(args["y"], ty)) {
                for (const auto& b : state_.buildings) {
                    const BuildingDef* def = config_.findBuilding(b.type);
                    const int32_t w = def ? def->width : 1;
                    const int32_t h = def ? def->height : 1;
                    if (tx >= b.grid_x && tx < b.grid_x + w && ty >= b.grid_y && ty < b.grid_y + h) {
                        target = &b;
                        break;
                    }
                }
            }
        }
        if (!target) {
            return nlohmann::json{{"found", false}}.dump();
        }
        const BuildingDef* def = config_.findBuilding(target->type);
        const int32_t maxHp = (target->level > 0) ? config_.scaledHp(target->type, target->level)
                                                  : (def ? def->base_hp : 0);
        const int32_t hp = (target->state == "ruined") ? 0 : maxHp;
        const int64_t rateMilli = buildingRatePerHourMilli(state_, config_, *target);

        const ActiveProject* activeProj = nullptr;
        for (const auto& p : state_.active_projects) {
            if (p.building_id == target->id ||
                std::find(p.building_ids.begin(), p.building_ids.end(), target->id) != p.building_ids.end()) {
                activeProj = &p;
                break;
            }
        }

        bool queuedUpgrade = false;
        for (const auto& q : state_.upgrade_queue) {
            if (q.building_id == target->id ||
                std::find(q.building_ids.begin(), q.building_ids.end(), target->id) != q.building_ids.end()) {
                queuedUpgrade = true;
                break;
            }
        }

        // Compute upgrade eligibility strictly in C++
        bool canUpgrade = false;
        std::string upgradeErr = "ERR_MAX_LEVEL";
        ResourceCost upCost;
        int32_t upTimeSec = 0;
        if (def && def->has_levels && target->state != "ruined") {
            const int32_t nextLv = target->level + 1;
            const int32_t maxTh = config_.maxTownHallLevel();
            const int32_t cap = (target->type == "town_hall")
                                    ? maxTh
                                    : ((target->type == "ancient_gold_mine")
                                           ? config_.thLimit(state_.town_hall_level).gold_mine_cap
                                           : state_.town_hall_level);
            upCost = config_.scaledCost(target->type, nextLv);
            upTimeSec = config_.scaledBuildTimeSec(target->type, nextLv);
            const ResourceBundle upBundle{upCost.wood, upCost.stone, upCost.food, upCost.gold};
            int32_t idleB = 0;
            for (const auto& b : state_.builders) {
                if (b.assigned_project_id.empty()) ++idleB;
            }
            const bool queueFull = (idleB == 0) &&
                                   (static_cast<int32_t>(state_.upgrade_queue.size()) >=
                                    config_.thLimit(state_.town_hall_level).queue_slots);
            if (nextLv > maxTh) {
                upgradeErr = "ERR_MAX_LEVEL";
            } else if (target->state != "active" || queuedUpgrade) {
                upgradeErr = (target->type == "town_hall") ? "ERR_TH_BUSY" : "ERR_BUSY";
            } else if (nextLv > cap) {
                upgradeErr = "ERR_TH_REQUIRED";
            } else if (queueFull) {
                upgradeErr = "ERR_QUEUE_FULL";
            } else if (!canAfford(state_.resources, upBundle)) {
                upgradeErr = "ERR_INSUFFICIENT_RESOURCES";
            } else {
                canUpgrade = true;
                upgradeErr = "OK";
            }
        }

        bool canRebuild = false;
        std::string rebuildErr = "ERR_WRONG_STATE";
        ResourceCost rebCost;
        int32_t rebTimeSec = 0;
        if (target->type == "ancient_gold_mine" && def && def->has_rebuild && target->state == "ruined") {
            rebCost = def->rebuild_cost;
            rebTimeSec = def->rebuild_time_sec;
            const ResourceBundle rb{rebCost.wood, rebCost.stone, rebCost.food, rebCost.gold};
            if (config_.thLimit(state_.town_hall_level).gold_mine_cap < 1) {
                rebuildErr = "ERR_TH_REQUIRED";
            } else if (!canAfford(state_.resources, rb)) {
                rebuildErr = "ERR_INSUFFICIENT_RESOURCES";
            } else {
                canRebuild = true;
                rebuildErr = "OK";
            }
        }

        const std::string wKind = workerKindForBuilding(target->type);
        const int32_t wSlots = (target->state != "active")
                                   ? 0
                                   : ((target->type == "farm" || target->type == "fishing_port")
                                          ? 1
                                          : (target->type == "ancient_gold_mine" ? target->level : 0));
        ResourceCost hireCost;
        if (!wKind.empty()) {
            const auto it = config_.constants().worker_hire_cost.find(wKind);
            if (it != config_.constants().worker_hire_cost.end()) {
                hireCost = it->second;
            }
        }
        const ResourceBundle hireBundle{hireCost.wood, hireCost.stone, hireCost.food, hireCost.gold};
        const bool canHire = !wKind.empty() &&
                             target->state == "active" &&
                             static_cast<int32_t>(target->assigned_worker_ids.size()) < wSlots &&
                             canAfford(state_.resources, hireBundle);

        nlohmann::json assignedWorkers = nlohmann::json::array();
        for (const auto& wid : target->assigned_worker_ids) {
            const Worker* w = state_.findWorker(wid);
            if (!w) continue;
            const int32_t nextWLv = w->level + 1;
            const int64_t wUpFood = config_.workerUpgradeFood(nextWLv);
            const int32_t wUpSec = config_.workerUpgradeTimeSec(nextWLv);
            const ResourceBundle wBundle{0, 0, wUpFood, 0};
            std::string wErr = "OK";
            bool wCanUp = false;
            if (w->upgrade_remaining_ms > 0) {
                wErr = "ERR_BUSY";
            } else if (nextWLv > state_.town_hall_level) {
                wErr = "ERR_TH_REQUIRED";
            } else if (!canAfford(state_.resources, wBundle)) {
                wErr = "ERR_INSUFFICIENT_RESOURCES";
            } else {
                wCanUp = true;
            }
            assignedWorkers.push_back({
                {"id", w->id},
                {"type", w->type},
                {"level", w->level},
                {"upgrade_remaining_ms", w->upgrade_remaining_ms},
                {"can_upgrade", wCanUp},
                {"upgrade_error", wErr},
                {"upgrade_food", wUpFood},
                {"upgrade_time_sec", wUpSec}
            });
        }

        nlohmann::json availableWorkers = nlohmann::json::array();
        if (!wKind.empty()) {
            for (const auto& w : state_.workers) {
                if (w.type == wKind && w.assigned_building_id != target->id) {
                    availableWorkers.push_back({
                        {"id", w.id},
                        {"type", w.type},
                        {"level", w.level},
                        {"assigned_building_id", w.assigned_building_id}
                    });
                }
            }
        }

        int32_t idleBuilders = 0;
        for (const auto& b : state_.builders) {
            if (b.assigned_project_id.empty()) ++idleBuilders;
        }

        nlohmann::json projJson = nullptr;
        if (activeProj) {
            const int32_t dispSec = BuilderQueue::displayRemainingSec(*activeProj, state_, config_);
            const int64_t finishGold = std::max<int64_t>(
                config_.constants().instant_finish_min_gold,
                ceil_div(dispSec, config_.constants().instant_finish_build_sec_per_gold));
            projJson = {
                {"project_id", activeProj->project_id},
                {"action", activeProj->action},
                {"target_level", activeProj->target_level},
                {"display_remaining_sec", dispSec},
                {"finish_gold", finishGold},
                {"assigned_builder_ids", activeProj->assigned_builder_ids},
                {"desired_builders", activeProj->desired_builders},
                {"paused", activeProj->paused},
                {"can_add_builder", idleBuilders > 0}
            };
        }

        return nlohmann::json{
            {"found", true},
            {"id", target->id},
            {"type", target->type},
            {"type_id", def ? def->type_id : 0},
            {"w", def ? def->width : 1},
            {"h", def ? def->height : 1},
            {"level", target->level},
            {"grid_x", target->grid_x},
            {"grid_y", target->grid_y},
            {"state", target->state},
            {"hp", hp},
            {"max_hp", maxHp},
            {"rate_per_hour_milli", rateMilli},
            {"can_move", target->state != "constructing" && target->state != "upgrading" && target->type != "ancient_gold_mine"},
            {"can_upgrade", canUpgrade},
            {"upgrade_error", upgradeErr},
            {"upgrade_cost", costToJson(upCost)},
            {"upgrade_time_sec", upTimeSec},
            {"can_rebuild", canRebuild},
            {"rebuild_error", rebuildErr},
            {"rebuild_cost", costToJson(rebCost)},
            {"rebuild_time_sec", rebTimeSec},
            {"active_project", projJson},
            {"worker_kind", wKind},
            {"worker_slots", wSlots},
            {"can_hire_worker", canHire},
            {"hire_cost", costToJson(hireCost)},
            {"assigned_workers", assignedWorkers},
            {"available_workers", availableWorkers}
        }.dump();
    }

    if (name == "queue") {
        nlohmann::json active = nlohmann::json::array();
        const auto& speedTable = config_.tables().builder_speed_bp;
        for (const auto& p : state_.active_projects) {
            const int32_t dispSec = BuilderQueue::displayRemainingSec(p, state_, config_);
            const int64_t finishGold = std::max<int64_t>(
                config_.constants().instant_finish_min_gold,
                ceil_div(dispSec, config_.constants().instant_finish_build_sec_per_gold));
            const size_t k = p.assigned_builder_ids.size();
            const int32_t speedBp = (k > 0 && k <= speedTable.size()) ? speedTable[k - 1] : 10000;
            nlohmann::json pj = {
                {"project_id", p.project_id},
                {"building_id", p.building_id},
                {"building_type", p.building_type},
                {"action", p.action},
                {"target_level", p.target_level},
                {"work_remaining_ms", p.work_remaining_ms},
                {"display_remaining_sec", dispSec},
                {"finish_gold", finishGold},
                {"speed_bp", speedBp},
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
                {"reserved_cost", {
                    {"wood", q.reserved_cost.wood},
                    {"stone", q.reserved_cost.stone},
                    {"food", q.reserved_cost.food},
                    {"gold", q.reserved_cost.gold}
                }},
                {"work_total_ms", q.work_total_ms}
            };
            if (!q.building_ids.empty()) {
                qj["building_ids"] = q.building_ids;
            }
            waiting.push_back(qj);
        }
        nlohmann::json buildersArr = nlohmann::json::array();
        nlohmann::json idleIds = nlohmann::json::array();
        for (const auto& b : state_.builders) {
            buildersArr.push_back({
                {"id", b.id},
                {"type", b.type},
                {"assigned_project_id", b.assigned_project_id.empty() ? nlohmann::json(nullptr)
                                                                      : nlohmann::json(b.assigned_project_id)}
            });
            if (b.assigned_project_id.empty()) {
                idleIds.push_back(b.id);
            }
        }
        return nlohmann::json{
            {"waiting_count", static_cast<int32_t>(state_.upgrade_queue.size())},
            {"queue_capacity", config_.thLimit(state_.town_hall_level).queue_slots},
            {"builders_total", static_cast<int32_t>(state_.builders.size())},
            {"builders", buildersArr},
            {"idle_builder_ids", idleIds},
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

    if (name == "lan_snapshot_meta") {
        const nlohmann::json args = nlohmann::json::parse(argsJson, nullptr, false);
        if (args.is_object() && args.contains("validate_snapshot")) {
            std::string snapRaw;
            if (args["validate_snapshot"].is_string()) {
                snapRaw = args["validate_snapshot"].get<std::string>();
            } else if (args["validate_snapshot"].is_object()) {
                snapRaw = args["validate_snapshot"].dump();
            } else {
                return nlohmann::json{{"valid", false}, {"code", "ERR_SNAPSHOT_INVALID"}}.dump();
            }
            BaseSnapshot snap;
            std::string err;
            if (!Snapshot::fromJson(snapRaw, snap, &err) || !Snapshot::validate(snap, config_, &err)) {
                return nlohmann::json{
                    {"valid", false},
                    {"code", "ERR_SNAPSHOT_INVALID"},
                    {"error", err}
                }.dump();
            }
            const BattleSetup visitSetup = buildLanBattleSetup(snap, config_, 0ULL, "visit", 0LL, nullptr, false);
            const size_t defCount = (visitSetup.include_defender_hero ? 1u : 0u) + visitSetup.defender_troops.size();
            const std::vector<Tile> tiles = BattleSim::computeHomeTiles(config_, visitSetup.defender_buildings, defCount);

            nlohmann::json bArr = nlohmann::json::array();
            int32_t bId = 1;
            for (const auto& bi : visitSetup.defender_buildings) {
                const BuildingDef* def = config_.findBuilding(bi.type);
                bArr.push_back({
                    {"id", bId++},
                    {"type", bi.type},
                    {"type_id", def ? def->type_id : 0},
                    {"w", def ? def->width : 1},
                    {"h", def ? def->height : 1},
                    {"level", bi.level},
                    {"grid_x", bi.grid_x},
                    {"grid_y", bi.grid_y}
                });
            }

            size_t tIdx = 0;
            nlohmann::json heroJson = nullptr;
            int32_t uId = 1001;
            if (visitSetup.include_defender_hero && tIdx < tiles.size()) {
                const Tile& ht = tiles[tIdx++];
                heroJson = {
                    {"id", uId++},
                    {"type_id", config_.hero().type_id},
                    {"level", snap.hero.level},
                    {"hp_bp", snap.hero.hp_bp},
                    {"x_mt", ht.x * 1000 + 500},
                    {"y_mt", ht.y * 1000 + 500}
                };
            }
            nlohmann::json dArr = nlohmann::json::array();
            for (size_t i = 0; i < snap.defenders.size(); ++i) {
                const auto& d = snap.defenders[i];
                const Tile ht = (tIdx < tiles.size()) ? tiles[tIdx++] : Tile{18, 15};
                dArr.push_back({
                    {"id", uId++},
                    {"type_id", d.type_id},
                    {"level", d.level},
                    {"hp_bp", d.hp_bp},
                    {"x_mt", ht.x * 1000 + 500},
                    {"y_mt", ht.y * 1000 + 500}
                });
            }

            return nlohmann::json{
                {"valid", true},
                {"code", "OK"},
                {"player_id", snap.player_id},
                {"chief_name", snap.chief_name},
                {"village_name", snap.village_name},
                {"crest_id", snap.crest_id},
                {"th_level", snap.th_level},
                {"bds", snap.bds},
                {"buildings", bArr},
                {"defenders", dArr},
                {"hero", heroJson}
            }.dump();
        }

        const int64_t nowEpoch =
            (args.is_object() && args.contains("epoch_ms") && args["epoch_ms"].is_number_integer())
                ? args["epoch_ms"].get<int64_t>()
                : state_.meta.last_saved_epoch_ms;
        static constexpr int64_t kDayMs = 86400000LL;
        const int64_t cooldownMs = static_cast<int64_t>(config_.constants().lan.peer_cooldown_sec) * 1000LL;

        int32_t chests24h = 0;
        nlohmann::json cooldowns = nlohmann::json::object();
        for (const auto& entry : state_.lan.attack_log) {
            if (nowEpoch <= 0 || (nowEpoch >= entry.epoch_ms && (nowEpoch - entry.epoch_ms) < kDayMs)) {
                ++chests24h;
            }
            if (nowEpoch <= 0 || (nowEpoch >= entry.epoch_ms && (nowEpoch - entry.epoch_ms) < cooldownMs)) {
                const int64_t until = entry.epoch_ms + cooldownMs;
                if (!cooldowns.contains(entry.player_id) || until > cooldowns[entry.player_id].get<int64_t>()) {
                    cooldowns[entry.player_id] = until;
                }
            }
        }

        int32_t deployableCount = (state_.army.hero.state == "stationed") ? 1 : 0;
        for (const auto& t : state_.army.troops) {
            if (t.state == "stationed") {
                ++deployableCount;
            }
        }

        const std::string cfgHash = config_.sha256Hex();
        return nlohmann::json{
            {"player_id", state_.meta.player_id},
            {"chief_name", state_.meta.chief_name},
            {"village_name", state_.meta.village_name},
            {"crest_id", state_.meta.crest_id},
            {"th_level", state_.town_hall_level},
            {"bds_score", bds(state_, config_)},
            {"shield_until_epoch", state_.lan.shield_until_epoch_ms},
            {"lan_enabled", state_.meta.lan_enabled},
            {"proto_ver", 1},
            {"engine_ver", engineVersion()},
            {"schema_ver", config_.schemaVersion()},
            {"cfg_hash", cfgHash},
            {"cfg_hash8", cfgHash.substr(0, 8)},
            {"chests_claimed_24h", chests24h},
            {"chest_daily_cap", config_.constants().lan.chest_daily_cap},
            {"deployable_count", deployableCount},
            {"peer_cooldowns", cooldowns}
        }.dump();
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
    sim_tick_ = 0;
    battle_.reset();
    BuilderQueue::recomputeOverCap(state_, config_);
    return 0;
}

Engine::Result Engine::startRaid(bool callEarly) {
    if (battle_) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    if (callEarly) {
        if (state_.raid_state.state != "countdown") {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
        const int32_t maxRemaining = config_.constants().raid_interval_sec - config_.constants().call_early_after_sec;
        if (state_.raid_state.seconds_until_next_raid > maxRemaining) {
            return makeResult(ErrorCode::ERR_COOLDOWN);
        }
    } else {
        if (state_.raid_state.state != "ready") {
            return makeResult(ErrorCode::ERR_WRONG_STATE);
        }
    }

    const int32_t waveNum = state_.raid_state.wave_number;
    const WaveSpec wave = makeWave(state_, config_, waveNum);

    uint64_t pLow = fnv1a64(state_.meta.player_id);
    const uint64_t raidSeed = hash64(pLow ^ static_cast<uint64_t>(waveNum));

    BattleSetup setup;
    setup.battle_id = makeDeterministicUuidV4(hash64(raidSeed ^ static_cast<uint64_t>(sim_tick_)));
    setup.mode = BattleMode::Raid;
    setup.seed = raidSeed;
    setup.difficulty_tier = wave.is_boss_wave ? 2 : 1;
    setup.duration_cap_sec = config_.constants().raid_duration_cap_sec;
    setup.wave_number = waveNum;
    setup.is_boss_wave = wave.is_boss_wave;
    setup.call_early = callEarly;
    setup.town_hall_level = state_.town_hall_level;
    setup.has_terrain_blocks = true;

    for (const auto& b : state_.buildings) {
        if (b.state == "ruined") continue;
        BattleBuildingInput bi;
        bi.id = b.id;
        bi.type = b.type;
        bi.level = std::max<int32_t>(1, b.level);
        bi.grid_x = b.grid_x;
        bi.grid_y = b.grid_y;
        bi.max_hp = config_.scaledHp(b.type, bi.level);
        bi.current_hp = bi.max_hp;
        setup.defender_buildings.push_back(bi);
    }

    setup.defender_hero = state_.army.hero;
    setup.include_defender_hero = (state_.army.hero.state == "stationed");
    setup.defender_troops = state_.army.troops;

    // Spawn order per SPEC §22.3: boss(es), orc_brute, dire_wolf, goblin_raider, goblin_slinger
    static const char* kSpawnOrder[] = {
        "siege_troll", "armored_siege_troll", "flame_siege_troll",
        "orc_brute", "dire_wolf", "goblin_raider", "goblin_slinger"
    };
    Rng spawnRng{raidSeed};
    const int32_t intervalTicks = std::max<int32_t>(1, config_.constants().wave_spawn_interval_ticks);
    int32_t monsterIdx = 0;

    for (const char* mType : kSpawnOrder) {
        for (const auto& g : wave.groups) {
            if (g.monster_type != mType) continue;
            for (int32_t c = 0; c < g.count; ++c) {
                Tile spawnTile{20, 0};
                if (!wave.spawn_window.empty()) {
                    const size_t wLen = wave.spawn_window.size();
                    const size_t tIdx = (static_cast<size_t>(monsterIdx) + spawnRng.range(3)) % wLen;
                    spawnTile = wave.spawn_window[tIdx];
                }
                BattleMonsterSpawn ms;
                ms.id = "m_" + std::to_string(monsterIdx + 1);
                ms.type = g.monster_type;
                ms.level = g.level;
                ms.x_mt = spawnTile.x * 1000 + 500;
                ms.y_mt = spawnTile.y * 1000 + 500;
                ms.spawn_tick = monsterIdx * intervalTicks;
                ms.is_garrison = false;
                setup.monster_spawns.push_back(ms);
                ++monsterIdx;
            }
        }
    }

    battle_ = std::make_unique<BattleSim>(BattleSim::create(config_, setup));
    state_.raid_state.state = "active";

    return makeResult(ErrorCode::OK, nlohmann::json{
        {"battle_id", setup.battle_id},
        {"wave_number", waveNum},
        {"is_boss_wave", wave.is_boss_wave},
        {"seed", std::to_string(raidSeed)},
        {"spawn_edge", std::string(1, wave.spawn_edge)}
    }.dump());
}

Engine::Result Engine::startCampaign(int32_t levelId, int64_t epochMs) {
    if (battle_) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    const CampaignLevelDef* lv = config_.findCampaignLevel(levelId);
    if (!lv) {
        return makeResult(ErrorCode::ERR_NOT_FOUND);
    }
    if (!CampaignRules::isUnlocked(state_, levelId)) {
        return makeResult(ErrorCode::ERR_LOCKED);
    }
    int32_t deployable = (state_.army.hero.state == "stationed" || state_.army.hero.state == "away") ? 1 : 0;
    for (const auto& t : state_.army.troops) {
        if (t.state == "stationed" || t.state == "away") {
            ++deployable;
        }
    }
    if (deployable == 0) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }

    const int64_t effectiveEpoch = (epochMs > 0) ? epochMs : state_.meta.last_saved_epoch_ms;
    if (effectiveEpoch > state_.meta.last_saved_epoch_ms) {
        state_.meta.last_saved_epoch_ms = effectiveEpoch;
    }

    const std::string key = std::to_string(levelId);
    uint64_t replayCount = 0;
    const auto repIt = state_.campaign_progress.replay_epochs_ms_by_level.find(key);
    if (repIt != state_.campaign_progress.replay_epochs_ms_by_level.end()) {
        replayCount = static_cast<uint64_t>(repIt->second.size());
    }
    const uint64_t pLow = fnv1a64(state_.meta.player_id);
    const uint64_t seed = hash64(pLow ^ (static_cast<uint64_t>(levelId) * 0x9e3779b97f4a7c15ULL) ^ replayCount);

    BattleSetup setup;
    setup.battle_id = makeDeterministicUuidV4(hash64(seed ^ static_cast<uint64_t>(sim_tick_)));
    setup.mode = BattleMode::Campaign;
    setup.seed = seed;
    setup.campaign_level_id = levelId;
    setup.now_epoch_ms = effectiveEpoch;
    setup.difficulty_tier = lv->difficulty_tier;
    setup.duration_cap_sec = config_.constants().battle_duration_sec;
    setup.wave_number = levelId;
    setup.is_boss_wave = lv->is_boss;
    setup.town_hall_level = state_.town_hall_level;
    setup.has_terrain_blocks = false;

    int32_t sIdx = 1;
    for (const auto& s : lv->structures) {
        BattleBuildingInput bi;
        bi.id = "c_bld_" + std::to_string(sIdx++);
        bi.type = s.type;
        bi.level = std::max<int32_t>(1, s.level);
        bi.grid_x = s.x;
        bi.grid_y = s.y;
        bi.max_hp = config_.scaledHp(s.type, bi.level);
        bi.current_hp = bi.max_hp;
        setup.defender_buildings.push_back(bi);
    }
    int32_t wIdx = 1;
    for (const auto& wt : lv->walls.tiles) {
        BattleBuildingInput bi;
        bi.id = "c_wall_" + std::to_string(wIdx++);
        bi.type = "wall";
        bi.level = std::max<int32_t>(1, lv->walls.level);
        bi.grid_x = wt.first;
        bi.grid_y = wt.second;
        bi.max_hp = config_.scaledHp("wall", bi.level);
        bi.current_hp = bi.max_hp;
        setup.defender_buildings.push_back(bi);
    }

    int32_t mIdx = 1;
    for (const auto& m : lv->monsters) {
        BattleMonsterSpawn ms;
        ms.id = "c_mon_" + std::to_string(mIdx++);
        ms.type = m.type;
        ms.level = std::max<int32_t>(1, m.level);
        ms.x_mt = m.x * 1000 + 500;
        ms.y_mt = m.y * 1000 + 500;
        ms.spawn_tick = 0;
        ms.is_garrison = true;
        setup.monster_spawns.push_back(ms);
    }

    setup.attacker_hero = state_.army.hero;
    setup.include_attacker_hero =
        (state_.army.hero.state == "stationed" || state_.army.hero.state == "away");
    setup.attacker_troops = state_.army.troops;

    battle_ = std::make_unique<BattleSim>(BattleSim::create(config_, setup));

    return makeResult(ErrorCode::OK, nlohmann::json{
        {"battle_id", setup.battle_id},
        {"level_id", lv->id},
        {"level_name", lv->name},
        {"act", lv->act},
        {"is_boss", lv->is_boss},
        {"seed", std::to_string(seed)}
    }.dump());
}

Engine::Result Engine::startLanAttack(const std::string& snapshotJson,
                                      uint64_t seed,
                                      int64_t epochMs,
                                      const std::string& explicitBattleId) {
    if (battle_) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }
    BaseSnapshot snap;
    std::string err;
    if (!Snapshot::fromJson(snapshotJson, snap, &err) || !Snapshot::validate(snap, config_, &err)) {
        return makeResult(ErrorCode::ERR_SNAPSHOT_INVALID);
    }

    const int64_t effectiveEpoch = (epochMs > 0) ? epochMs : state_.meta.last_saved_epoch_ms;
    if (effectiveEpoch > state_.meta.last_saved_epoch_ms) {
        state_.meta.last_saved_epoch_ms = effectiveEpoch;
    }

    pruneLanAttackLog(state_.lan.attack_log, effectiveEpoch);
    const int64_t cooldownMs = static_cast<int64_t>(config_.constants().lan.peer_cooldown_sec) * 1000LL;
    for (const auto& entry : state_.lan.attack_log) {
        if (entry.player_id == snap.player_id &&
            effectiveEpoch >= entry.epoch_ms &&
            (effectiveEpoch - entry.epoch_ms) < cooldownMs) {
            return makeResult(ErrorCode::ERR_COOLDOWN);
        }
    }

    int32_t deployable = (state_.army.hero.state == "stationed" || state_.army.hero.state == "away") ? 1 : 0;
    for (const auto& t : state_.army.troops) {
        if (t.state == "stationed" || t.state == "away") {
            ++deployable;
        }
    }
    if (deployable == 0) {
        return makeResult(ErrorCode::ERR_WRONG_STATE);
    }

    const std::string battleId = !explicitBattleId.empty()
        ? explicitBattleId
        : makeDeterministicUuidV4(hash64(seed ^ static_cast<uint64_t>(sim_tick_) ^ fnv1a64(snap.player_id)));
    const BattleSetup setup = buildLanBattleSetup(
        snap, config_, seed, battleId, effectiveEpoch, &state_, false);
    battle_ = std::make_unique<BattleSim>(BattleSim::create(config_, setup));

    return makeResult(ErrorCode::OK, nlohmann::json{
        {"battle_id", battleId},
        {"seed", std::to_string(seed)},
        {"defender_id", snap.player_id},
        {"defender_village_name", snap.village_name},
        {"th_level", snap.th_level},
        {"bds", snap.bds}
    }.dump());
}

Engine::Result Engine::cmdLanResultApplied(const std::string& cmdJson) {
    const nlohmann::json j = nlohmann::json::parse(cmdJson, nullptr, false);
    bool accepted = false;
    std::string battleId;
    std::string role;
    if (!j.is_object() ||
        !j.contains("accepted") || !json_util::tryGetBool(j["accepted"], accepted) ||
        !j.contains("battle_id") || !json_util::tryGetString(j["battle_id"], battleId) ||
        !json_util::readOptString(j, "role", role, "attacker")) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    if (role == "defender") {
        if (accepted && j.contains("shield_until_epoch_ms") && !j["shield_until_epoch_ms"].is_null()) {
            int64_t shieldUntil = 0;
            if (!json_util::tryGetInt64(j["shield_until_epoch_ms"], shieldUntil)) {
                return makeResult(ErrorCode::ERR_BAD_PARAMS);
            }
            if (shieldUntil > state_.lan.shield_until_epoch_ms) {
                state_.lan.shield_until_epoch_ms = shieldUntil;
            }
        }
        return makeResult(ErrorCode::OK, nlohmann::json{
            {"accepted", accepted},
            {"shield_until_epoch_ms", state_.lan.shield_until_epoch_ms}
        }.dump());
    }

    std::string defenderId;
    int32_t stars = -1;
    if (!json_util::readOptString(j, "defender_id", defenderId, "") ||
        !json_util::readOptInt32(j, "stars", stars, -1)) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }
    if (battle_ && battle_->setup().mode == BattleMode::LanAttack && battle_->setup().battle_id == battleId) {
        if (defenderId.empty()) defenderId = battle_->setup().defender_player_id;
        if (stars < 0) stars = battle_->stars();
    } else if (last_lan_battle_.battle_id == battleId) {
        if (defenderId.empty()) defenderId = last_lan_battle_.defender_id;
        if (stars < 0) stars = last_lan_battle_.stars;
    }
    if (defenderId.empty() || stars < 0) {
        return makeResult(ErrorCode::ERR_BAD_PARAMS);
    }

    const int64_t effectiveEpoch = (j.contains("epoch_ms") && j["epoch_ms"].is_number_integer())
                                       ? j["epoch_ms"].get<int64_t>()
                                       : ((last_lan_battle_.battle_id == battleId && last_lan_battle_.epoch_ms > 0)
                                              ? last_lan_battle_.epoch_ms
                                              : state_.meta.last_saved_epoch_ms);
    if (effectiveEpoch > state_.meta.last_saved_epoch_ms) {
        state_.meta.last_saved_epoch_ms = effectiveEpoch;
    }

    pruneLanAttackLog(state_.lan.attack_log, effectiveEpoch);
    const int64_t cooldownMs = static_cast<int64_t>(config_.constants().lan.peer_cooldown_sec) * 1000LL;
    for (const auto& entry : state_.lan.attack_log) {
        if (entry.player_id == defenderId &&
            effectiveEpoch >= entry.epoch_ms &&
            (effectiveEpoch - entry.epoch_ms) < cooldownMs) {
            return makeResult(ErrorCode::ERR_COOLDOWN);
        }
    }

    const int32_t chests24h = static_cast<int32_t>(state_.lan.attack_log.size());
    const bool capReached = chests24h >= config_.constants().lan.chest_daily_cap;
    const bool grantChest = accepted && stars >= 1 && !capReached;

    int64_t woodAddedMilli = 0;
    int64_t stoneAddedMilli = 0;
    int64_t foodAddedMilli = 0;
    int64_t goldAddedMilli = 0;
    if (grantChest) {
        const int32_t mins = config_.constants().lan.chest_minutes_of_production;
        woodAddedMilli = (ratePerHourMilli(state_, config_, Resource::Wood) * mins) / 60LL;
        stoneAddedMilli = (ratePerHourMilli(state_, config_, Resource::Stone) * mins) / 60LL;
        foodAddedMilli = (ratePerHourMilli(state_, config_, Resource::Food) * mins) / 60LL;
        goldAddedMilli = static_cast<int64_t>(config_.constants().lan.chest_gold_per_star) *
                         static_cast<int64_t>(stars) * 1000LL;
        state_.resources.wood_milli += woodAddedMilli;
        state_.resources.stone_milli += stoneAddedMilli;
        state_.resources.food_milli += foodAddedMilli;
        state_.resources.gold_milli += goldAddedMilli;
    }

    state_.lan.attack_log.push_back(LanAttackLogEntry{defenderId, effectiveEpoch});

    return makeResult(ErrorCode::OK, nlohmann::json{
        {"accepted", accepted},
        {"chest_granted", grantChest},
        {"cap_reached", capReached},
        {"chest", {
            {"wood", woodAddedMilli / 1000LL},
            {"stone", stoneAddedMilli / 1000LL},
            {"food", foodAddedMilli / 1000LL},
            {"gold", goldAddedMilli / 1000LL}
        }}
    }.dump());
}

std::vector<uint8_t> Engine::buildSnapshot() const {
    if (!has_state_) {
        return {};
    }
    const BaseSnapshot snap = Snapshot::make(state_, config_);
    return Snapshot::gzipCompress(Snapshot::toJson(snap));
}

bool Engine::verifyLanResult(const std::string& snapshotJson, const std::string& resultJson) const {
    BaseSnapshot snap;
    std::string err;
    if (!Snapshot::fromJson(snapshotJson, snap, &err) || !Snapshot::validate(snap, config_, &err)) {
        return false;
    }

    if (resultJson.empty() || resultJson.size() > 16384u) {
        return false;
    }
    const nlohmann::json rj = nlohmann::json::parse(resultJson, nullptr, false);
    if (rj.is_discarded() || !rj.is_object()) {
        return false;
    }
    if (!rj.contains("seed") || !rj.contains("end_tick") || !rj["end_tick"].is_number_integer() ||
        !rj.contains("stars") || !rj["stars"].is_number_integer() ||
        !rj.contains("destruction_pct") || !rj["destruction_pct"].is_number_integer() ||
        !rj.contains("deployments") || !rj["deployments"].is_array() ||
        !rj.contains("rally_ticks") || !rj["rally_ticks"].is_array() ||
        !rj.contains("result_hash") || !rj["result_hash"].is_string()) {
        return false;
    }

    uint64_t seed = 0;
    std::string seedStr;
    int64_t seedSigned = 0;
    if (json_util::tryGetString(rj["seed"], seedStr)) {
        if (!parseUint64Strict(seedStr, seed)) {
            return false;
        }
    } else if (rj["seed"].is_number_unsigned()) {
        seed = rj["seed"].get<uint64_t>();
    } else if (json_util::tryGetInt64(rj["seed"], seedSigned)) {
        if (seedSigned < 0) return false;
        seed = static_cast<uint64_t>(seedSigned);
    } else {
        return false;
    }

    int32_t endTick = 0;
    int32_t claimedStars = 0;
    int32_t claimedDestr = 0;
    std::string claimedHash;
    if (!json_util::tryGetInt32(rj["end_tick"], endTick) ||
        !json_util::tryGetInt32(rj["stars"], claimedStars) ||
        !json_util::tryGetInt32(rj["destruction_pct"], claimedDestr) ||
        !json_util::tryGetString(rj["result_hash"], claimedHash)) {
        return false;
    }
    const int32_t maxTicks = config_.constants().battle_duration_sec * config_.constants().tick_hz + 100;
    if (endTick < 0 || endTick > maxTicks ||
        claimedStars < 0 || claimedStars > 3 ||
        claimedDestr < 0 || claimedDestr > 100 ||
        claimedHash.size() != 16u) {
        return false;
    }

    const auto& depsJson = rj["deployments"];
    const auto& ralliesJson = rj["rally_ticks"];
    if (depsJson.size() > 80u || ralliesJson.size() > 16u) {
        return false;
    }

    const int32_t maxTh = config_.maxTownHallLevel();
    const int32_t maxUnitLvAllowed = config_.thLimit(maxTh).max_unit_lv;
    const int32_t mapW = config_.constants().map_w;
    const int32_t mapH = config_.constants().map_h;

    std::vector<BattleCommand> commands;
    commands.reserve(depsJson.size() + ralliesJson.size());
    int32_t heroCount = 0;

    for (const auto& d : depsJson) {
        int32_t tick = 0;
        int32_t typeId = 0;
        int32_t level = 0;
        int32_t xMt = 0;
        int32_t yMt = 0;
        if (!d.is_object() ||
            !d.contains("tick") || !json_util::tryGetInt32(d["tick"], tick) ||
            !d.contains("type_id") || !json_util::tryGetInt32(d["type_id"], typeId) ||
            !d.contains("level") || !json_util::tryGetInt32(d["level"], level) ||
            !d.contains("x_mt") || !json_util::tryGetInt32(d["x_mt"], xMt) ||
            !d.contains("y_mt") || !json_util::tryGetInt32(d["y_mt"], yMt)) {
            return false;
        }
        if (tick < 0 || tick > endTick || level < 1 || level > maxUnitLvAllowed) {
            return false;
        }
        if (typeId == config_.hero().type_id) {
            if (++heroCount > 1) return false;
        } else if (!config_.findUnitByTypeId(typeId)) {
            return false;
        }
        if (xMt < 0 || yMt < 0 || xMt >= mapW * 1000 || yMt >= mapH * 1000) {
            return false;
        }
        const int32_t tx = xMt / 1000;
        const int32_t ty = yMt / 1000;
        const int32_t edgeDist = std::min(std::min(tx, ty), std::min(mapW - 1 - tx, mapH - 1 - ty));
        if (edgeDist > 1 || !config_.isWalkableTile(tx, ty)) {
            return false;
        }
        BattleCommand bc;
        bc.type = BattleCommand::Type::DeployUnit;
        bc.tick = tick;
        bc.x_mt = xMt;
        bc.y_mt = yMt;
        bc.spawn_type_id = typeId;
        bc.spawn_level = level;
        commands.push_back(bc);
    }

    for (const auto& rt : ralliesJson) {
        int32_t tick = 0;
        if (!json_util::tryGetInt32(rt, tick)) {
            return false;
        }
        if (tick < 0 || tick > endTick) {
            return false;
        }
        BattleCommand bc;
        bc.type = BattleCommand::Type::UseHeroRally;
        bc.tick = tick;
        commands.push_back(bc);
    }

    BattleSetup setup = buildLanBattleSetup(snap, config_, seed, "verify_lan", 0LL, nullptr, true);
    BattleSim sim = BattleSim::create(config_, setup);
    std::stable_sort(commands.begin(), commands.end(), [](const BattleCommand& a, const BattleCommand& b) {
        return a.tick < b.tick;
    });
    for (const auto& c : commands) {
        sim.command(c);
    }
    while (sim.tick() < endTick && !sim.isEnded()) {
        sim.step();
    }

    return sim.tick() == endTick &&
           sim.stars() == claimedStars &&
           sim.destructionPct() == claimedDestr &&
           hex64(sim.lanResultHash()) == claimedHash;
}

std::string Engine::battleStep(int32_t ticks) {
    nlohmann::json out = nlohmann::json::array();
    if (!battle_ || ticks <= 0) {
        return out.dump();
    }
    for (int32_t i = 0; i < ticks && !battle_->isEnded(); ++i) {
        const auto evs = battle_->step();
        for (const auto& ev : evs) {
            nlohmann::json j = {{"type", ev.type}};
            if (ev.type == "UNIT_LEVEL_UP") {
                j["unit_id"] = ev.id;
                j["level"] = ev.level;
            } else if (ev.type == "STAR_EARNED") {
                j["n"] = ev.stars;
                j["stars"] = ev.stars;
            } else {
                if (!ev.id.empty()) j["id"] = ev.id;
                if (ev.level > 0) j["level"] = ev.level;
                if (ev.stars > 0) j["stars"] = ev.stars;
            }
            if (!ev.outcome.empty()) {
                j["outcome"] = ev.outcome;
                j["destruction_pct"] = ev.destruction_pct;
            }
            out.push_back(j);
        }
    }
    return out.dump();
}

std::string Engine::battleResult() const {
    if (!battle_) {
        return "{}";
    }
    const BattleResult r = battle_->buildResult(state_, config_);
    const char* modeStr = (r.mode == BattleMode::Campaign) ? "campaign"
                        : (r.mode == BattleMode::LanAttack) ? "lan_attack"
                                                            : "raid";
    const CampaignLevelDef* clv = (r.mode == BattleMode::Campaign)
        ? config_.findCampaignLevel(r.campaign_level_id)
        : nullptr;
    const char* outStr = (r.outcome == BattleOutcome::Victory) ? "victory"
                       : (r.outcome == BattleOutcome::Defeat) ? "defeat"
                       : (r.outcome == BattleOutcome::Retreat) ? "retreat"
                                                               : "running";
    nlohmann::json fatesArr = nlohmann::json::array();
    for (const auto& f : r.unit_fates) {
        fatesArr.push_back({
            {"id", f.id},
            {"type", f.type},
            {"start_level", f.start_level},
            {"final_level", f.final_level},
            {"xp_gained", f.xp_gained},
            {"start_xp", f.start_xp},
            {"final_xp", f.final_xp},
            {"next_level_xp", f.next_level_xp},
            {"final_hp", f.final_hp},
            {"max_hp", f.max_hp},
            {"survived", f.survived},
            {"permanently_lost", f.permanently_lost},
            {"returning", f.returning},
            {"is_hero", f.is_hero}
        });
    }
    return nlohmann::json{
        {"battle_id", r.battle_id},
        {"mode", modeStr},
        {"outcome", outStr},
        {"ticks", r.ticks},
        {"destruction_pct", r.destruction_pct},
        {"stars", r.stars},
        {"wave_number", r.wave_number},
        {"is_boss_wave", r.is_boss_wave},
        {"call_early", r.call_early},
        {"level_id", r.campaign_level_id},
        {"level_name", clv ? clv->name : ""},
        {"is_replay", r.is_replay},
        {"loot_claimed_pct", r.new_claimed_pct},
        {"fatigue_bp", r.fatigue_bp},
        {"state_hash", std::to_string(r.state_hash)},
        {"defender_id", r.defender_player_id},
        {"defender_village_name", r.defender_village_name},
        {"result_hash", hex64(r.lan_result_hash)},
        {"loot_gained", {
            {"wood", r.loot_gained.wood},
            {"stone", r.loot_gained.stone},
            {"food", r.loot_gained.food},
            {"gold", r.loot_gained.gold}
        }},
        {"plunder_lost", {
            {"wood", r.plunder_lost.wood},
            {"stone", r.plunder_lost.stone},
            {"food", r.plunder_lost.food},
            {"gold", r.plunder_lost.gold}
        }},
        {"unit_fates", fatesArr}
    }.dump();
}

void Engine::fillRender(RenderBuffer& buf, const std::string& selectedBuildingId) const {
    if (battle_) {
        battle_->fillRender(buf, config_, selectedBuildingId);
        return;
    }
    if (!buf.data || buf.capacity < 16u) {
        buf.entity_count = 0;
        return;
    }

    static constexpr uint32_t kCdrbMagic = 0x43445242u;
    static constexpr uint32_t kCdrbVersion = 1u;
    static constexpr size_t kHeaderBytes = 16u;
    static constexpr size_t kRecordBytes = 32u;

    const size_t maxRecords = (buf.capacity - kHeaderBytes) / kRecordBytes;
    if (!has_state_ || maxRecords == 0u) {
        writeU32Le(buf.data + 0, kCdrbMagic);
        writeU32Le(buf.data + 4, kCdrbVersion);
        writeU32Le(buf.data + 8, 0u);
        writeU32Le(buf.data + 12, sim_tick_);
        buf.entity_count = 0;
        return;
    }

    size_t count = 0;

    // 1. Buildings sorted by ascending entity_id (SPEC §29.4, AGENTS.md §6)
    std::vector<const Building*> sortedBuildings;
    sortedBuildings.reserve(state_.buildings.size());
    for (const auto& b : state_.buildings) {
        sortedBuildings.push_back(&b);
    }
    std::sort(sortedBuildings.begin(), sortedBuildings.end(), [](const Building* a, const Building* b) {
        return entityOrderKey(a->id) < entityOrderKey(b->id);
    });

    const Building* townHall = nullptr;
    std::vector<const Building*> builderHuts;
    for (const Building* b : sortedBuildings) {
        if (b->type == "town_hall") townHall = b;
        if (b->type == "builder_hut") builderHuts.push_back(b);
        if (count >= maxRecords) break;

        const BuildingDef* def = config_.findBuilding(b->type);
        const uint16_t typeId = static_cast<uint16_t>(def ? def->type_id : 0);
        const uint16_t wTiles = static_cast<uint16_t>(def ? def->width : 1);
        const uint16_t hTiles = static_cast<uint16_t>(def ? def->height : 1);
        const uint8_t stCode = buildingStateCode(b->state);
        const uint16_t hpBp = (b->state == "ruined") ? 0u : ((b->state == "damaged") ? 5000u : 10000u);
        const uint8_t anim = (b->state == "constructing" || b->state == "upgrading") ? 2u : 0u;
        uint16_t flags = 0u;
        if (!selectedBuildingId.empty() && b->id == selectedBuildingId) flags |= 1u;
        if (b->state == "constructing" || b->state == "upgrading") flags |= 2u;
        if (b->state == "ruined") flags |= 4u;

        writeRenderRecord(
            buf.data + kHeaderBytes + count * kRecordBytes,
            static_cast<uint32_t>(entityOrderKey(b->id)),
            1u,
            typeId,
            b->grid_x * 1000,
            b->grid_y * 1000,
            wTiles,
            hTiles,
            hpBp,
            static_cast<uint8_t>(std::max<int32_t>(0, b->level)),
            0u,
            stCode,
            anim,
            flags);
        ++count;
    }

    // 2. Non-combat civilians (Builders & Workers) as kind=2, type_id 101..105 (OQ-005, DESIGN §9)
    for (size_t i = 0; i < state_.builders.size() && count < maxRecords; ++i) {
        const Builder& builder = state_.builders[i];
        const uint16_t typeId = (builder.type == "chief") ? 101u : 102u;
        int32_t xMt = config_.constants().map_w * 500;
        int32_t yMt = config_.constants().map_h * 500;
        if (townHall) {
            xMt = townHall->grid_x * 1000 + 1800;
            yMt = townHall->grid_y * 1000 + 4200;
        }
        uint8_t anim = 0u;

        if (!builder.assigned_project_id.empty()) {
            const ActiveProject* proj = state_.findActiveProject(builder.assigned_project_id);
            const Building* target = proj ? state_.findBuilding(proj->building_id) : nullptr;
            if (target) {
                const BuildingDef* def = config_.findBuilding(target->type);
                const int32_t w = def ? def->width : 1;
                const int32_t h = def ? def->height : 1;
                const int32_t slotIdx = static_cast<int32_t>(i % 4u);
                const int32_t offX = (slotIdx == 0) ? -350 : ((slotIdx == 1) ? w * 1000 + 350 : (w * 500));
                const int32_t offY = (slotIdx == 2) ? -350 : ((slotIdx == 3) ? h * 1000 + 350 : (h * 500));
                xMt = target->grid_x * 1000 + offX;
                yMt = target->grid_y * 1000 + offY;
                anim = (builder.dispatch_wait_ms <= 0 && proj && !proj->paused) ? 1u : 0u;
            }
        } else if (builder.type == "chief" && townHall) {
            xMt = townHall->grid_x * 1000 + 1800;
            yMt = townHall->grid_y * 1000 + 4200;
        } else if (!builderHuts.empty()) {
            const Building* hut = builderHuts[i % builderHuts.size()];
            xMt = hut->grid_x * 1000 + 800 + static_cast<int32_t>((i % 2u) * 600u);
            yMt = hut->grid_y * 1000 + 2200;
        }

        writeRenderRecord(
            buf.data + kHeaderBytes + count * kRecordBytes,
            20000u + static_cast<uint32_t>(i),
            2u,
            typeId,
            xMt,
            yMt,
            1u,
            1u,
            10000u,
            1u,
            0u,
            0u,
            anim,
            0u);
        ++count;
    }

    for (size_t i = 0; i < state_.workers.size() && count < maxRecords; ++i) {
        const Worker& w = state_.workers[i];
        uint16_t typeId = 103u;
        if (w.type == "fisherman") typeId = 104u;
        else if (w.type == "gold_miner") typeId = 105u;

        int32_t xMt = config_.constants().map_w * 500;
        int32_t yMt = config_.constants().map_h * 500;
        if (townHall) {
            const BuildingDef* thDef = config_.findBuilding(townHall->type);
            const int32_t tw = thDef ? thDef->width : 4;
            const int32_t th = thDef ? thDef->height : 4;
            xMt = townHall->grid_x * 1000 + tw * 500 + static_cast<int32_t>((i % 3u) * 400u) - 400;
            yMt = townHall->grid_y * 1000 + th * 1000 + 300;
        }
        uint8_t anim = 0u;
        if (!w.assigned_building_id.empty()) {
            if (const Building* b = state_.findBuilding(w.assigned_building_id)) {
                const BuildingDef* def = config_.findBuilding(b->type);
                const int32_t bw = def ? def->width : 2;
                const int32_t bh = def ? def->height : 2;
                xMt = b->grid_x * 1000 + (bw * 500) + static_cast<int32_t>((i % 3u) * 350u) - 350;
                yMt = b->grid_y * 1000 + (bh * 500) + 200;
                if (b->state == "active") {
                    anim = 1u;
                }
            }
        }

        writeRenderRecord(
            buf.data + kHeaderBytes + count * kRecordBytes,
            static_cast<uint32_t>(entityOrderKey(w.id)) + 10000u,
            2u,
            typeId,
            xMt,
            yMt,
            1u,
            1u,
            10000u,
            static_cast<uint8_t>(std::max<int32_t>(1, w.level)),
            0u,
            0u,
            anim,
            0u);
        ++count;
    }

    writeU32Le(buf.data + 0, kCdrbMagic);
    writeU32Le(buf.data + 4, kCdrbVersion);
    writeU32Le(buf.data + 8, static_cast<uint32_t>(count));
    writeU32Le(buf.data + 12, sim_tick_);
    buf.entity_count = static_cast<int32_t>(count);
}

uint64_t Engine::stateHash() const {
    if (battle_) {
        return battle_->stateHash();
    }
    if (!has_state_) {
        return 0ULL;
    }
    return fnv1a64(toJson(state_).dump());
}

}  // namespace clashdev
