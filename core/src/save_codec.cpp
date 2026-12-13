#include <clashdev/save_codec.h>
#include <clashdev/math.h>
#include "sha256_internal.h"

#include <algorithm>

namespace clashdev {
namespace {

bool parseUint64Strict(const std::string& s, uint64_t& out) {
    if (s.empty()) return false;
    uint64_t val = 0;
    for (char c : s) {
        if (c < '0' || c > '9') return false;
        const uint64_t d = static_cast<uint64_t>(c - '0');
        if (val > (UINT64_MAX - d) / 10ULL) return false;
        val = val * 10ULL + d;
    }
    out = val;
    return true;
}

int64_t parseJsonMilli(const nlohmann::json& j, int64_t fallback = 0) {
    if (j.is_number_integer()) {
        return j.get<int64_t>() * 1000;
    }
    if (j.is_number_float()) {
        int64_t out = 0;
        if (parseDecimalScaled(j.dump(), 1000, out)) {
            return out;
        }
    }
    if (j.is_string()) {
        int64_t out = 0;
        if (parseDecimalScaled(j.get<std::string>(), 1000, out)) {
            return out;
        }
    }
    return fallback;
}

ResourceBundle parseBundle(const nlohmann::json& j) {
    ResourceBundle b;
    if (!j.is_object()) {
        return b;
    }
    b.wood = j.value("wood", int64_t{0});
    b.stone = j.value("stone", int64_t{0});
    b.food = j.value("food", int64_t{0});
    b.gold = j.value("gold", int64_t{0});
    return b;
}

nlohmann::json bundleToJson(const ResourceBundle& b) {
    return nlohmann::json{
        {"wood", b.wood},
        {"stone", b.stone},
        {"food", b.food},
        {"gold", b.gold}
    };
}

bool isHex64(const std::string& s) {
    if (s.size() != 64) {
        return false;
    }
    for (char c : s) {
        const bool ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
        if (!ok) {
            return false;
        }
    }
    return true;
}

std::string toLowerAscii(std::string s) {
    for (char& c : s) {
        if (c >= 'A' && c <= 'Z') {
            c = static_cast<char>(c - 'A' + 'a');
        }
    }
    return s;
}

bool replaceChecksumInText(std::string& text, const std::string& expectedHex, const std::string& replacement) {
    // Locate `"checksum"` key in meta and replace its 64-char string value.
    size_t searchPos = 0;
    while (true) {
        const size_t keyPos = text.find("\"checksum\"", searchPos);
        if (keyPos == std::string::npos) {
            return false;
        }
        size_t pos = keyPos + 10;
        while (pos < text.size() && (text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\r' || text[pos] == '\n')) {
            ++pos;
        }
        if (pos >= text.size() || text[pos] != ':') {
            searchPos = keyPos + 10;
            continue;
        }
        ++pos;
        while (pos < text.size() && (text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\r' || text[pos] == '\n')) {
            ++pos;
        }
        if (pos >= text.size() || text[pos] != '"') {
            searchPos = keyPos + 10;
            continue;
        }
        const size_t valStart = pos + 1;
        const size_t valEnd = text.find('"', valStart);
        if (valEnd == std::string::npos || (valEnd - valStart) != 64 || replacement.size() != 64) {
            return false;
        }
        const std::string found = text.substr(valStart, 64);
        if (toLowerAscii(found) != toLowerAscii(expectedHex)) {
            searchPos = keyPos + 10;
            continue;
        }
        text.replace(valStart, 64, replacement);
        return true;
    }
}

nlohmann::json offlineSummaryToJson(const OfflineSummary& s) {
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

OfflineSummary offlineSummaryFromJson(const nlohmann::json& j) {
    OfflineSummary s;
    if (!j.is_object()) {
        return s;
    }
    s.dt_raw_sec = j.value("dt_raw_sec", int64_t{0});
    s.show_modal = j.value("show_modal", false);
    if (j.contains("gained") && j["gained"].is_object()) {
        const auto& g = j["gained"];
        s.gained.wood_milli = g.value("wood_milli", int64_t{0});
        s.gained.stone_milli = g.value("stone_milli", int64_t{0});
        s.gained.food_milli = g.value("food_milli", int64_t{0});
        s.gained.gold_milli = g.value("gold_milli", int64_t{0});
    }
    if (j.contains("finished_buildings") && j["finished_buildings"].is_array()) {
        for (const auto& item : j["finished_buildings"]) {
            s.finished_buildings.push_back(item.get<std::string>());
        }
    }
    s.troops_trained = j.value("troops_trained", 0);
    s.troops_healed = j.value("troops_healed", 0);
    s.workers_upgraded = j.value("workers_upgraded", 0);
    s.raid_ready = j.value("raid_ready", false);
    return s;
}

}  // namespace

nlohmann::json SaveMigrator::migrate(const nlohmann::json& raw, ErrorCode* outErr) {
    if (!raw.is_object()) {
        if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
        return nlohmann::json{};
    }

    int32_t version = 0;
    if (raw.contains("meta") && raw["meta"].is_object() && raw["meta"].contains("save_version")) {
        if (!raw["meta"]["save_version"].is_number_integer()) {
            if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
            return nlohmann::json{};
        }
        version = raw["meta"]["save_version"].get<int32_t>();
    } else if (raw.contains("resources") && raw["resources"].is_object() && raw["resources"].contains("wood_milli")) {
        version = 1;
    } else {
        version = 0;
    }

    if (version < 0) {
        if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
        return nlohmann::json{};
    }
    if (version > 1) {
        if (outErr) *outErr = ErrorCode::ERR_SAVE_TOO_NEW;
        return nlohmann::json{};
    }

    nlohmann::json out = raw;
    if (version == 0) {
        // Migrate v0 -> v1 (SPEC §26.3)
        nlohmann::json meta = out.contains("meta") && out["meta"].is_object()
                                  ? out["meta"]
                                  : nlohmann::json::object();
        meta["save_version"] = 1;
        if (!meta.contains("schema_version")) meta["schema_version"] = 1;
        if (!meta.contains("engine_version")) meta["engine_version"] = 1;
        if (!meta.contains("player_id")) meta["player_id"] = "00000000-0000-4000-8000-000000000000";
        if (!meta.contains("chief_name")) meta["chief_name"] = "Chief";
        if (!meta.contains("village_name")) meta["village_name"] = "Village";
        if (!meta.contains("crest_id")) meta["crest_id"] = "shield_01";
        if (!meta.contains("lan_enabled")) meta["lan_enabled"] = false;
        if (!meta.contains("created_epoch_ms")) meta["created_epoch_ms"] = 0;
        if (!meta.contains("last_saved_epoch_ms")) meta["last_saved_epoch_ms"] = 0;
        if (!meta.contains("last_elapsed_realtime_ms")) meta["last_elapsed_realtime_ms"] = 0;
        if (!meta.contains("boot_count")) meta["boot_count"] = -1;
        if (!meta.contains("checksum")) meta["checksum"] = std::string(64, '0');
        out["meta"] = meta;

        if (!out.contains("settings") || !out["settings"].is_object()) {
            out["settings"] = {
                {"sfx_volume", 80},
                {"music_volume", 60},
                {"haptics", true},
                {"colorblind", false},
                {"text_scale", 100},
                {"auto_update_check", true}
            };
        }
        if (!out.contains("tutorial") || !out["tutorial"].is_object()) {
            out["tutorial"] = {{"completed", false}, {"step", 0}};
        }
        if (!out.contains("rng") || !out["rng"].is_object()) {
            out["rng"] = {{"next_entity_id", 1}, {"state", "1"}};
        }
        if (!out.contains("town_hall_level")) {
            out["town_hall_level"] = 1;
        }

        const nlohmann::json oldRes = out.contains("resources") && out["resources"].is_object()
                                          ? out["resources"]
                                          : nlohmann::json::object();
        nlohmann::json newRes = nlohmann::json::object();
        newRes["wood_milli"] = oldRes.contains("wood_milli") ? oldRes["wood_milli"].get<int64_t>()
                                                            : (oldRes.contains("wood") ? parseJsonMilli(oldRes["wood"]) : 0);
        newRes["stone_milli"] = oldRes.contains("stone_milli") ? oldRes["stone_milli"].get<int64_t>()
                                                               : (oldRes.contains("stone") ? parseJsonMilli(oldRes["stone"]) : 0);
        newRes["food_milli"] = oldRes.contains("food_milli") ? oldRes["food_milli"].get<int64_t>()
                                                             : (oldRes.contains("food") ? parseJsonMilli(oldRes["food"]) : 0);
        newRes["gold_milli"] = oldRes.contains("gold_milli") ? oldRes["gold_milli"].get<int64_t>()
                                                             : (oldRes.contains("gold") ? parseJsonMilli(oldRes["gold"]) : 0);
        newRes["wood_rem"] = oldRes.value("wood_rem", int64_t{0});
        newRes["stone_rem"] = oldRes.value("stone_rem", int64_t{0});
        newRes["food_rem"] = oldRes.value("food_rem", int64_t{0});
        newRes["gold_rem"] = oldRes.value("gold_rem", int64_t{0});
        out["resources"] = newRes;

        if (!out.contains("builders")) out["builders"] = nlohmann::json::array();
        if (!out.contains("buildings")) out["buildings"] = nlohmann::json::array();
        if (!out.contains("active_projects")) out["active_projects"] = nlohmann::json::array();
        if (!out.contains("upgrade_queue")) out["upgrade_queue"] = nlohmann::json::array();
        if (!out.contains("workers")) out["workers"] = nlohmann::json::array();
        if (!out.contains("barracks_queues")) out["barracks_queues"] = nlohmann::json::object();
        if (!out.contains("army")) {
            out["army"] = {
                {"hero", {{"id", "hero_01"}, {"level", 1}, {"xp", 0}, {"current_hp", 850}, {"state", "stationed"}, {"recovery_remaining_ms", 0}}},
                {"troops", nlohmann::json::array()}
            };
        }
        if (!out.contains("raid_state")) {
            out["raid_state"] = {
                {"state", "countdown"},
                {"wave_number", 1},
                {"seconds_until_next_raid", 1200},
                {"is_boss_wave_next", false}
            };
        }
        if (!out.contains("campaign_progress")) {
            out["campaign_progress"] = {
                {"highest_unlocked_level", 1},
                {"stars_by_level", nlohmann::json::object()},
                {"loot_claimed_pct_by_level", nlohmann::json::object()},
                {"replay_epochs_ms_by_level", nlohmann::json::object()}
            };
        }
        if (!out.contains("lan")) {
            out["lan"] = {{"shield_until_epoch_ms", 0}, {"attack_log", nlohmann::json::array()}};
        }
        if (!out.contains("pending_offline_summary")) {
            out["pending_offline_summary"] = nullptr;
        }
    }

    if (outErr) *outErr = ErrorCode::OK;
    return out;
}

GameState fromJson(const nlohmann::json& j) {
    GameState st;
    if (j.contains("meta") && j["meta"].is_object()) {
        const auto& m = j["meta"];
        st.meta.save_version = m.value("save_version", 1);
        st.meta.schema_version = m.value("schema_version", 1);
        st.meta.engine_version = m.value("engine_version", 1);
        st.meta.player_id = m.value("player_id", "");
        st.meta.chief_name = m.value("chief_name", "");
        st.meta.village_name = m.value("village_name", "");
        st.meta.crest_id = m.value("crest_id", "shield_01");
        st.meta.lan_enabled = m.value("lan_enabled", false);
        st.meta.created_epoch_ms = m.value("created_epoch_ms", int64_t{0});
        st.meta.last_saved_epoch_ms = m.value("last_saved_epoch_ms", int64_t{0});
        st.meta.last_elapsed_realtime_ms = m.value("last_elapsed_realtime_ms", int64_t{0});
        st.meta.boot_count = m.value("boot_count", int64_t{-1});
        st.meta.checksum = m.value("checksum", "");
    }

    if (j.contains("settings") && j["settings"].is_object()) {
        const auto& s = j["settings"];
        st.settings.sfx_volume = s.value("sfx_volume", 80);
        st.settings.music_volume = s.value("music_volume", 60);
        st.settings.haptics = s.value("haptics", true);
        st.settings.colorblind = s.value("colorblind", false);
        st.settings.text_scale = s.value("text_scale", 100);
        st.settings.auto_update_check = s.value("auto_update_check", true);
    }

    if (j.contains("tutorial") && j["tutorial"].is_object()) {
        const auto& t = j["tutorial"];
        st.tutorial.completed = t.value("completed", false);
        st.tutorial.step = t.value("step", 0);
    }

    if (j.contains("rng") && j["rng"].is_object()) {
        const auto& r = j["rng"];
        st.rng.next_entity_id = r.value("next_entity_id", uint32_t{1});
        if (r.contains("state")) {
            if (r["state"].is_string()) {
                const std::string str = r["state"].get<std::string>();
                uint64_t parsedState = 0ULL;
                if (!str.empty() && parseUint64Strict(str, parsedState)) {
                    st.rng.state = parsedState;
                }
            } else if (r["state"].is_number_unsigned()) {
                st.rng.state = r["state"].get<uint64_t>();
            } else if (r["state"].is_number_integer()) {
                st.rng.state = static_cast<uint64_t>(r["state"].get<int64_t>());
            }
        }
    }

    st.town_hall_level = j.value("town_hall_level", 1);

    if (j.contains("resources") && j["resources"].is_object()) {
        const auto& r = j["resources"];
        st.resources.wood_milli = r.value("wood_milli", int64_t{0});
        st.resources.stone_milli = r.value("stone_milli", int64_t{0});
        st.resources.food_milli = r.value("food_milli", int64_t{0});
        st.resources.gold_milli = r.value("gold_milli", int64_t{0});
        st.resources.wood_rem = r.value("wood_rem", int64_t{0});
        st.resources.stone_rem = r.value("stone_rem", int64_t{0});
        st.resources.food_rem = r.value("food_rem", int64_t{0});
        st.resources.gold_rem = r.value("gold_rem", int64_t{0});
    }

    if (j.contains("builders") && j["builders"].is_array()) {
        for (const auto& item : j["builders"]) {
            Builder b;
            b.id = item.value("id", "");
            b.type = item.value("type", "builder");
            // SPEC §26.1: builder->project link is derived from active_projects below.
            st.builders.push_back(b);
        }
    }

    if (j.contains("buildings") && j["buildings"].is_array()) {
        for (const auto& item : j["buildings"]) {
            Building b;
            b.id = item.value("id", "");
            b.type = item.value("type", "");
            b.level = item.value("level", 1);
            b.grid_x = item.value("grid_x", 0);
            b.grid_y = item.value("grid_y", 0);
            b.state = item.value("state", "active");
            if (item.contains("assigned_worker_ids") && item["assigned_worker_ids"].is_array()) {
                for (const auto& wid : item["assigned_worker_ids"]) {
                    b.assigned_worker_ids.push_back(wid.get<std::string>());
                }
            }
            st.buildings.push_back(b);
        }
    }

    if (j.contains("active_projects") && j["active_projects"].is_array()) {
        for (const auto& item : j["active_projects"]) {
            ActiveProject p;
            p.project_id = item.value("project_id", "");
            p.building_id = item.value("building_id", "");
            if (item.contains("building_ids") && item["building_ids"].is_array()) {
                for (const auto& bid : item["building_ids"]) {
                    p.building_ids.push_back(bid.get<std::string>());
                }
            }
            p.building_type = item.value("building_type", "");
            if (p.building_type.empty() && !p.building_id.empty()) {
                if (const Building* b = st.findBuilding(p.building_id)) {
                    p.building_type = b->type;
                }
            }
            p.action = item.value("action", "upgrade");
            p.target_level = item.value("target_level", 1);
            p.work_remaining_ms = item.value("work_remaining_ms", int64_t{0});
            p.work_carry = item.value("work_carry", int64_t{0});
            p.desired_builders = item.value("desired_builders", 1);
            if (item.contains("assigned_builder_ids") && item["assigned_builder_ids"].is_array()) {
                for (const auto& bid : item["assigned_builder_ids"]) {
                    p.assigned_builder_ids.push_back(bid.get<std::string>());
                }
            }
            p.dispatch_wait_ms = item.value("dispatch_wait_ms", int64_t{0});
            p.paused = item.value("paused", false);
            if (item.contains("paid_cost")) {
                p.paid_cost = parseBundle(item["paid_cost"]);
            }
            st.active_projects.push_back(p);
        }
    }

    // Derive builders[].assigned_project_id exclusively from active_projects[].assigned_builder_ids (SPEC §26.1)
    for (const auto& proj : st.active_projects) {
        for (const auto& builderId : proj.assigned_builder_ids) {
            if (Builder* b = st.findBuilder(builderId)) {
                b->assigned_project_id = proj.project_id;
                b->dispatch_wait_ms = proj.dispatch_wait_ms;
            }
        }
    }

    if (j.contains("upgrade_queue") && j["upgrade_queue"].is_array()) {
        for (const auto& item : j["upgrade_queue"]) {
            QueueEntry q;
            q.queue_id = item.value("queue_id", "");
            q.building_id = item.value("building_id", "");
            if (item.contains("building_ids") && item["building_ids"].is_array()) {
                for (const auto& bid : item["building_ids"]) {
                    q.building_ids.push_back(bid.get<std::string>());
                }
            }
            q.building_type = item.value("building_type", "");
            q.action = item.value("action", "upgrade");
            q.target_level = item.value("target_level", 1);
            q.grid_x = item.value("grid_x", 0);
            q.grid_y = item.value("grid_y", 0);
            q.desired_builders = item.value("desired_builders", 1);
            if (item.contains("requires_project_id") && item["requires_project_id"].is_string()) {
                q.requires_project_id = item["requires_project_id"].get<std::string>();
            }
            if (item.contains("reserved_cost")) {
                q.reserved_cost = parseBundle(item["reserved_cost"]);
            }
            q.work_total_ms = item.value("work_total_ms", int64_t{0});
            st.upgrade_queue.push_back(q);
        }
    }

    if (j.contains("workers") && j["workers"].is_array()) {
        for (const auto& item : j["workers"]) {
            Worker w;
            w.id = item.value("id", "");
            w.type = item.value("type", "");
            w.level = item.value("level", 1);
            if (item.contains("assigned_building_id") && item["assigned_building_id"].is_string()) {
                w.assigned_building_id = item["assigned_building_id"].get<std::string>();
            }
            w.upgrade_remaining_ms = item.value("upgrade_remaining_ms", int64_t{0});
            st.workers.push_back(w);
        }
    }

    if (j.contains("barracks_queues") && j["barracks_queues"].is_object()) {
        for (auto it = j["barracks_queues"].begin(); it != j["barracks_queues"].end(); ++it) {
            std::vector<BarracksQueueItem> items;
            if (it.value().is_array()) {
                for (const auto& qj : it.value()) {
                    BarracksQueueItem qi;
                    qi.queue_id = qj.value("queue_id", "");
                    qi.unit_type = qj.value("unit_type", "");
                    qi.remaining_ms = qj.value("remaining_ms", int64_t{0});
                    if (qj.contains("paid_cost")) {
                        qi.paid_cost = parseBundle(qj["paid_cost"]);
                    }
                    items.push_back(qi);
                }
            }
            st.barracks_queues[it.key()] = items;
        }
    }

    if (j.contains("army") && j["army"].is_object()) {
        const auto& a = j["army"];
        if (a.contains("hero") && a["hero"].is_object()) {
            const auto& h = a["hero"];
            st.army.hero.id = h.value("id", "hero_01");
            st.army.hero.level = h.value("level", 1);
            st.army.hero.xp = h.value("xp", int64_t{0});
            st.army.hero.current_hp = h.value("current_hp", 0);
            st.army.hero.state = h.value("state", "stationed");
            st.army.hero.recovery_remaining_ms = h.value("recovery_remaining_ms", int64_t{0});
        }
        if (a.contains("troops") && a["troops"].is_array()) {
            for (const auto& tj : a["troops"]) {
                TroopState t;
                t.id = tj.value("id", "");
                t.type = tj.value("type", "");
                t.level = tj.value("level", 1);
                t.xp = tj.value("xp", int64_t{0});
                t.current_hp = tj.value("current_hp", 0);
                t.state = tj.value("state", "stationed");
                t.heal_remaining_ms = tj.value("heal_remaining_ms", int64_t{0});
                t.heal_blocked = tj.value("heal_blocked", false);
                st.army.troops.push_back(t);
            }
        }
    }

    if (j.contains("raid_state") && j["raid_state"].is_object()) {
        const auto& r = j["raid_state"];
        st.raid_state.state = r.value("state", "countdown");
        st.raid_state.wave_number = r.value("wave_number", 1);
        st.raid_state.seconds_until_next_raid = r.value("seconds_until_next_raid", 1200);
        st.raid_state.is_boss_wave_next = r.value("is_boss_wave_next", false);
    }

    if (j.contains("campaign_progress") && j["campaign_progress"].is_object()) {
        const auto& cp = j["campaign_progress"];
        st.campaign_progress.highest_unlocked_level = cp.value("highest_unlocked_level", 1);
        if (cp.contains("stars_by_level") && cp["stars_by_level"].is_object()) {
            for (auto it = cp["stars_by_level"].begin(); it != cp["stars_by_level"].end(); ++it) {
                st.campaign_progress.stars_by_level[it.key()] = it.value().get<int32_t>();
            }
        }
        if (cp.contains("loot_claimed_pct_by_level") && cp["loot_claimed_pct_by_level"].is_object()) {
            for (auto it = cp["loot_claimed_pct_by_level"].begin(); it != cp["loot_claimed_pct_by_level"].end(); ++it) {
                st.campaign_progress.loot_claimed_pct_by_level[it.key()] = it.value().get<int32_t>();
            }
        }
        if (cp.contains("replay_epochs_ms_by_level") && cp["replay_epochs_ms_by_level"].is_object()) {
            for (auto it = cp["replay_epochs_ms_by_level"].begin(); it != cp["replay_epochs_ms_by_level"].end(); ++it) {
                std::vector<int64_t> epochs;
                if (it.value().is_array()) {
                    for (const auto& ep : it.value()) {
                        epochs.push_back(ep.get<int64_t>());
                    }
                }
                st.campaign_progress.replay_epochs_ms_by_level[it.key()] = epochs;
            }
        }
    }

    if (j.contains("lan") && j["lan"].is_object()) {
        const auto& l = j["lan"];
        st.lan.shield_until_epoch_ms = l.value("shield_until_epoch_ms", int64_t{0});
        if (l.contains("attack_log") && l["attack_log"].is_array()) {
            for (const auto& aj : l["attack_log"]) {
                LanAttackLogEntry entry;
                entry.player_id = aj.value("player_id", "");
                entry.epoch_ms = aj.value("epoch_ms", int64_t{0});
                st.lan.attack_log.push_back(entry);
            }
        }
    }

    if (j.contains("pending_offline_summary") && j["pending_offline_summary"].is_object()) {
        st.has_pending_offline_summary = true;
        st.pending_offline_summary = offlineSummaryFromJson(j["pending_offline_summary"]);
    } else {
        st.has_pending_offline_summary = false;
    }

    return st;
}

nlohmann::json toJson(const GameState& state) {
    nlohmann::json buildersArr = nlohmann::json::array();
    for (const auto& b : state.builders) {
        buildersArr.push_back({
            {"id", b.id},
            {"type", b.type},
            {"assigned_project_id", b.assigned_project_id.empty() ? nlohmann::json(nullptr)
                                                                  : nlohmann::json(b.assigned_project_id)}
        });
    }

    nlohmann::json buildingsArr = nlohmann::json::array();
    for (const auto& b : state.buildings) {
        buildingsArr.push_back({
            {"id", b.id},
            {"type", b.type},
            {"level", b.level},
            {"grid_x", b.grid_x},
            {"grid_y", b.grid_y},
            {"state", b.state},
            {"assigned_worker_ids", b.assigned_worker_ids}
        });
    }

    nlohmann::json activeArr = nlohmann::json::array();
    for (const auto& p : state.active_projects) {
        nlohmann::json pj = {
            {"project_id", p.project_id},
            {"building_id", p.building_id},
            {"building_type", p.building_type},
            {"action", p.action},
            {"target_level", p.target_level},
            {"work_remaining_ms", p.work_remaining_ms},
            {"work_carry", p.work_carry},
            {"desired_builders", p.desired_builders},
            {"assigned_builder_ids", p.assigned_builder_ids},
            {"dispatch_wait_ms", p.dispatch_wait_ms},
            {"paused", p.paused},
            {"paid_cost", bundleToJson(p.paid_cost)}
        };
        if (!p.building_ids.empty()) {
            pj["building_ids"] = p.building_ids;
        }
        activeArr.push_back(pj);
    }

    nlohmann::json queueArr = nlohmann::json::array();
    for (const auto& q : state.upgrade_queue) {
        nlohmann::json qj = {
            {"queue_id", q.queue_id},
            {"building_id", q.building_id},
            {"building_type", q.building_type},
            {"action", q.action},
            {"target_level", q.target_level},
            {"grid_x", q.grid_x},
            {"grid_y", q.grid_y},
            {"desired_builders", q.desired_builders},
            {"requires_project_id", q.requires_project_id.empty() ? nlohmann::json(nullptr)
                                                                  : nlohmann::json(q.requires_project_id)},
            {"reserved_cost", bundleToJson(q.reserved_cost)},
            {"work_total_ms", q.work_total_ms}
        };
        if (!q.building_ids.empty()) {
            qj["building_ids"] = q.building_ids;
        }
        queueArr.push_back(qj);
    }

    nlohmann::json workersArr = nlohmann::json::array();
    for (const auto& w : state.workers) {
        workersArr.push_back({
            {"id", w.id},
            {"type", w.type},
            {"level", w.level},
            {"assigned_building_id", w.assigned_building_id.empty() ? nlohmann::json(nullptr)
                                                                    : nlohmann::json(w.assigned_building_id)},
            {"upgrade_remaining_ms", w.upgrade_remaining_ms}
        });
    }

    nlohmann::json barracksObj = nlohmann::json::object();
    for (const auto& kv : state.barracks_queues) {
        nlohmann::json arr = nlohmann::json::array();
        for (const auto& item : kv.second) {
            arr.push_back({
                {"queue_id", item.queue_id},
                {"unit_type", item.unit_type},
                {"remaining_ms", item.remaining_ms},
                {"paid_cost", bundleToJson(item.paid_cost)}
            });
        }
        barracksObj[kv.first] = arr;
    }

    nlohmann::json troopsArr = nlohmann::json::array();
    for (const auto& t : state.army.troops) {
        troopsArr.push_back({
            {"id", t.id},
            {"type", t.type},
            {"level", t.level},
            {"xp", t.xp},
            {"current_hp", t.current_hp},
            {"state", t.state},
            {"heal_remaining_ms", t.heal_remaining_ms},
            {"heal_blocked", t.heal_blocked}
        });
    }

    nlohmann::json attackLogArr = nlohmann::json::array();
    for (const auto& entry : state.lan.attack_log) {
        attackLogArr.push_back({
            {"player_id", entry.player_id},
            {"epoch_ms", entry.epoch_ms}
        });
    }

    return nlohmann::json{
        {"meta", {
            {"save_version", state.meta.save_version},
            {"schema_version", state.meta.schema_version},
            {"engine_version", state.meta.engine_version},
            {"player_id", state.meta.player_id},
            {"chief_name", state.meta.chief_name},
            {"village_name", state.meta.village_name},
            {"crest_id", state.meta.crest_id},
            {"lan_enabled", state.meta.lan_enabled},
            {"created_epoch_ms", state.meta.created_epoch_ms},
            {"last_saved_epoch_ms", state.meta.last_saved_epoch_ms},
            {"last_elapsed_realtime_ms", state.meta.last_elapsed_realtime_ms},
            {"boot_count", state.meta.boot_count},
            {"checksum", std::string(64, '0')}
        }},
        {"settings", {
            {"sfx_volume", state.settings.sfx_volume},
            {"music_volume", state.settings.music_volume},
            {"haptics", state.settings.haptics},
            {"colorblind", state.settings.colorblind},
            {"text_scale", state.settings.text_scale},
            {"auto_update_check", state.settings.auto_update_check}
        }},
        {"tutorial", {
            {"completed", state.tutorial.completed},
            {"step", state.tutorial.step}
        }},
        {"rng", {
            {"next_entity_id", state.rng.next_entity_id},
            {"state", std::to_string(state.rng.state)}
        }},
        {"town_hall_level", state.town_hall_level},
        {"resources", {
            {"wood_milli", state.resources.wood_milli},
            {"stone_milli", state.resources.stone_milli},
            {"food_milli", state.resources.food_milli},
            {"gold_milli", state.resources.gold_milli},
            {"wood_rem", state.resources.wood_rem},
            {"stone_rem", state.resources.stone_rem},
            {"food_rem", state.resources.food_rem},
            {"gold_rem", state.resources.gold_rem}
        }},
        {"builders", buildersArr},
        {"buildings", buildingsArr},
        {"active_projects", activeArr},
        {"upgrade_queue", queueArr},
        {"workers", workersArr},
        {"barracks_queues", barracksObj},
        {"army", {
            {"hero", {
                {"id", state.army.hero.id},
                {"level", state.army.hero.level},
                {"xp", state.army.hero.xp},
                {"current_hp", state.army.hero.current_hp},
                {"state", state.army.hero.state},
                {"recovery_remaining_ms", state.army.hero.recovery_remaining_ms}
            }},
            {"troops", troopsArr}
        }},
        {"raid_state", {
            {"state", state.raid_state.state},
            {"wave_number", state.raid_state.wave_number},
            {"seconds_until_next_raid", state.raid_state.seconds_until_next_raid},
            {"is_boss_wave_next", state.raid_state.is_boss_wave_next}
        }},
        {"campaign_progress", {
            {"highest_unlocked_level", state.campaign_progress.highest_unlocked_level},
            {"stars_by_level", state.campaign_progress.stars_by_level},
            {"loot_claimed_pct_by_level", state.campaign_progress.loot_claimed_pct_by_level},
            {"replay_epochs_ms_by_level", state.campaign_progress.replay_epochs_ms_by_level}
        }},
        {"lan", {
            {"shield_until_epoch_ms", state.lan.shield_until_epoch_ms},
            {"attack_log", attackLogArr}
        }},
        {"pending_offline_summary", state.has_pending_offline_summary
                                        ? offlineSummaryToJson(state.pending_offline_summary)
                                        : nlohmann::json(nullptr)}
    };
}

std::string serializeWithChecksum(const GameState& state) {
    const nlohmann::json j = toJson(state);
    const std::string zeroText = j.dump(1);
    const std::string zero64(64, '0');
    const std::string digest = detail::sha256Hex(zeroText);
    std::string out = zeroText;
    replaceChecksumInText(out, zero64, digest);
    return out;
}

ErrorCode loadWithChecksum(const std::string& rawJson, GameState& outState) {
    const nlohmann::json parsed = nlohmann::json::parse(rawJson, nullptr, false);
    if (parsed.is_discarded() || !parsed.is_object()) {
        return ErrorCode::ERR_SAVE_CORRUPT;
    }

    bool isLegacyV0 = false;
    if (!parsed.contains("meta") || !parsed["meta"].is_object() ||
        !parsed["meta"].contains("save_version")) {
        if (parsed.contains("resources") && parsed["resources"].is_object() &&
            !parsed["resources"].contains("wood_milli")) {
            isLegacyV0 = true;
        } else {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
    } else {
        if (!parsed["meta"]["save_version"].is_number_integer()) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
        const int32_t ver = parsed["meta"]["save_version"].get<int32_t>();
        if (ver < 0) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
        if (ver > 1) {
            return ErrorCode::ERR_SAVE_TOO_NEW;
        }
        isLegacyV0 = (ver == 0);
    }

    if (!isLegacyV0) {
        const auto& meta = parsed["meta"];
        if (!meta.contains("checksum") || !meta["checksum"].is_string()) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
        const std::string expectedHex = meta["checksum"].get<std::string>();
        if (!isHex64(expectedHex)) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
        std::string maskedText = rawJson;
        const std::string zero64(64, '0');
        if (!replaceChecksumInText(maskedText, expectedHex, zero64)) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
        const std::string actualHex = detail::sha256Hex(maskedText);
        if (actualHex != toLowerAscii(expectedHex)) {
            return ErrorCode::ERR_SAVE_CORRUPT;
        }
    }

    ErrorCode migErr = ErrorCode::OK;
    const nlohmann::json migrated = SaveMigrator::migrate(parsed, &migErr);
    if (migErr != ErrorCode::OK) {
        return migErr;
    }

    outState = fromJson(migrated);
    return ErrorCode::OK;
}

}  // namespace clashdev
