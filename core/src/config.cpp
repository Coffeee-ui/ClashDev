#include <clashdev/config.h>
#include <clashdev/math.h>
#include "sha256_internal.h"

#include <algorithm>
#include <nlohmann/json.hpp>

namespace clashdev {
namespace {

ResourceCost parseCost(const nlohmann::json& j) {
    ResourceCost c;
    if (!j.is_object()) {
        return c;
    }
    c.wood = j.value("wood", int64_t{0});
    c.stone = j.value("stone", int64_t{0});
    c.food = j.value("food", int64_t{0});
    c.gold = j.value("gold", int64_t{0});
    return c;
}

std::vector<int32_t> parseInt32Array(const nlohmann::json& arr) {
    std::vector<int32_t> out;
    if (!arr.is_array()) {
        return out;
    }
    out.reserve(arr.size());
    for (const auto& el : arr) {
        out.push_back(el.get<int32_t>());
    }
    return out;
}

int64_t jsonDecimalScaled(const nlohmann::json& j, int64_t scale, int64_t fallback) {
    if (j.is_number_integer()) {
        return j.get<int64_t>() * scale;
    }
    if (j.is_number_float()) {
        int64_t out = 0;
        if (parseDecimalScaled(j.dump(), scale, out)) {
            return out;
        }
    }
    if (j.is_string()) {
        int64_t out = 0;
        if (parseDecimalScaled(j.get<std::string>(), scale, out)) {
            return out;
        }
    }
    return fallback;
}

void paintRect(std::vector<TerrainType>& grid,
               int32_t w,
               int32_t h,
               const Rect& r,
               TerrainType type,
               bool overrideNonOpen,
               TerrainType onlyOverrideType = TerrainType::Open) {
    const int32_t x0 = std::max<int32_t>(0, r.x0);
    const int32_t y0 = std::max<int32_t>(0, r.y0);
    const int32_t x1 = std::min<int32_t>(w - 1, r.x1);
    const int32_t y1 = std::min<int32_t>(h - 1, r.y1);
    for (int32_t y = y0; y <= y1; ++y) {
        for (int32_t x = x0; x <= x1; ++x) {
            TerrainType& cell = grid[static_cast<size_t>(y * w + x)];
            if (cell == TerrainType::Open ||
                (overrideNonOpen && cell == onlyOverrideType)) {
                cell = type;
            }
        }
    }
}

bool parseInt32Strict(const std::string& s, int32_t& out) {
    if (s.empty()) return false;
    int64_t val = 0;
    for (char c : s) {
        if (c < '0' || c > '9') return false;
        val = val * 10 + (c - '0');
        if (val > INT32_MAX) return false;
    }
    out = static_cast<int32_t>(val);
    return true;
}

template <typename T>
bool readRequiredNum(const nlohmann::json& obj, const char* key, T& out, bool& ok) {
    if (!obj.is_object() || !obj.contains(key) || !obj[key].is_number()) {
        ok = false;
        return false;
    }
    out = obj[key].get<T>();
    return true;
}

Rect parseRect(const nlohmann::json& arr) {
    Rect r;
    if (arr.is_array() && arr.size() == 4) {
        r.x0 = arr[0].get<int32_t>();
        r.y0 = arr[1].get<int32_t>();
        r.x1 = arr[2].get<int32_t>();
        r.y1 = arr[3].get<int32_t>();
    }
    return r;
}

}  // namespace

bool BuildingDef::hasTag(const std::string& tag) const {
    return std::find(tags.begin(), tags.end(), tag) != tags.end();
}

int32_t TownHallLimit::capFor(const std::string& type) const {
    const auto it = building_caps.find(type);
    if (it != building_caps.end()) {
        return it->second;
    }
    if (type == "town_hall") {
        return 1;
    }
    if (type == "ancient_gold_mine") {
        return gold_mine_cap > 0 ? 1 : 0;
    }
    return 0;
}

GameConfig GameConfig::load(const std::string& configJson, const std::string& campaignJson) {
    GameConfig cfg;
    if (configJson.empty() || campaignJson.empty()) {
        cfg.load_error_ = "Empty config or campaign JSON";
        return cfg;
    }

    const nlohmann::json j = nlohmann::json::parse(configJson, nullptr, false);
    const nlohmann::json camp = nlohmann::json::parse(campaignJson, nullptr, false);
    if (j.is_discarded() || !j.is_object() || camp.is_discarded() || !camp.is_object()) {
        cfg.load_error_ = "Invalid JSON syntax";
        return cfg;
    }

    bool reqOk = true;
    cfg.sha256_hex_ = detail::sha256Hex(configJson + campaignJson);
    readRequiredNum(j, "schema_version", cfg.schema_version_, reqOk);
    readRequiredNum(j, "data_patch_version", cfg.data_patch_version_, reqOk);
    readRequiredNum(j, "engine_min_version", cfg.engine_min_version_, reqOk);

    if (j.contains("constants") && j["constants"].is_object()) {
        const auto& c = j["constants"];
        readRequiredNum(c, "tick_hz", cfg.constants_.tick_hz, reqOk);
        readRequiredNum(c, "tick_ms", cfg.constants_.tick_ms, reqOk);
        readRequiredNum(c, "map_w", cfg.constants_.map_w, reqOk);
        readRequiredNum(c, "map_h", cfg.constants_.map_h, reqOk);
        readRequiredNum(c, "raid_interval_sec", cfg.constants_.raid_interval_sec, reqOk);
        readRequiredNum(c, "welcome_back_min_sec", cfg.constants_.welcome_back_min_sec, reqOk);
        readRequiredNum(c, "offline_max_process_sec", cfg.constants_.offline_max_process_sec, reqOk);
        readRequiredNum(c, "builder_dispatch_delay_sec", cfg.constants_.builder_dispatch_delay_sec, reqOk);
        readRequiredNum(c, "cancel_refund_queued_pct", cfg.constants_.cancel_refund_queued_pct, reqOk);
        readRequiredNum(c, "cancel_refund_active_pct", cfg.constants_.cancel_refund_active_pct, reqOk);
        readRequiredNum(c, "builder_hut_cost_n_scaling_bp", cfg.constants_.builder_hut_cost_n_scaling_bp, reqOk);

        if (c.contains("instant_finish") && c["instant_finish"].is_object()) {
            const auto& inf = c["instant_finish"];
            readRequiredNum(inf, "build_sec_per_gold", cfg.constants_.instant_finish_build_sec_per_gold, reqOk);
            readRequiredNum(inf, "train_sec_per_gold", cfg.constants_.instant_finish_train_sec_per_gold, reqOk);
            readRequiredNum(inf, "hero_sec_per_gold", cfg.constants_.instant_finish_hero_sec_per_gold, reqOk);
            readRequiredNum(inf, "min_gold", cfg.constants_.instant_finish_min_gold, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("worker") && c["worker"].is_object()) {
            const auto& w = c["worker"];
            if (w.contains("hire_cost") && w["hire_cost"].is_object()) {
                for (auto it = w["hire_cost"].begin(); it != w["hire_cost"].end(); ++it) {
                    cfg.constants_.worker_hire_cost[it.key()] = parseCost(it.value());
                }
            } else {
                reqOk = false;
            }
            readRequiredNum(w, "upgrade_food_base", cfg.constants_.worker_upgrade_food_base, reqOk);
            readRequiredNum(w, "upgrade_time_base_sec", cfg.constants_.worker_upgrade_time_base_sec, reqOk);
            readRequiredNum(w, "max_concurrent_upgrades", cfg.constants_.worker_max_concurrent_upgrades, reqOk);
        } else {
            reqOk = false;
        }
    } else {
        reqOk = false;
    }

    if (j.contains("tables") && j["tables"].is_object()) {
        const auto& t = j["tables"];
        cfg.tables_.hp_scale_bp = parseInt32Array(t.value("hp_scale_bp", nlohmann::json::array()));
        cfg.tables_.dmg_scale_bp = parseInt32Array(t.value("dmg_scale_bp", nlohmann::json::array()));
        cfg.tables_.wall_hp_scale_bp = parseInt32Array(t.value("wall_hp_scale_bp", nlohmann::json::array()));
        cfg.tables_.bds_defense_bp = parseInt32Array(t.value("bds_defense_bp", nlohmann::json::array()));
        cfg.tables_.bds_wall_bp = parseInt32Array(t.value("bds_wall_bp", nlohmann::json::array()));
        cfg.tables_.bds_unit_bp = parseInt32Array(t.value("bds_unit_bp", nlohmann::json::array()));
        cfg.tables_.bds_hero_bp = parseInt32Array(t.value("bds_hero_bp", nlohmann::json::array()));
        cfg.tables_.cost_scale_bp = parseInt32Array(t.value("cost_scale_bp", nlohmann::json::array()));
        cfg.tables_.time_scale_milli = parseInt32Array(t.value("time_scale_milli", nlohmann::json::array()));
        cfg.tables_.xp_next = parseInt32Array(t.value("xp_next", nlohmann::json::array()));
        cfg.tables_.builder_speed_bp = parseInt32Array(t.value("builder_speed_bp", nlohmann::json::array()));
    } else {
        reqOk = false;
    }

    if (j.contains("economy") && j["economy"].is_object()) {
        const auto& e = j["economy"];
        readRequiredNum(e, "offline_full_cap_sec", cfg.economy_.offline_full_cap_sec, reqOk);
        readRequiredNum(e, "offline_overflow_cap_sec", cfg.economy_.offline_overflow_cap_sec, reqOk);
        if (e.contains("offline_overflow_rate")) {
            cfg.economy_.offline_overflow_pct =
                static_cast<int32_t>(jsonDecimalScaled(e["offline_overflow_rate"], 100, 0));
        } else {
            reqOk = false;
        }
        if (e.contains("base_rates_per_hour") && e["base_rates_per_hour"].is_object()) {
            const auto& br = e["base_rates_per_hour"];
            readRequiredNum(br, "woodcutter", cfg.economy_.base_woodcutter_per_hr, reqOk);
            readRequiredNum(br, "miner", cfg.economy_.base_miner_per_hr, reqOk);
            readRequiredNum(br, "farm", cfg.economy_.base_farm_per_hr, reqOk);
            readRequiredNum(br, "fishing_port", cfg.economy_.base_fishing_port_per_hr, reqOk);
            readRequiredNum(br, "ancient_gold_mine_per_miner", cfg.economy_.base_gold_mine_per_miner_per_hr, reqOk);
        } else {
            reqOk = false;
        }
        if (e.contains("level_bonus_bp_per_level") && e["level_bonus_bp_per_level"].is_object()) {
            const auto& lb = e["level_bonus_bp_per_level"];
            readRequiredNum(lb, "building", cfg.economy_.building_level_bonus_bp, reqOk);
            readRequiredNum(lb, "worker", cfg.economy_.worker_level_bonus_bp, reqOk);
            readRequiredNum(lb, "gold_miner", cfg.economy_.gold_miner_level_bonus_bp, reqOk);
            readRequiredNum(lb, "gold_mine", cfg.economy_.gold_mine_level_bonus_bp, reqOk);
        } else {
            reqOk = false;
        }
        readRequiredNum(e, "forest_edge_bonus_bp", cfg.economy_.forest_edge_bonus_bp, reqOk);
    } else {
        reqOk = false;
    }

    if (j.contains("starter") && j["starter"].is_object()) {
        const auto& s = j["starter"];
        if (s.contains("resources")) {
            cfg.starter_.resources = parseCost(s["resources"]);
        }
        if (s.contains("buildings") && s["buildings"].is_array()) {
            for (const auto& item : s["buildings"]) {
                if (item.is_array() && item.size() >= 3) {
                    StarterBuildingSpec spec;
                    spec.type = item[0].get<std::string>();
                    spec.x = item[1].get<int32_t>();
                    spec.y = item[2].get<int32_t>();
                    cfg.starter_.buildings.push_back(spec);
                }
            }
        }
        if (s.contains("ancient_gold_mine") && s["ancient_gold_mine"].is_object()) {
            const auto& gm = s["ancient_gold_mine"];
            cfg.starter_.gold_mine_x = gm.value("x", 0);
            cfg.starter_.gold_mine_y = gm.value("y", 0);
            cfg.starter_.gold_mine_state = gm.value("state", "ruined");
        }
        if (s.contains("army") && s["army"].is_object()) {
            for (auto it = s["army"].begin(); it != s["army"].end(); ++it) {
                StarterArmySpec spec;
                spec.type = it.key();
                spec.count = it.value().get<int32_t>();
                cfg.starter_.army.push_back(spec);
            }
        }
        if (s.contains("workers") && s["workers"].is_array()) {
            for (const auto& w : s["workers"]) {
                if (w.is_array() && w.size() >= 3) {
                    StarterWorkerSpec spec;
                    spec.type = w[0].get<std::string>();
                    spec.level = w[1].get<int32_t>();
                    spec.building_type = w[2].get<std::string>();
                    cfg.starter_.workers.push_back(spec);
                }
            }
        }
        cfg.starter_.tutorial_free_archer_tower = s.value("tutorial_free_archer_tower", false);
    }

    if (j.contains("town_hall_limits") && j["town_hall_limits"].is_object()) {
        for (auto it = j["town_hall_limits"].begin(); it != j["town_hall_limits"].end(); ++it) {
            int32_t thLv = 0;
            if (!parseInt32Strict(it.key(), thLv)) {
                reqOk = false;
                continue;
            }
            TownHallLimit lim;
            lim.th_level = thLv;
            if (it.value().is_object()) {
                for (auto kv = it.value().begin(); kv != it.value().end(); ++kv) {
                    const std::string& k = kv.key();
                    const int32_t v = kv.value().get<int32_t>();
                    if (k == "gold_mine_cap") {
                        lim.gold_mine_cap = v;
                    } else if (k == "queue_slots") {
                        lim.queue_slots = v;
                    } else if (k == "max_unit_lv") {
                        lim.max_unit_lv = v;
                    } else {
                        lim.building_caps[k] = v;
                    }
                }
            }
            cfg.th_limits_[thLv] = lim;
            if (thLv > cfg.max_th_level_) {
                cfg.max_th_level_ = thLv;
            }
        }
    }

    if (j.contains("buildings") && j["buildings"].is_object()) {
        for (auto it = j["buildings"].begin(); it != j["buildings"].end(); ++it) {
            const auto& b = it.value();
            BuildingDef def;
            def.id = it.key();
            def.type_id = b.value("type_id", 0);
            if (b.contains("footprint") && b["footprint"].is_array() && b["footprint"].size() >= 2) {
                def.width = b["footprint"][0].get<int32_t>();
                def.height = b["footprint"][1].get<int32_t>();
            }
            def.base_hp = b.value("base_hp", 0);
            def.has_levels = b.value("has_levels", false);
            if (b.contains("tags") && b["tags"].is_array()) {
                for (const auto& tag : b["tags"]) {
                    def.tags.push_back(tag.get<std::string>());
                }
            }
            if (b.contains("base_cost")) {
                def.base_cost = parseCost(b["base_cost"]);
            }
            def.base_time_sec = b.value("base_time_sec", 0);
            def.hp_scale = b.value("hp_scale", "hp_scale_bp");
            if (b.contains("rebuild") && b["rebuild"].is_object()) {
                def.has_rebuild = true;
                def.rebuild_cost = parseCost(b["rebuild"].value("cost", nlohmann::json::object()));
                def.rebuild_time_sec = b["rebuild"].value("time_sec", 0);
            }
            def.invulnerable_floor_hp = b.value("invulnerable_floor_hp", 0);
            cfg.buildings_by_name_[def.id] = def;
            cfg.building_names_by_id_[def.type_id] = def.id;
        }
    }

    if (j.contains("units") && j["units"].is_object()) {
        for (auto it = j["units"].begin(); it != j["units"].end(); ++it) {
            UnitBaseDef u;
            u.id = it.key();
            u.type_id = it.value().value("type_id", 0);
            u.base_hp = it.value().value("base_hp", 0);
            cfg.units_by_name_[u.id] = u;
        }
    }

    if (j.contains("hero") && j["hero"].is_object()) {
        cfg.hero_base_hp_ = j["hero"].value("base_hp", 0);
    }

    if (j.contains("crests") && j["crests"].is_array()) {
        for (const auto& c : j["crests"]) {
            cfg.crests_.push_back(c.get<std::string>());
        }
    }
    if (j.contains("emotes") && j["emotes"].is_array()) {
        for (const auto& e : j["emotes"]) {
            cfg.emotes_.push_back(e.get<std::string>());
        }
    }

    // Build 40x40 terrain grid per SPEC §18.1 and game_config.json notes:
    // "later rect types never override earlier ones except water over shore"
    const int32_t w = cfg.constants_.map_w;
    const int32_t h = cfg.constants_.map_h;
    cfg.terrain_grid_.assign(static_cast<size_t>(w * h), TerrainType::Open);
    if (j.contains("terrain") && j["terrain"].is_object()) {
        const auto& ter = j["terrain"];
        if (ter.contains("forest") && ter["forest"].is_array()) {
            for (const auto& r : ter["forest"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r), TerrainType::Forest, false);
            }
        }
        if (ter.contains("rock") && ter["rock"].is_array()) {
            for (const auto& r : ter["rock"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r), TerrainType::Rock, false);
            }
        }
        if (ter.contains("shore") && ter["shore"].is_array()) {
            for (const auto& r : ter["shore"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r), TerrainType::Shore, false);
            }
        }
        if (ter.contains("water") && ter["water"].is_array()) {
            for (const auto& r : ter["water"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r), TerrainType::Water, true, TerrainType::Shore);
            }
        }
        if (ter.contains("gold_vein_reserved")) {
            paintRect(cfg.terrain_grid_, w, h, parseRect(ter["gold_vein_reserved"]), TerrainType::GoldVein, false);
        }
        if (ter.contains("grass_buildable")) {
            paintRect(cfg.terrain_grid_, w, h, parseRect(ter["grass_buildable"]), TerrainType::Grass, false);
        }
    }

    cfg.valid_ = reqOk &&
                 !cfg.buildings_by_name_.empty() &&
                 !cfg.tables_.cost_scale_bp.empty() &&
                 !cfg.tables_.time_scale_milli.empty() &&
                 !cfg.tables_.builder_speed_bp.empty() &&
                 !cfg.th_limits_.empty();
    return cfg;
}

