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

bool containsTag(const std::vector<std::string>& tags, const std::string& tag) {
    return std::find(tags.begin(), tags.end(), tag) != tags.end();
}

}  // namespace

bool BuildingDef::hasTag(const std::string& tag) const {
    return containsTag(tags, tag);
}

bool UnitDef::hasTag(const std::string& tag) const {
    return containsTag(tags, tag);
}

bool HeroDef::hasTag(const std::string& tag) const {
    return containsTag(tags, tag);
}

bool MonsterDef::hasTag(const std::string& tag) const {
    return containsTag(tags, tag);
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
        readRequiredNum(c, "call_early_after_sec", cfg.constants_.call_early_after_sec, reqOk);
        readRequiredNum(c, "call_early_loot_bp", cfg.constants_.call_early_loot_bp, reqOk);
        readRequiredNum(c, "raid_grace_after_modal_sec", cfg.constants_.raid_grace_after_modal_sec, reqOk);
        readRequiredNum(c, "raid_duration_cap_sec", cfg.constants_.raid_duration_cap_sec, reqOk);
        readRequiredNum(c, "battle_duration_sec", cfg.constants_.battle_duration_sec, reqOk);
        readRequiredNum(c, "march_back_sec", cfg.constants_.march_back_sec, reqOk);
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

        if (c.contains("heal") && c["heal"].is_object()) {
            const auto& hl = c["heal"];
            readRequiredNum(hl, "full_heal_sec", cfg.constants_.heal_full_sec, reqOk);
            readRequiredNum(hl, "food_pct_of_train_food", cfg.constants_.heal_food_pct_of_train_food, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("plunder") && c["plunder"].is_object()) {
            const auto& pl = c["plunder"];
            readRequiredNum(pl, "stock_pct", cfg.constants_.plunder_stock_pct, reqOk);
            readRequiredNum(pl, "max_hours_of_production", cfg.constants_.plunder_max_hours_of_production, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("raid_loot_minutes_of_production") && c["raid_loot_minutes_of_production"].is_object()) {
            const auto& rl = c["raid_loot_minutes_of_production"];
            readRequiredNum(rl, "normal", cfg.constants_.raid_loot_normal_minutes, reqOk);
            readRequiredNum(rl, "boss", cfg.constants_.raid_loot_boss_minutes, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("wave") && c["wave"].is_object()) {
            const auto& wv = c["wave"];
            if (wv.contains("mid_share_pct") && wv["mid_share_pct"].is_object()) {
                for (auto it = wv["mid_share_pct"].begin(); it != wv["mid_share_pct"].end(); ++it) {
                    cfg.constants_.wave_mid_share_pct[it.key()] = it.value().get<int32_t>();
                }
            } else {
                reqOk = false;
            }
            readRequiredNum(wv, "floor_per_th", cfg.constants_.wave_floor_per_th, reqOk);
            readRequiredNum(wv, "ceil_per_th", cfg.constants_.wave_ceil_per_th, reqOk);
            readRequiredNum(wv, "wall_score_cap_per_th", cfg.constants_.wave_wall_score_cap_per_th, reqOk);
            readRequiredNum(wv, "spawn_interval_ticks", cfg.constants_.wave_spawn_interval_ticks, reqOk);
            if (wv.contains("spawn_edges") && wv["spawn_edges"].is_object()) {
                for (auto it = wv["spawn_edges"].begin(); it != wv["spawn_edges"].end(); ++it) {
                    Rect edge;
                    const auto& ev = it.value();
                    if (ev.contains("x") && ev["x"].is_array() && ev["x"].size() >= 2) {
                        edge.x0 = ev["x"][0].get<int32_t>();
                        edge.x1 = ev["x"][1].get<int32_t>();
                    }
                    if (ev.contains("y") && ev["y"].is_array() && ev["y"].size() >= 2) {
                        edge.y0 = ev["y"][0].get<int32_t>();
                        edge.y1 = ev["y"][1].get<int32_t>();
                    }
                    cfg.constants_.wave_spawn_edges[it.key()] = edge;
                }
            } else {
                reqOk = false;
            }
        } else {
            reqOk = false;
        }

        if (c.contains("ai") && c["ai"].is_object()) {
            const auto& ai = c["ai"];
            readRequiredNum(ai, "aggro_tiles", cfg.constants_.ai_aggro_tiles, reqOk);
            readRequiredNum(ai, "leash_tiles", cfg.constants_.ai_leash_tiles, reqOk);
            readRequiredNum(ai, "retarget_ticks", cfg.constants_.ai_retarget_ticks, reqOk);
            readRequiredNum(ai, "repath_ticks", cfg.constants_.ai_repath_ticks, reqOk);
            readRequiredNum(ai, "campaign_wake_tiles", cfg.constants_.ai_campaign_wake_tiles, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("xp") && c["xp"].is_object()) {
            const auto& xp = c["xp"];
            readRequiredNum(xp, "dmg_bp", cfg.constants_.xp_dmg_bp, reqOk);
            readRequiredNum(xp, "tank_bp", cfg.constants_.xp_tank_bp, reqOk);
            readRequiredNum(xp, "kill_base", cfg.constants_.xp_kill_base, reqOk);
            readRequiredNum(xp, "survival_base", cfg.constants_.xp_survival_base, reqOk);
            readRequiredNum(xp, "retreat_mult_bp", cfg.constants_.xp_retreat_mult_bp, reqOk);
            readRequiredNum(xp, "win_mult_bp", cfg.constants_.xp_win_mult_bp, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("barracks") && c["barracks"].is_object()) {
            const auto& br = c["barracks"];
            readRequiredNum(br, "housing_base", cfg.constants_.barracks_housing_base, reqOk);
            readRequiredNum(br, "housing_per_level", cfg.constants_.barracks_housing_per_level, reqOk);
            readRequiredNum(br, "queue_base", cfg.constants_.barracks_queue_base, reqOk);
            readRequiredNum(br, "train_speedup_bp_per_level", cfg.constants_.barracks_train_speedup_bp_per_level, reqOk);
        } else {
            reqOk = false;
        }

        if (c.contains("campaign") && c["campaign"].is_object()) {
            const auto& cm = c["campaign"];
            readRequiredNum(cm, "star1_pct_loot", cfg.constants_.campaign.star1_pct_loot, reqOk);
            readRequiredNum(cm, "star2_pct_loot", cfg.constants_.campaign.star2_pct_loot, reqOk);
            readRequiredNum(cm, "star3_pct_loot", cfg.constants_.campaign.star3_pct_loot, reqOk);
            readRequiredNum(cm, "replay_loot_bp", cfg.constants_.campaign.replay_loot_bp, reqOk);
            readRequiredNum(cm, "replay_window_sec", cfg.constants_.campaign.replay_window_sec, reqOk);
            if (cm.contains("replay_star_fraction_bp") && cm["replay_star_fraction_bp"].is_object()) {
                for (auto it = cm["replay_star_fraction_bp"].begin();
                     it != cm["replay_star_fraction_bp"].end(); ++it) {
                    int32_t starKey = 0;
                    if (parseInt32Strict(it.key(), starKey)) {
                        cfg.constants_.campaign.replay_star_fraction_bp[starKey] = it.value().get<int32_t>();
                    }
                }
            }
            if (cm.contains("replay_fatigue_bp") && cm["replay_fatigue_bp"].is_array()) {
                cfg.constants_.campaign.replay_fatigue_bp = parseInt32Array(cm["replay_fatigue_bp"]);
            }
        } else {
            reqOk = false;
        }

        if (c.contains("lan") && c["lan"].is_object()) {
            const auto& ln = c["lan"];
            readRequiredNum(ln, "snapshot_max_compressed_bytes", cfg.constants_.lan.snapshot_max_compressed_bytes, reqOk);
            readRequiredNum(ln, "snapshot_max_raw_bytes", cfg.constants_.lan.snapshot_max_raw_bytes, reqOk);
            readRequiredNum(ln, "shield_sec", cfg.constants_.lan.shield_sec, reqOk);
            readRequiredNum(ln, "peer_cooldown_sec", cfg.constants_.lan.peer_cooldown_sec, reqOk);
            readRequiredNum(ln, "chest_daily_cap", cfg.constants_.lan.chest_daily_cap, reqOk);
            readRequiredNum(ln, "chest_minutes_of_production", cfg.constants_.lan.chest_minutes_of_production, reqOk);
            readRequiredNum(ln, "chest_gold_per_star", cfg.constants_.lan.chest_gold_per_star, reqOk);
            readRequiredNum(ln, "connect_timeout_ms", cfg.constants_.lan.connect_timeout_ms, reqOk);
            readRequiredNum(ln, "read_timeout_ms", cfg.constants_.lan.read_timeout_ms, reqOk);
            readRequiredNum(ln, "result_ack_timeout_ms", cfg.constants_.lan.result_ack_timeout_ms, reqOk);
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
            if (b.contains("weapon") && b["weapon"].is_object()) {
                const auto& w = b["weapon"];
                def.weapon.has_weapon = true;
                def.weapon.damage = w.value("damage", 0);
                if (w.contains("atk_spd")) {
                    def.weapon.atk_spd_ms = static_cast<int32_t>(jsonDecimalScaled(w["atk_spd"], 1000, 1000));
                }
                if (w.contains("range")) {
                    def.weapon.range_mt = static_cast<int32_t>(jsonDecimalScaled(w["range"], 1000, 1000));
                }
                if (w.contains("min_range")) {
                    def.weapon.min_range_mt = static_cast<int32_t>(jsonDecimalScaled(w["min_range"], 1000, 0));
                }
                if (w.contains("splash_radius")) {
                    def.weapon.splash_radius_mt = static_cast<int32_t>(jsonDecimalScaled(w["splash_radius"], 1000, 0));
                }
                if (w.contains("armor_pierce")) {
                    def.weapon.armor_pierce_bp = static_cast<int32_t>(jsonDecimalScaled(w["armor_pierce"], 10000, 0));
                }
                def.weapon.targets = w.value("targets", "all");
                if (w.contains("proj_speed")) {
                    def.weapon.proj_speed_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(w["proj_speed"], 1000, 0));
                }
                def.weapon.dmg_scale = w.value("dmg_scale", "dmg_scale_bp");
            }
            cfg.buildings_by_name_[def.id] = def;
            cfg.building_names_by_id_[def.type_id] = def.id;
        }
    }

    if (j.contains("units") && j["units"].is_object()) {
        for (auto it = j["units"].begin(); it != j["units"].end(); ++it) {
            const auto& uv = it.value();
            UnitDef u;
            u.id = it.key();
            u.type_id = uv.value("type_id", 0);
            u.category = uv.value("category", "combat");
            u.has_levels = uv.value("has_levels", true);
            if (uv.contains("tags") && uv["tags"].is_array()) {
                for (const auto& tag : uv["tags"]) {
                    u.tags.push_back(tag.get<std::string>());
                }
            }
            u.base_hp = uv.value("base_hp", 0);
            u.base_dmg = uv.value("base_dmg", 0);
            if (uv.contains("atk_spd")) {
                u.atk_spd_ms = static_cast<int32_t>(jsonDecimalScaled(uv["atk_spd"], 1000, 1000));
            }
            if (uv.contains("range")) {
                u.range_mt = static_cast<int32_t>(jsonDecimalScaled(uv["range"], 1000, 1000));
            }
            if (uv.contains("move_spd")) {
                u.move_spd_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(uv["move_spd"], 1000, 2000));
            }
            if (uv.contains("armor")) {
                u.armor_bp = static_cast<int32_t>(jsonDecimalScaled(uv["armor"], 10000, 0));
            }
            u.threat_score = uv.value("threat_score", 0);
            u.housing = uv.value("housing", 1);
            u.unlock_barracks_lv = uv.value("unlock_barracks_lv", 1);
            if (uv.contains("train_cost")) {
                u.train_cost = parseCost(uv["train_cost"]);
            }
            u.train_time_sec = uv.value("train_time_sec", 0);
            if (uv.contains("proj_speed")) {
                u.proj_speed_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(uv["proj_speed"], 1000, 0));
            }
            if (uv.contains("bonus_vs_cavalry")) {
                u.bonus_vs_cavalry_bp = static_cast<int32_t>(jsonDecimalScaled(uv["bonus_vs_cavalry"], 10000, 10000));
            }
            if (uv.contains("bonus_vs_ranged")) {
                u.bonus_vs_ranged_bp = static_cast<int32_t>(jsonDecimalScaled(uv["bonus_vs_ranged"], 10000, 10000));
            }
            if (uv.contains("armor_pierce")) {
                u.armor_pierce_bp = static_cast<int32_t>(jsonDecimalScaled(uv["armor_pierce"], 10000, 0));
            }
            if (uv.contains("ranged_shield_block")) {
                u.ranged_shield_block_bp = static_cast<int32_t>(jsonDecimalScaled(uv["ranged_shield_block"], 10000, 0));
            }
            u.shield_arc_deg = uv.value("shield_arc_deg", 0);
            u.target_pref = uv.value("target_pref", "");
            cfg.units_by_name_[u.id] = u;
            cfg.unit_names_by_id_[u.type_id] = u.id;
        }
    }

    if (j.contains("hero") && j["hero"].is_object()) {
        const auto& h = j["hero"];
        cfg.hero_.type_id = h.value("type_id", 1);
        cfg.hero_.base_hp = h.value("base_hp", 850);
        cfg.hero_.base_dmg = h.value("base_dmg", 55);
        if (h.contains("atk_spd")) {
            cfg.hero_.atk_spd_ms = static_cast<int32_t>(jsonDecimalScaled(h["atk_spd"], 1000, 1100));
        }
        if (h.contains("range")) {
            cfg.hero_.range_mt = static_cast<int32_t>(jsonDecimalScaled(h["range"], 1000, 1200));
        }
        if (h.contains("move_spd")) {
            cfg.hero_.move_spd_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(h["move_spd"], 1000, 2400));
        }
        if (h.contains("armor")) {
            cfg.hero_.armor_bp = static_cast<int32_t>(jsonDecimalScaled(h["armor"], 10000, 3000));
        }
        cfg.hero_.xp_mult_bp = h.value("xp_mult_bp", 12500);
        cfg.hero_.threat_base = h.value("threat_base", 180);
        if (h.contains("tags") && h["tags"].is_array()) {
            for (const auto& tag : h["tags"]) {
                cfg.hero_.tags.push_back(tag.get<std::string>());
            }
        }
        if (h.contains("rally") && h["rally"].is_object()) {
            const auto& rl = h["rally"];
            cfg.hero_.rally_duration_ms = rl.value("duration_ms", 8000);
            if (rl.contains("radius")) {
                cfg.hero_.rally_radius_mt = static_cast<int32_t>(jsonDecimalScaled(rl["radius"], 1000, 6000));
            }
            cfg.hero_.rally_move_bonus_bp = rl.value("move_bonus_bp", 3000);
            cfg.hero_.rally_atk_speed_bonus_bp = rl.value("atk_speed_bonus_bp", 2000);
            cfg.hero_.rally_cooldown_ms = rl.value("cooldown_ms", 45000);
        }
        cfg.hero_.recovery_ko_sec = h.value("recovery_ko_sec", 600);
        cfg.hero_.recovery_full_heal_sec = h.value("recovery_full_heal_sec", 180);
        cfg.hero_.gold_to_xp = h.value("gold_to_xp", 20);
    }

    if (j.contains("monsters") && j["monsters"].is_object()) {
        for (auto it = j["monsters"].begin(); it != j["monsters"].end(); ++it) {
            const auto& mv = it.value();
            MonsterDef m;
            m.id = it.key();
            m.type_id = mv.value("type_id", 0);
            m.base_hp = mv.value("base_hp", 0);
            m.hp_mult_bp = mv.value("hp_mult_bp", 10000);
            m.base_dmg = mv.value("base_dmg", 0);
            if (mv.contains("atk_spd")) {
                m.atk_spd_ms = static_cast<int32_t>(jsonDecimalScaled(mv["atk_spd"], 1000, 1000));
            }
            if (mv.contains("range")) {
                m.range_mt = static_cast<int32_t>(jsonDecimalScaled(mv["range"], 1000, 1000));
            }
            if (mv.contains("move_spd")) {
                m.move_spd_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(mv["move_spd"], 1000, 2000));
            }
            if (mv.contains("armor")) {
                m.armor_bp = static_cast<int32_t>(jsonDecimalScaled(mv["armor"], 10000, 0));
            }
            m.threat_cost = mv.value("threat_cost", 0);
            m.earliest_wave = mv.value("earliest_wave", 1);
            m.xp_tier_mult_bp = mv.value("xp_tier_mult_bp", 10000);
            if (mv.contains("tags") && mv["tags"].is_array()) {
                for (const auto& tag : mv["tags"]) {
                    m.tags.push_back(tag.get<std::string>());
                }
            }
            if (mv.contains("proj_speed")) {
                m.proj_speed_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(mv["proj_speed"], 1000, 0));
            } else if (m.hasTag("ranged")) {
                // OQ-006: goblin_slinger omits proj_speed in game_config.json; default to archer speed (14 tiles/s).
                m.proj_speed_mt_per_sec = 14000;
            }
            if (mv.contains("wall_defense_mult")) {
                m.wall_defense_mult_bp = static_cast<int32_t>(jsonDecimalScaled(mv["wall_defense_mult"], 10000, 10000));
            }
            if (mv.contains("cleave_radius")) {
                m.cleave_radius_mt = static_cast<int32_t>(jsonDecimalScaled(mv["cleave_radius"], 1000, 0));
            }
            m.cleave_pct = mv.value("cleave_pct", 0);
            if (mv.contains("enrage") && mv["enrage"].is_object()) {
                const auto& en = mv["enrage"];
                m.enrage_below_hp_pct = en.value("below_hp_pct", 0);
                m.enrage_move_bonus_bp = en.value("move_bonus_bp", 0);
                m.enrage_atk_speed_bonus_bp = en.value("atk_speed_bonus_bp", 0);
            }
            if (mv.contains("burn") && mv["burn"].is_object()) {
                const auto& bn = mv["burn"];
                m.has_burn = true;
                if (bn.contains("radius")) {
                    m.burn_radius_mt = static_cast<int32_t>(jsonDecimalScaled(bn["radius"], 1000, 0));
                }
                m.burn_dps = bn.value("dps", 0);
                m.burn_duration_ms = bn.value("duration_ms", 0);
            }
            if (mv.contains("slam") && mv["slam"].is_object()) {
                const auto& sl = mv["slam"];
                m.has_slam = true;
                m.slam_every_ms = sl.value("every_ms", 0);
                if (sl.contains("radius")) {
                    m.slam_radius_mt = static_cast<int32_t>(jsonDecimalScaled(sl["radius"], 1000, 0));
                }
                m.slam_damage_pct = sl.value("damage_pct_of_dmg", 0);
            }
            cfg.monsters_by_name_[m.id] = m;
        }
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

    // Parse campaign_levels.json when provided
    const nlohmann::json campRoot = nlohmann::json::parse(campaignJson, nullptr, false);
    if (campRoot.is_object() && campRoot.contains("levels") && campRoot["levels"].is_array()) {
        for (const auto& lv : campRoot["levels"]) {
            if (!lv.is_object()) continue;
            CampaignLevelDef def;
            def.id = lv.value("id", 0);
            def.act = lv.value("act", 1);
            def.name = lv.value("name", "");
            def.recommended_th = lv.value("recommended_th", 1);
            def.difficulty_tier = lv.value("difficulty_tier", 1);
            def.is_boss = lv.value("is_boss", false);
            def.tent = lv.value("tent", "command_tent");
            if (lv.contains("structures") && lv["structures"].is_array()) {
                for (const auto& st : lv["structures"]) {
                    CampaignStructureSpec ss;
                    ss.type = st.value("type", "");
                    ss.level = st.value("level", 1);
                    ss.x = st.value("x", 0);
                    ss.y = st.value("y", 0);
                    def.structures.push_back(ss);
                }
            }
            if (lv.contains("walls") && lv["walls"].is_object()) {
                def.walls.level = lv["walls"].value("level", 0);
                if (lv["walls"].contains("tiles") && lv["walls"]["tiles"].is_array()) {
                    for (const auto& wt : lv["walls"]["tiles"]) {
                        if (wt.is_array() && wt.size() >= 2) {
                            def.walls.tiles.emplace_back(wt[0].get<int32_t>(), wt[1].get<int32_t>());
                        }
                    }
                }
            }
            if (lv.contains("monsters") && lv["monsters"].is_array()) {
                for (const auto& mn : lv["monsters"]) {
                    CampaignMonsterSpec ms;
                    ms.type = mn.value("type", "");
                    ms.level = mn.value("level", 1);
                    ms.x = mn.value("x", 0);
                    ms.y = mn.value("y", 0);
                    def.monsters.push_back(ms);
                }
            }
            if (lv.contains("first_clear_loot")) {
                def.first_clear_loot = parseCost(lv["first_clear_loot"]);
            }
            cfg.campaign_levels_.push_back(std::move(def));
        }
        std::sort(cfg.campaign_levels_.begin(), cfg.campaign_levels_.end(),
                  [](const CampaignLevelDef& a, const CampaignLevelDef& b) { return a.id < b.id; });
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

const BuildingDef* GameConfig::findBuildingByTypeId(int32_t typeId) const {
    const auto it = building_names_by_id_.find(typeId);
    if (it == building_names_by_id_.end()) {
        return nullptr;
    }
    return findBuilding(it->second);
}

const UnitDef* GameConfig::findUnit(const std::string& type) const {
    const auto it = units_by_name_.find(type);
    if (it == units_by_name_.end()) {
        return nullptr;
    }
    return &it->second;
}

const UnitDef* GameConfig::findUnitByTypeId(int32_t typeId) const {
    const auto it = unit_names_by_id_.find(typeId);
    if (it == unit_names_by_id_.end()) {
        return nullptr;
    }
    return findUnit(it->second);
}

const MonsterDef* GameConfig::findMonster(const std::string& type) const {
    const auto it = monsters_by_name_.find(type);
    if (it == monsters_by_name_.end()) {
        return nullptr;
    }
    return &it->second;
}

const CampaignLevelDef* GameConfig::findCampaignLevel(int32_t levelId) const {
    for (const auto& lv : campaign_levels_) {
        if (lv.id == levelId) {
            return &lv;
        }
    }
    return nullptr;
}

bool GameConfig::isWalkableTile(int32_t x, int32_t y) const {
    if (x < 0 || y < 0 || x >= constants_.map_w || y >= constants_.map_h) {
        return false;
    }
    const TerrainType t = tileAt(x, y);
    return t != TerrainType::Rock && t != TerrainType::Water;
}

int32_t GameConfig::scaledDefenseDmg(const std::string& type, int32_t level) const {
    const BuildingDef* def = findBuilding(type);
    if (!def || !def->weapon.has_weapon || level < 1 ||
        static_cast<size_t>(level) > tables_.dmg_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(def->weapon.damage, tables_.dmg_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledUnitHp(const std::string& type, int32_t level) const {
    const UnitDef* def = findUnit(type);
    if (!def || level < 1 || static_cast<size_t>(level) > tables_.hp_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(def->base_hp, tables_.hp_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledUnitDmg(const std::string& type, int32_t level) const {
    const UnitDef* def = findUnit(type);
    if (!def || level < 1 || static_cast<size_t>(level) > tables_.dmg_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(def->base_dmg, tables_.dmg_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledHeroHp(int32_t level) const {
    if (level < 1 || static_cast<size_t>(level) > tables_.hp_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(hero_.base_hp, tables_.hp_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledHeroDmg(int32_t level) const {
    if (level < 1 || static_cast<size_t>(level) > tables_.dmg_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(hero_.base_dmg, tables_.dmg_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledMonsterHp(const std::string& type, int32_t level) const {
    const MonsterDef* def = findMonster(type);
    if (!def || level < 1 || static_cast<size_t>(level) > tables_.hp_scale_bp.size()) {
        return 0;
    }
    const int64_t lv1Hp = mul_bp(def->base_hp, def->hp_mult_bp);
    return static_cast<int32_t>(mul_bp(lv1Hp, tables_.hp_scale_bp[static_cast<size_t>(level - 1)]));
}

int32_t GameConfig::scaledMonsterDmg(const std::string& type, int32_t level) const {
    const MonsterDef* def = findMonster(type);
    if (!def || level < 1 || static_cast<size_t>(level) > tables_.dmg_scale_bp.size()) {
        return 0;
    }
    return static_cast<int32_t>(mul_bp(def->base_dmg, tables_.dmg_scale_bp[static_cast<size_t>(level - 1)]));
}

int64_t GameConfig::cumulativeXpForLevel(int32_t level) const {
    if (level <= 1) {
        return 0;
    }
    int64_t total = 0;
    const int32_t transitions = std::min<int32_t>(level - 1, static_cast<int32_t>(tables_.xp_next.size()));
    for (int32_t i = 0; i < transitions; ++i) {
        total += tables_.xp_next[static_cast<size_t>(i)];
    }
    return total;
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
