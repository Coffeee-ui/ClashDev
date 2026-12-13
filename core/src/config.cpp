#include <clashdev/config.h>
#include <clashdev/math.h>
#include "json_helpers.h"
#include "sha256_internal.h"

#include <algorithm>
#include <nlohmann/json.hpp>

namespace clashdev {
namespace {

ResourceCost parseCost(const nlohmann::json& j, bool& ok) {
    ResourceCost c;
    if (!j.is_object()) {
        ok = false;
        return c;
    }
    if (!json_util::readOptInt64(j, "wood", c.wood, 0)) ok = false;
    if (!json_util::readOptInt64(j, "stone", c.stone, 0)) ok = false;
    if (!json_util::readOptInt64(j, "food", c.food, 0)) ok = false;
    if (!json_util::readOptInt64(j, "gold", c.gold, 0)) ok = false;
    return c;
}

std::vector<int32_t> parseInt32Array(const nlohmann::json& arr, bool& ok) {
    std::vector<int32_t> out;
    if (!arr.is_array()) {
        ok = false;
        return out;
    }
    out.reserve(arr.size());
    for (const auto& el : arr) {
        int32_t v = 0;
        if (!json_util::tryGetInt32(el, v)) {
            ok = false;
            return out;
        }
        out.push_back(v);
    }
    return out;
}

std::vector<int32_t> readInt32ArrayField(const nlohmann::json& obj, const char* key, bool& ok) {
    if (!obj.is_object() || !obj.contains(key)) {
        return {};
    }
    return parseInt32Array(obj[key], ok);
}

int64_t jsonDecimalScaled(const nlohmann::json& j, int64_t scale, int64_t fallback) {
    int64_t iv = 0;
    if (json_util::tryGetInt64(j, iv)) {
        return iv * scale;
    }
    if (j.is_number_float()) {
        int64_t out = 0;
        if (parseDecimalScaled(j.dump(), scale, out)) {
            return out;
        }
    }
    std::string sv;
    if (json_util::tryGetString(j, sv)) {
        int64_t out = 0;
        if (parseDecimalScaled(sv, scale, out)) {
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

bool readRequiredNum(const nlohmann::json& obj, const char* key, int32_t& out, bool& ok) {
    if (!obj.is_object() || !obj.contains(key) || !json_util::tryGetInt32(obj[key], out)) {
        ok = false;
        return false;
    }
    return true;
}

bool readRequiredNum(const nlohmann::json& obj, const char* key, int64_t& out, bool& ok) {
    if (!obj.is_object() || !obj.contains(key) || !json_util::tryGetInt64(obj[key], out)) {
        ok = false;
        return false;
    }
    return true;
}

Rect parseRect(const nlohmann::json& arr, bool& ok) {
    Rect r;
    if (!arr.is_array() || arr.size() != 4 ||
        !json_util::tryGetInt32(arr[0], r.x0) ||
        !json_util::tryGetInt32(arr[1], r.y0) ||
        !json_util::tryGetInt32(arr[2], r.x1) ||
        !json_util::tryGetInt32(arr[3], r.y1)) {
        ok = false;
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
                    int32_t pct = 0;
                    if (!json_util::tryGetInt32(it.value(), pct)) {
                        reqOk = false;
                        break;
                    }
                    cfg.constants_.wave_mid_share_pct[it.key()] = pct;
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
                    if (!ev.is_object()) {
                        reqOk = false;
                        break;
                    }
                    if (ev.contains("x") && ev["x"].is_array() && ev["x"].size() >= 2) {
                        if (!json_util::tryGetInt32(ev["x"][0], edge.x0) ||
                            !json_util::tryGetInt32(ev["x"][1], edge.x1)) {
                            reqOk = false;
                        }
                    }
                    if (ev.contains("y") && ev["y"].is_array() && ev["y"].size() >= 2) {
                        if (!json_util::tryGetInt32(ev["y"][0], edge.y0) ||
                            !json_util::tryGetInt32(ev["y"][1], edge.y1)) {
                            reqOk = false;
                        }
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
                    int32_t fracBp = 0;
                    if (parseInt32Strict(it.key(), starKey)) {
                        if (!json_util::tryGetInt32(it.value(), fracBp)) {
                            reqOk = false;
                            break;
                        }
                        cfg.constants_.campaign.replay_star_fraction_bp[starKey] = fracBp;
                    }
                }
            }
            if (cm.contains("replay_fatigue_bp")) {
                cfg.constants_.campaign.replay_fatigue_bp = parseInt32Array(cm["replay_fatigue_bp"], reqOk);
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
                    cfg.constants_.worker_hire_cost[it.key()] = parseCost(it.value(), reqOk);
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

        if (c.contains("raid")) {
            if (!c["raid"].is_object()) {
                reqOk = false;
            } else {
                const auto& rd = c["raid"];
                if (rd.contains("bds_scores")) {
                    if (!rd["bds_scores"].is_object()) {
                        reqOk = false;
                    } else {
                        const auto& bs = rd["bds_scores"];
                        if (!json_util::readOptInt32(bs, "th_base", cfg.constants_.raid_bds_th_base, cfg.constants_.raid_bds_th_base)) reqOk = false;
                        if (!json_util::readOptInt32(bs, "archer_tower", cfg.constants_.raid_bds_archer_tower, cfg.constants_.raid_bds_archer_tower)) reqOk = false;
                        if (!json_util::readOptInt32(bs, "cannon", cfg.constants_.raid_bds_cannon, cfg.constants_.raid_bds_cannon)) reqOk = false;
                        if (!json_util::readOptInt32(bs, "mortar", cfg.constants_.raid_bds_mortar, cfg.constants_.raid_bds_mortar)) reqOk = false;
                        if (!json_util::readOptInt32(bs, "wall_base", cfg.constants_.raid_bds_wall_base, cfg.constants_.raid_bds_wall_base)) reqOk = false;
                    }
                }
                if (rd.contains("wave_budget")) {
                    if (!rd["wave_budget"].is_object()) {
                        reqOk = false;
                    } else {
                        const auto& wb = rd["wave_budget"];
                        if (!json_util::readOptInt32(wb, "base_bp", cfg.constants_.wave_budget_base_bp, cfg.constants_.wave_budget_base_bp)) reqOk = false;
                        if (!json_util::readOptInt32(wb, "step_bp", cfg.constants_.wave_budget_step_bp, cfg.constants_.wave_budget_step_bp)) reqOk = false;
                        if (!json_util::readOptInt32(wb, "boss_mult_bp", cfg.constants_.wave_budget_boss_mult_bp, cfg.constants_.wave_budget_boss_mult_bp)) reqOk = false;
                        if (!json_util::readOptInt32(wb, "boss_every_waves", cfg.constants_.wave_boss_every_waves, cfg.constants_.wave_boss_every_waves)) reqOk = false;
                        if (!json_util::readOptInt32(wb, "slope_max_wave", cfg.constants_.wave_budget_slope_max_wave, cfg.constants_.wave_budget_slope_max_wave)) reqOk = false;
                    }
                }
            }
        }

        if (c.contains("limits")) {
            if (!c["limits"].is_object()) {
                reqOk = false;
            } else {
                const auto& lm = c["limits"];
                if (!json_util::readOptInt32(lm, "wall_batch_max", cfg.constants_.wall_batch_max, cfg.constants_.wall_batch_max)) reqOk = false;
                if (!json_util::readOptInt32(lm, "train_batch_max", cfg.constants_.train_batch_max, cfg.constants_.train_batch_max)) reqOk = false;
            }
        }
    } else {
        reqOk = false;
    }

    if (j.contains("tables") && j["tables"].is_object()) {
        const auto& t = j["tables"];
        cfg.tables_.hp_scale_bp = readInt32ArrayField(t, "hp_scale_bp", reqOk);
        cfg.tables_.dmg_scale_bp = readInt32ArrayField(t, "dmg_scale_bp", reqOk);
        cfg.tables_.wall_hp_scale_bp = readInt32ArrayField(t, "wall_hp_scale_bp", reqOk);
        cfg.tables_.bds_defense_bp = readInt32ArrayField(t, "bds_defense_bp", reqOk);
        cfg.tables_.bds_wall_bp = readInt32ArrayField(t, "bds_wall_bp", reqOk);
        cfg.tables_.bds_unit_bp = readInt32ArrayField(t, "bds_unit_bp", reqOk);
        cfg.tables_.bds_hero_bp = readInt32ArrayField(t, "bds_hero_bp", reqOk);
        cfg.tables_.cost_scale_bp = readInt32ArrayField(t, "cost_scale_bp", reqOk);
        cfg.tables_.time_scale_milli = readInt32ArrayField(t, "time_scale_milli", reqOk);
        cfg.tables_.xp_next = readInt32ArrayField(t, "xp_next", reqOk);
        cfg.tables_.builder_speed_bp = readInt32ArrayField(t, "builder_speed_bp", reqOk);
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
            cfg.starter_.resources = parseCost(s["resources"], reqOk);
        }
        if (s.contains("buildings") && s["buildings"].is_array()) {
            for (const auto& item : s["buildings"]) {
                if (item.is_array() && item.size() >= 3) {
                    StarterBuildingSpec spec;
                    if (!json_util::tryGetString(item[0], spec.type) ||
                        !json_util::tryGetInt32(item[1], spec.x) ||
                        !json_util::tryGetInt32(item[2], spec.y)) {
                        reqOk = false;
                        break;
                    }
                    cfg.starter_.buildings.push_back(spec);
                } else {
                    reqOk = false;
                }
            }
        }
        if (s.contains("ancient_gold_mine") && s["ancient_gold_mine"].is_object()) {
            const auto& gm = s["ancient_gold_mine"];
            if (!json_util::readOptInt32(gm, "x", cfg.starter_.gold_mine_x, 0)) reqOk = false;
            if (!json_util::readOptInt32(gm, "y", cfg.starter_.gold_mine_y, 0)) reqOk = false;
            if (!json_util::readOptString(gm, "state", cfg.starter_.gold_mine_state, "ruined")) reqOk = false;
        }
        if (s.contains("army") && s["army"].is_object()) {
            for (auto it = s["army"].begin(); it != s["army"].end(); ++it) {
                StarterArmySpec spec;
                spec.type = it.key();
                if (!json_util::tryGetInt32(it.value(), spec.count)) {
                    reqOk = false;
                    break;
                }
                cfg.starter_.army.push_back(spec);
            }
        }
        if (s.contains("workers") && s["workers"].is_array()) {
            for (const auto& w : s["workers"]) {
                if (w.is_array() && w.size() >= 3) {
                    StarterWorkerSpec spec;
                    if (!json_util::tryGetString(w[0], spec.type) ||
                        !json_util::tryGetInt32(w[1], spec.level) ||
                        !json_util::tryGetString(w[2], spec.building_type)) {
                        reqOk = false;
                        break;
                    }
                    cfg.starter_.workers.push_back(spec);
                } else {
                    reqOk = false;
                }
            }
        }
        if (!json_util::readOptBool(s, "tutorial_free_archer_tower", cfg.starter_.tutorial_free_archer_tower, false)) {
            reqOk = false;
        }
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
                    int32_t v = 0;
                    if (!json_util::tryGetInt32(kv.value(), v)) {
                        reqOk = false;
                        continue;
                    }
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
            } else {
                reqOk = false;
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
            if (!b.is_object()) {
                reqOk = false;
                continue;
            }
            BuildingDef def;
            def.id = it.key();
            if (!json_util::readOptInt32(b, "type_id", def.type_id, 0)) reqOk = false;
            if (b.contains("footprint") && b["footprint"].is_array() && b["footprint"].size() >= 2) {
                if (!json_util::tryGetInt32(b["footprint"][0], def.width) ||
                    !json_util::tryGetInt32(b["footprint"][1], def.height)) {
                    reqOk = false;
                }
            }
            if (!json_util::readOptInt32(b, "base_hp", def.base_hp, 0)) reqOk = false;
            if (!json_util::readOptBool(b, "has_levels", def.has_levels, false)) reqOk = false;
            if (b.contains("tags") && b["tags"].is_array()) {
                for (const auto& tag : b["tags"]) {
                    std::string ts;
                    if (!json_util::tryGetString(tag, ts)) {
                        reqOk = false;
                        break;
                    }
                    def.tags.push_back(std::move(ts));
                }
            }
            if (b.contains("base_cost")) {
                def.base_cost = parseCost(b["base_cost"], reqOk);
            }
            if (!json_util::readOptInt32(b, "base_time_sec", def.base_time_sec, 0)) reqOk = false;
            if (!json_util::readOptString(b, "hp_scale", def.hp_scale, "hp_scale_bp")) reqOk = false;
            if (b.contains("rebuild") && b["rebuild"].is_object()) {
                def.has_rebuild = true;
                if (b["rebuild"].contains("cost")) {
                    def.rebuild_cost = parseCost(b["rebuild"]["cost"], reqOk);
                }
                if (!json_util::readOptInt32(b["rebuild"], "time_sec", def.rebuild_time_sec, 0)) reqOk = false;
            }
            if (!json_util::readOptInt32(b, "invulnerable_floor_hp", def.invulnerable_floor_hp, 0)) reqOk = false;
            if (b.contains("weapon") && b["weapon"].is_object()) {
                const auto& w = b["weapon"];
                def.weapon.has_weapon = true;
                if (!json_util::readOptInt32(w, "damage", def.weapon.damage, 0)) reqOk = false;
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
                if (!json_util::readOptInt32(w, "inner_splash_radius_mt", def.weapon.inner_splash_radius_mt, 1000)) reqOk = false;
                if (!json_util::readOptInt32(w, "outer_falloff_bp", def.weapon.outer_falloff_bp, 5000)) reqOk = false;
                if (!json_util::readOptInt32(w, "knockback_max_armor_bp", def.weapon.knockback_max_armor_bp, 1500)) reqOk = false;
                if (!json_util::readOptInt32(w, "knockback_ticks", def.weapon.knockback_ticks, 6)) reqOk = false;
                if (w.contains("armor_pierce")) {
                    def.weapon.armor_pierce_bp = static_cast<int32_t>(jsonDecimalScaled(w["armor_pierce"], 10000, 0));
                }
                if (!json_util::readOptString(w, "targets", def.weapon.targets, "all")) reqOk = false;
                if (w.contains("proj_speed")) {
                    def.weapon.proj_speed_mt_per_sec = static_cast<int32_t>(jsonDecimalScaled(w["proj_speed"], 1000, 0));
                }
                if (!json_util::readOptString(w, "dmg_scale", def.weapon.dmg_scale, "dmg_scale_bp")) reqOk = false;
            }
            cfg.buildings_by_name_[def.id] = def;
            cfg.building_names_by_id_[def.type_id] = def.id;
        }
    }

    if (j.contains("units") && j["units"].is_object()) {
        for (auto it = j["units"].begin(); it != j["units"].end(); ++it) {
            const auto& uv = it.value();
            if (!uv.is_object()) {
                reqOk = false;
                continue;
            }
            UnitDef u;
            u.id = it.key();
            if (!json_util::readOptInt32(uv, "type_id", u.type_id, 0)) reqOk = false;
            if (!json_util::readOptString(uv, "category", u.category, "combat")) reqOk = false;
            if (!json_util::readOptBool(uv, "has_levels", u.has_levels, true)) reqOk = false;
            if (uv.contains("tags") && uv["tags"].is_array()) {
                for (const auto& tag : uv["tags"]) {
                    std::string ts;
                    if (!json_util::tryGetString(tag, ts)) {
                        reqOk = false;
                        break;
                    }
                    u.tags.push_back(std::move(ts));
                }
            }
            if (!json_util::readOptInt32(uv, "base_hp", u.base_hp, 0)) reqOk = false;
            if (!json_util::readOptInt32(uv, "base_dmg", u.base_dmg, 0)) reqOk = false;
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
            if (!json_util::readOptInt32(uv, "threat_score", u.threat_score, 0)) reqOk = false;
            if (!json_util::readOptInt32(uv, "housing", u.housing, 1)) reqOk = false;
            if (!json_util::readOptInt32(uv, "unlock_barracks_lv", u.unlock_barracks_lv, 1)) reqOk = false;
            if (uv.contains("train_cost")) {
                u.train_cost = parseCost(uv["train_cost"], reqOk);
            }
            if (!json_util::readOptInt32(uv, "train_time_sec", u.train_time_sec, 0)) reqOk = false;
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
            if (!json_util::readOptInt32(uv, "shield_arc_deg", u.shield_arc_deg, 0)) reqOk = false;
            if (!json_util::readOptString(uv, "target_pref", u.target_pref, "")) reqOk = false;
            cfg.units_by_name_[u.id] = u;
            cfg.unit_names_by_id_[u.type_id] = u.id;
        }
    }

    if (j.contains("hero") && j["hero"].is_object()) {
        const auto& h = j["hero"];
        if (!json_util::readOptInt32(h, "type_id", cfg.hero_.type_id, 1)) reqOk = false;
        if (!json_util::readOptInt32(h, "base_hp", cfg.hero_.base_hp, 850)) reqOk = false;
        if (!json_util::readOptInt32(h, "base_dmg", cfg.hero_.base_dmg, 55)) reqOk = false;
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
        if (!json_util::readOptInt32(h, "xp_mult_bp", cfg.hero_.xp_mult_bp, 12500)) reqOk = false;
        if (!json_util::readOptInt32(h, "threat_base", cfg.hero_.threat_base, 180)) reqOk = false;
        if (h.contains("tags") && h["tags"].is_array()) {
            for (const auto& tag : h["tags"]) {
                std::string ts;
                if (!json_util::tryGetString(tag, ts)) {
                    reqOk = false;
                    break;
                }
                cfg.hero_.tags.push_back(std::move(ts));
            }
        }
        if (h.contains("rally") && h["rally"].is_object()) {
            const auto& rl = h["rally"];
            if (!json_util::readOptInt32(rl, "duration_ms", cfg.hero_.rally_duration_ms, 8000)) reqOk = false;
            if (rl.contains("radius")) {
                cfg.hero_.rally_radius_mt = static_cast<int32_t>(jsonDecimalScaled(rl["radius"], 1000, 6000));
            }
            if (!json_util::readOptInt32(rl, "move_bonus_bp", cfg.hero_.rally_move_bonus_bp, 3000)) reqOk = false;
            if (!json_util::readOptInt32(rl, "atk_speed_bonus_bp", cfg.hero_.rally_atk_speed_bonus_bp, 2000)) reqOk = false;
            if (!json_util::readOptInt32(rl, "cooldown_ms", cfg.hero_.rally_cooldown_ms, 45000)) reqOk = false;
        }
        if (!json_util::readOptInt32(h, "recovery_ko_sec", cfg.hero_.recovery_ko_sec, 600)) reqOk = false;
        if (!json_util::readOptInt32(h, "recovery_full_heal_sec", cfg.hero_.recovery_full_heal_sec, 180)) reqOk = false;
        if (!json_util::readOptInt32(h, "gold_to_xp", cfg.hero_.gold_to_xp, 20)) reqOk = false;
    }

    if (j.contains("monsters") && j["monsters"].is_object()) {
        for (auto it = j["monsters"].begin(); it != j["monsters"].end(); ++it) {
            const auto& mv = it.value();
            if (!mv.is_object()) {
                reqOk = false;
                continue;
            }
            MonsterDef m;
            m.id = it.key();
            if (!json_util::readOptInt32(mv, "type_id", m.type_id, 0)) reqOk = false;
            if (!json_util::readOptInt32(mv, "base_hp", m.base_hp, 0)) reqOk = false;
            if (!json_util::readOptInt32(mv, "hp_mult_bp", m.hp_mult_bp, 10000)) reqOk = false;
            if (!json_util::readOptInt32(mv, "base_dmg", m.base_dmg, 0)) reqOk = false;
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
            if (!json_util::readOptInt32(mv, "threat_cost", m.threat_cost, 0)) reqOk = false;
            if (!json_util::readOptInt32(mv, "earliest_wave", m.earliest_wave, 1)) reqOk = false;
            if (!json_util::readOptInt32(mv, "xp_tier_mult_bp", m.xp_tier_mult_bp, 10000)) reqOk = false;
            if (mv.contains("tags") && mv["tags"].is_array()) {
                for (const auto& tag : mv["tags"]) {
                    std::string ts;
                    if (!json_util::tryGetString(tag, ts)) {
                        reqOk = false;
                        break;
                    }
                    m.tags.push_back(std::move(ts));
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
            if (!json_util::readOptInt32(mv, "cleave_pct", m.cleave_pct, 0)) reqOk = false;
            if (mv.contains("enrage") && mv["enrage"].is_object()) {
                const auto& en = mv["enrage"];
                if (!json_util::readOptInt32(en, "below_hp_pct", m.enrage_below_hp_pct, 0)) reqOk = false;
                if (!json_util::readOptInt32(en, "move_bonus_bp", m.enrage_move_bonus_bp, 0)) reqOk = false;
                if (!json_util::readOptInt32(en, "atk_speed_bonus_bp", m.enrage_atk_speed_bonus_bp, 0)) reqOk = false;
            }
            if (mv.contains("burn") && mv["burn"].is_object()) {
                const auto& bn = mv["burn"];
                m.has_burn = true;
                if (bn.contains("radius")) {
                    m.burn_radius_mt = static_cast<int32_t>(jsonDecimalScaled(bn["radius"], 1000, 0));
                }
                if (!json_util::readOptInt32(bn, "dps", m.burn_dps, 0)) reqOk = false;
                if (!json_util::readOptInt32(bn, "duration_ms", m.burn_duration_ms, 0)) reqOk = false;
            }
            if (mv.contains("slam") && mv["slam"].is_object()) {
                const auto& sl = mv["slam"];
                m.has_slam = true;
                if (!json_util::readOptInt32(sl, "every_ms", m.slam_every_ms, 0)) reqOk = false;
                if (sl.contains("radius")) {
                    m.slam_radius_mt = static_cast<int32_t>(jsonDecimalScaled(sl["radius"], 1000, 0));
                }
                if (!json_util::readOptInt32(sl, "damage_pct_of_dmg", m.slam_damage_pct, 0)) reqOk = false;
            }
            cfg.monsters_by_name_[m.id] = m;
        }
    }

    if (j.contains("crests") && j["crests"].is_array()) {
        for (const auto& c : j["crests"]) {
            std::string cs;
            if (!json_util::tryGetString(c, cs)) {
                reqOk = false;
                break;
            }
            cfg.crests_.push_back(std::move(cs));
        }
    }
    if (j.contains("emotes") && j["emotes"].is_array()) {
        for (const auto& e : j["emotes"]) {
            std::string es;
            if (!json_util::tryGetString(e, es)) {
                reqOk = false;
                break;
            }
            cfg.emotes_.push_back(std::move(es));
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
                paintRect(cfg.terrain_grid_, w, h, parseRect(r, reqOk), TerrainType::Forest, false);
            }
        }
        if (ter.contains("rock") && ter["rock"].is_array()) {
            for (const auto& r : ter["rock"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r, reqOk), TerrainType::Rock, false);
            }
        }
        if (ter.contains("shore") && ter["shore"].is_array()) {
            for (const auto& r : ter["shore"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r, reqOk), TerrainType::Shore, false);
            }
        }
        if (ter.contains("water") && ter["water"].is_array()) {
            for (const auto& r : ter["water"]) {
                paintRect(cfg.terrain_grid_, w, h, parseRect(r, reqOk), TerrainType::Water, true, TerrainType::Shore);
            }
        }
        if (ter.contains("gold_vein_reserved")) {
            paintRect(cfg.terrain_grid_, w, h, parseRect(ter["gold_vein_reserved"], reqOk), TerrainType::GoldVein, false);
        }
        if (ter.contains("grass_buildable")) {
            paintRect(cfg.terrain_grid_, w, h, parseRect(ter["grass_buildable"], reqOk), TerrainType::Grass, false);
        }
    }

    // Parse campaign_levels.json when provided
    const nlohmann::json campRoot = nlohmann::json::parse(campaignJson, nullptr, false);
    if (campRoot.is_object() && campRoot.contains("levels") && campRoot["levels"].is_array()) {
        for (const auto& lv : campRoot["levels"]) {
            if (!lv.is_object()) continue;
            CampaignLevelDef def;
            if (!json_util::readOptInt32(lv, "id", def.id, 0)) reqOk = false;
            if (!json_util::readOptInt32(lv, "act", def.act, 1)) reqOk = false;
            if (!json_util::readOptString(lv, "name", def.name, "")) reqOk = false;
            if (!json_util::readOptInt32(lv, "recommended_th", def.recommended_th, 1)) reqOk = false;
            if (!json_util::readOptInt32(lv, "difficulty_tier", def.difficulty_tier, 1)) reqOk = false;
            if (!json_util::readOptBool(lv, "is_boss", def.is_boss, false)) reqOk = false;
            if (!json_util::readOptString(lv, "tent", def.tent, "command_tent")) reqOk = false;
            if (lv.contains("structures") && lv["structures"].is_array()) {
                for (const auto& st : lv["structures"]) {
                    if (!st.is_object()) {
                        reqOk = false;
                        continue;
                    }
                    CampaignStructureSpec ss;
                    if (!json_util::readOptString(st, "type", ss.type, "")) reqOk = false;
                    if (!json_util::readOptInt32(st, "level", ss.level, 1)) reqOk = false;
                    if (!json_util::readOptInt32(st, "x", ss.x, 0)) reqOk = false;
                    if (!json_util::readOptInt32(st, "y", ss.y, 0)) reqOk = false;
                    def.structures.push_back(ss);
                }
            }
            if (lv.contains("walls") && lv["walls"].is_object()) {
                if (!json_util::readOptInt32(lv["walls"], "level", def.walls.level, 0)) reqOk = false;
                if (lv["walls"].contains("tiles") && lv["walls"]["tiles"].is_array()) {
                    for (const auto& wt : lv["walls"]["tiles"]) {
                        if (wt.is_array() && wt.size() >= 2) {
                            int32_t wx = 0, wy = 0;
                            if (!json_util::tryGetInt32(wt[0], wx) || !json_util::tryGetInt32(wt[1], wy)) {
                                reqOk = false;
                            } else {
                                def.walls.tiles.emplace_back(wx, wy);
                            }
                        } else {
                            reqOk = false;
                        }
                    }
                }
            }
            if (lv.contains("monsters") && lv["monsters"].is_array()) {
                for (const auto& mn : lv["monsters"]) {
                    if (!mn.is_object()) {
                        reqOk = false;
                        continue;
                    }
                    CampaignMonsterSpec ms;
                    if (!json_util::readOptString(mn, "type", ms.type, "")) reqOk = false;
                    if (!json_util::readOptInt32(mn, "level", ms.level, 1)) reqOk = false;
                    if (!json_util::readOptInt32(mn, "x", ms.x, 0)) reqOk = false;
                    if (!json_util::readOptInt32(mn, "y", ms.y, 0)) reqOk = false;
                    def.monsters.push_back(ms);
                }
            }
            if (lv.contains("first_clear_loot")) {
                def.first_clear_loot = parseCost(lv["first_clear_loot"], reqOk);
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