const BuildingDef& GameConfig::building(int32_t typeId) const {
    const auto it = building_names_by_id_.find(typeId);
    if (it != building_names_by_id_.end()) {
        const auto bit = buildings_by_name_.find(it->second);
        if (bit != buildings_by_name_.end()) {
            return bit->second;
        }
    }
    return empty_building_;
}

const BuildingDef* GameConfig::findBuilding(const std::string& type) const {
    const auto it = buildings_by_name_.find(type);
    if (it == buildings_by_name_.end()) {
        return nullptr;
    }
    return &it->second;
}

const UnitBaseDef* GameConfig::findUnit(const std::string& type) const {
    const auto it = units_by_name_.find(type);
    if (it == units_by_name_.end()) {
        return nullptr;
    }
    return &it->second;
}

const TownHallLimit& GameConfig::thLimit(int32_t thLevel) const {
    const auto it = th_limits_.find(thLevel);
    if (it != th_limits_.end()) {
        return it->second;
    }
    return empty_th_limit_;
}

TerrainType GameConfig::tileAt(int32_t x, int32_t y) const {
    if (x < 0 || y < 0 || x >= constants_.map_w || y >= constants_.map_h) {
        return TerrainType::Open;
    }
    return terrain_grid_[static_cast<size_t>(y * constants_.map_w + x)];
}

bool GameConfig::isFootprintInTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType expected) const {
    if (x < 0 || y < 0 || w <= 0 || h <= 0 ||
        x + w > constants_.map_w || y + h > constants_.map_h) {
        return false;
    }
    for (int32_t ty = y; ty < y + h; ++ty) {
        for (int32_t tx = x; tx < x + w; ++tx) {
            if (tileAt(tx, ty) != expected) {
                return false;
            }
        }
    }
    return true;
}

bool GameConfig::isAdjacentToTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType target) const {
    const int32_t xMin = std::max<int32_t>(0, x - 1);
    const int32_t yMin = std::max<int32_t>(0, y - 1);
    const int32_t xMax = std::min<int32_t>(constants_.map_w - 1, x + w);
    const int32_t yMax = std::min<int32_t>(constants_.map_h - 1, y + h);
    for (int32_t ty = yMin; ty <= yMax; ++ty) {
        for (int32_t tx = xMin; tx <= xMax; ++tx) {
            if (tx >= x && tx < x + w && ty >= y && ty < y + h) {
                continue;
            }
            if (tileAt(tx, ty) == target) {
                return true;
            }
        }
    }
    return false;
}

ResourceCost GameConfig::scaledCost(const std::string& type, int32_t targetLevel) const {
    const BuildingDef* def = findBuilding(type);
    if (!def || targetLevel < 1 ||
        static_cast<size_t>(targetLevel) > tables_.cost_scale_bp.size()) {
        return ResourceCost{};
    }
    const int64_t scaleBp = tables_.cost_scale_bp[static_cast<size_t>(targetLevel - 1)];
    ResourceCost out;
    out.wood = mul_bp(def->base_cost.wood, scaleBp);
    out.stone = mul_bp(def->base_cost.stone, scaleBp);
    out.food = mul_bp(def->base_cost.food, scaleBp);
    out.gold = mul_bp(def->base_cost.gold, scaleBp);
    return out;
}

int32_t GameConfig::scaledBuildTimeSec(const std::string& type, int32_t targetLevel) const {
    const BuildingDef* def = findBuilding(type);
    if (!def || targetLevel < 1 ||
        static_cast<size_t>(targetLevel) > tables_.time_scale_milli.size()) {
        return 0;
    }
    const int64_t timeMilli = tables_.time_scale_milli[static_cast<size_t>(targetLevel - 1)];
    return static_cast<int32_t>(div_rnd(static_cast<int64_t>(def->base_time_sec) * timeMilli, 1000));
}

int32_t GameConfig::scaledHp(const std::string& type, int32_t level) const {
    const BuildingDef* def = findBuilding(type);
    if (!def || level < 1) {
        return 0;
    }
    const auto& vec = (def->hp_scale == "wall_hp_scale_bp") ? tables_.wall_hp_scale_bp : tables_.hp_scale_bp;
    if (static_cast<size_t>(level) > vec.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(def->base_hp, vec[static_cast<size_t>(level - 1)]));
}

ResourceCost GameConfig::builderHutCost(int32_t hutNumber) const {
    if (hutNumber <= 1) {
        return ResourceCost{};  // Hut #1 is starter free
    }
    const BuildingDef* def = findBuilding("builder_hut");
    if (!def || static_cast<size_t>(hutNumber) > tables_.cost_scale_bp.size()) {
        return ResourceCost{};
    }
    const int64_t scaleBp = tables_.cost_scale_bp[static_cast<size_t>(hutNumber - 1)];
    ResourceCost out;
    out.wood = mul_bp(def->base_cost.wood, scaleBp);
    out.stone = mul_bp(def->base_cost.stone, scaleBp);
    out.food = mul_bp(def->base_cost.food, scaleBp);
    out.gold = mul_bp(def->base_cost.gold, scaleBp);
    return out;
}

int32_t GameConfig::builderHutTimeSec(int32_t hutNumber) const {
    if (hutNumber <= 1) {
        return 0;
    }
    const BuildingDef* def = findBuilding("builder_hut");
    if (!def || static_cast<size_t>(hutNumber) > tables_.time_scale_milli.size()) {
        return 0;
    }
    const int64_t timeMilli = tables_.time_scale_milli[static_cast<size_t>(hutNumber - 1)];
    return static_cast<int32_t>(div_rnd(static_cast<int64_t>(def->base_time_sec) * timeMilli, 1000));
}

int64_t GameConfig::workerUpgradeFood(int32_t targetLevel) const {
    if (targetLevel < 1 || static_cast<size_t>(targetLevel) > tables_.cost_scale_bp.size()) {
        return 0;
    }
    return mul_bp(constants_.worker_upgrade_food_base, tables_.cost_scale_bp[static_cast<size_t>(targetLevel - 1)]);
}

int32_t GameConfig::workerUpgradeTimeSec(int32_t targetLevel) const {
    if (targetLevel < 1 || static_cast<size_t>(targetLevel) > tables_.time_scale_milli.size()) {
        return 0;
    }
    return static_cast<int32_t>(div_rnd(
        static_cast<int64_t>(constants_.worker_upgrade_time_base_sec) *
            tables_.time_scale_milli[static_cast<size_t>(targetLevel - 1)],
        1000));
}

bool GameConfig::hasCrest(const std::string& crestId) const {
    return std::find(crests_.begin(), crests_.end(), crestId) != crests_.end();
}

}  // namespace clashdev
