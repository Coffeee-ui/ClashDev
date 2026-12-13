#include <clashdev/save_codec.h>
#include <clashdev/math.h>
#include "json_helpers.h"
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

bool parseJsonMilliStrict(const nlohmann::json& j, int64_t& out) {
    if (json_util::tryGetInt64(j, out)) {
        out *= 1000;
        return true;
    }
    if (j.is_number_float()) {
        return parseDecimalScaled(j.dump(), 1000, out);
    }
    std::string s;
    if (json_util::tryGetString(j, s)) {
        return parseDecimalScaled(s, 1000, out);
    }
    return false;
}

bool parseBundleStrict(const nlohmann::json& j, ResourceBundle& b) {
    b = ResourceBundle{};
    if (!j.is_object()) {
        return false;
    }
    return json_util::readOptInt64(j, "wood", b.wood, 0) &&
           json_util::readOptInt64(j, "stone", b.stone, 0) &&
           json_util::readOptInt64(j, "food", b.food, 0) &&
           json_util::readOptInt64(j, "gold", b.gold, 0);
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

bool offlineSummaryFromJsonStrict(const nlohmann::json& j, OfflineSummary& s) {
    s = OfflineSummary{};
    if (!j.is_object()) {
        return false;
    }
    if (!json_util::readOptInt64(j, "dt_raw_sec", s.dt_raw_sec, 0) ||
        !json_util::readOptBool(j, "show_modal", s.show_modal, false) ||
        !json_util::readOptInt32(j, "troops_trained", s.troops_trained, 0) ||
        !json_util::readOptInt32(j, "troops_healed", s.troops_healed, 0) ||
        !json_util::readOptInt32(j, "workers_upgraded", s.workers_upgraded, 0) ||
        !json_util::readOptBool(j, "raid_ready", s.raid_ready, false)) {
        return false;
    }
    if (j.contains("gained")) {
        if (!j["gained"].is_object()) return false;
        const auto& g = j["gained"];
        if (!json_util::readOptInt64(g, "wood_milli", s.gained.wood_milli, 0) ||
            !json_util::readOptInt64(g, "stone_milli", s.gained.stone_milli, 0) ||
            !json_util::readOptInt64(g, "food_milli", s.gained.food_milli, 0) ||
            !json_util::readOptInt64(g, "gold_milli", s.gained.gold_milli, 0)) {
            return false;
        }
    }
    if (j.contains("finished_buildings")) {
        if (!j["finished_buildings"].is_array()) return false;
        for (const auto& item : j["finished_buildings"]) {
            std::string str;
            if (!json_util::tryGetString(item, str)) return false;
            s.finished_buildings.push_back(std::move(str));
        }
    }
    return true;
}

bool fromJsonStrict(const nlohmann::json& j, GameState& st) {
    st = GameState{};
    if (!j.is_object()) {
        return false;
    }
    if (j.contains("meta")) {
        if (!j["meta"].is_object()) return false;
        const auto& m = j["meta"];
        if (!json_util::readOptInt32(m, "save_version", st.meta.save_version, 1) ||
            !json_util::readOptInt32(m, "schema_version", st.meta.schema_version, 1) ||
            !json_util::readOptInt32(m, "engine_version", st.meta.engine_version, 1) ||
            !json_util::readOptString(m, "player_id", st.meta.player_id, "") ||
            !json_util::readOptString(m, "chief_name", st.meta.chief_name, "") ||
            !json_util::readOptString(m, "village_name", st.meta.village_name, "") ||
            !json_util::readOptString(m, "crest_id", st.meta.crest_id, "shield_01") ||
            !json_util::readOptBool(m, "lan_enabled", st.meta.lan_enabled, false) ||
            !json_util::readOptInt64(m, "created_epoch_ms", st.meta.created_epoch_ms, 0) ||
            !json_util::readOptInt64(m, "last_saved_epoch_ms", st.meta.last_saved_epoch_ms, 0) ||
            !json_util::readOptInt64(m, "last_elapsed_realtime_ms", st.meta.last_elapsed_realtime_ms, 0) ||
            !json_util::readOptInt64(m, "boot_count", st.meta.boot_count, -1) ||
            !json_util::readOptString(m, "checksum", st.meta.checksum, "")) {
            return false;
        }
    }

    if (j.contains("settings")) {
        if (!j["settings"].is_object()) return false;
        const auto& s = j["settings"];
        if (!json_util::readOptInt32(s, "sfx_volume", st.settings.sfx_volume, 80) ||
            !json_util::readOptInt32(s, "music_volume", st.settings.music_volume, 60) ||
            !json_util::readOptBool(s, "haptics", st.settings.haptics, true) ||
            !json_util::readOptBool(s, "colorblind", st.settings.colorblind, false) ||
            !json_util::readOptInt32(s, "text_scale", st.settings.text_scale, 100) ||
            !json_util::readOptBool(s, "auto_update_check", st.settings.auto_update_check, true)) {
            return false;
        }
    }

    if (j.contains("tutorial")) {
        if (!j["tutorial"].is_object()) return false;
        const auto& t = j["tutorial"];
        if (!json_util::readOptBool(t, "completed", st.tutorial.completed, false) ||
            !json_util::readOptInt32(t, "step", st.tutorial.step, 0)) {
            return false;
        }
    }

    if (j.contains("rng")) {
        if (!j["rng"].is_object()) return false;
        const auto& r = j["rng"];
        if (!json_util::readOptUint32(r, "next_entity_id", st.rng.next_entity_id, 1u)) {
            return false;
        }
        if (r.contains("state") && !r["state"].is_null()) {
            std::string str;
            if (json_util::tryGetString(r["state"], str)) {
                uint64_t parsedState = 0ULL;
                if (str.empty() || !parseUint64Strict(str, parsedState)) {
                    return false;
                }
                st.rng.state = parsedState;
            } else if (r["state"].is_number_unsigned()) {
                st.rng.state = r["state"].get<uint64_t>();
            } else if (r["state"].is_number_integer()) {
                st.rng.state = static_cast<uint64_t>(r["state"].get<int64_t>());
            } else {
                return false;
            }
        }
    }

    if (!json_util::readOptInt32(j, "town_hall_level", st.town_hall_level, 1)) {
        return false;
    }

    if (j.contains("resources")) {
        if (!j["resources"].is_object()) return false;
        const auto& r = j["resources"];
        if (!json_util::readOptInt64(r, "wood_milli", st.resources.wood_milli, 0) ||
            !json_util::readOptInt64(r, "stone_milli", st.resources.stone_milli, 0) ||
            !json_util::readOptInt64(r, "food_milli", st.resources.food_milli, 0) ||
            !json_util::readOptInt64(r, "gold_milli", st.resources.gold_milli, 0) ||
            !json_util::readOptInt64(r, "wood_rem", st.resources.wood_rem, 0) ||
            !json_util::readOptInt64(r, "stone_rem", st.resources.stone_rem, 0) ||
            !json_util::readOptInt64(r, "food_rem", st.resources.food_rem, 0) ||
            !json_util::readOptInt64(r, "gold_rem", st.resources.gold_rem, 0)) {
            return false;
        }
    }

    if (j.contains("builders")) {
        if (!j["builders"].is_array()) return false;
        for (const auto& item : j["builders"]) {
            if (!item.is_object()) return false;
            Builder b;
            if (!json_util::readOptString(item, "id", b.id, "") ||
                !json_util::readOptString(item, "type", b.type, "builder")) {
                return false;
            }
            st.builders.push_back(b);
        }
    }

    if (j.contains("buildings")) {
        if (!j["buildings"].is_array()) return false;
        for (const auto& item : j["buildings"]) {
            if (!item.is_object()) return false;
            Building b;
            if (!json_util::readOptString(item, "id", b.id, "") ||
                !json_util::readOptString(item, "type", b.type, "") ||
                !json_util::readOptInt32(item, "level", b.level, 1) ||
                !json_util::readOptInt32(item, "grid_x", b.grid_x, 0) ||
                !json_util::readOptInt32(item, "grid_y", b.grid_y, 0) ||
                !json_util::readOptString(item, "state", b.state, "active")) {
                return false;
            }
            if (item.contains("assigned_worker_ids")) {
                if (!item["assigned_worker_ids"].is_array()) return false;
                for (const auto& wid : item["assigned_worker_ids"]) {
                    std::string ws;
                    if (!json_util::tryGetString(wid, ws)) return false;
                    b.assigned_worker_ids.push_back(std::move(ws));
                }
            }
            st.buildings.push_back(b);
        }
    }

    if (j.contains("active_projects")) {
        if (!j["active_projects"].is_array()) return false;
        for (const auto& item : j["active_projects"]) {
            if (!item.is_object()) return false;
            ActiveProject p;
            if (!json_util::readOptString(item, "project_id", p.project_id, "") ||
                !json_util::readOptString(item, "building_id", p.building_id, "")) {
                return false;
            }
            if (item.contains("building_ids")) {
                if (!item["building_ids"].is_array()) return false;
                for (const auto& bid : item["building_ids"]) {
                    std::string bs;
                    if (!json_util::tryGetString(bid, bs)) return false;
                    p.building_ids.push_back(std::move(bs));
                }
            }
            if (!json_util::readOptString(item, "building_type", p.building_type, "")) {
                return false;
            }
            if (p.building_type.empty() && !p.building_id.empty()) {
                if (const Building* b = st.findBuilding(p.building_id)) {
                    p.building_type = b->type;
                }
            }
            if (!json_util::readOptString(item, "action", p.action, "upgrade") ||
                !json_util::readOptInt32(item, "target_level", p.target_level, 1) ||
                !json_util::readOptInt64(item, "work_remaining_ms", p.work_remaining_ms, 0) ||
                !json_util::readOptInt64(item, "work_carry", p.work_carry, 0) ||
                !json_util::readOptInt32(item, "desired_builders", p.desired_builders, 1)) {
                return false;
            }
            if (item.contains("assigned_builder_ids")) {
                if (!item["assigned_builder_ids"].is_array()) return false;
                for (const auto& bid : item["assigned_builder_ids"]) {
                    std::string bs;
                    if (!json_util::tryGetString(bid, bs)) return false;
                    p.assigned_builder_ids.push_back(std::move(bs));
                }
            }
            if (!json_util::readOptInt64(item, "dispatch_wait_ms", p.dispatch_wait_ms, 0) ||
                !json_util::readOptBool(item, "paused", p.paused, false)) {
                return false;
            }
            if (item.contains("paid_cost") && !parseBundleStrict(item["paid_cost"], p.paid_cost)) {
                return false;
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

    if (j.contains("upgrade_queue")) {
        if (!j["upgrade_queue"].is_array()) return false;
        for (const auto& item : j["upgrade_queue"]) {
            if (!item.is_object()) return false;
            QueueEntry q;
            if (!json_util::readOptString(item, "queue_id", q.queue_id, "") ||
                !json_util::readOptString(item, "building_id", q.building_id, "")) {
                return false;
            }
            if (item.contains("building_ids")) {
                if (!item["building_ids"].is_array()) return false;
                for (const auto& bid : item["building_ids"]) {
                    std::string bs;
                    if (!json_util::tryGetString(bid, bs)) return false;
                    q.building_ids.push_back(std::move(bs));
                }
            }
            if (!json_util::readOptString(item, "building_type", q.building_type, "") ||
                !json_util::readOptString(item, "action", q.action, "upgrade") ||
                !json_util::readOptInt32(item, "target_level", q.target_level, 1) ||
                !json_util::readOptInt32(item, "grid_x", q.grid_x, 0) ||
                !json_util::readOptInt32(item, "grid_y", q.grid_y, 0) ||
                !json_util::readOptInt32(item, "desired_builders", q.desired_builders, 1) ||
                !json_util::readOptString(item, "requires_project_id", q.requires_project_id, "")) {
                return false;
            }
            if (item.contains("reserved_cost") && !parseBundleStrict(item["reserved_cost"], q.reserved_cost)) {
                return false;
            }
            if (!json_util::readOptInt64(item, "work_total_ms", q.work_total_ms, 0)) {
                return false;
            }
            st.upgrade_queue.push_back(q);
        }
    }

    if (j.contains("workers")) {
        if (!j["workers"].is_array()) return false;
        for (const auto& item : j["workers"]) {
            if (!item.is_object()) return false;
            Worker w;
            if (!json_util::readOptString(item, "id", w.id, "") ||
                !json_util::readOptString(item, "type", w.type, "") ||
                !json_util::readOptInt32(item, "level", w.level, 1) ||
                !json_util::readOptString(item, "assigned_building_id", w.assigned_building_id, "") ||
                !json_util::readOptInt64(item, "upgrade_remaining_ms", w.upgrade_remaining_ms, 0)) {
                return false;
            }
            st.workers.push_back(w);
        }
    }

    if (j.contains("barracks_queues")) {
        if (!j["barracks_queues"].is_object()) return false;
        for (auto it = j["barracks_queues"].begin(); it != j["barracks_queues"].end(); ++it) {
            if (!it.value().is_array()) return false;
            std::vector<BarracksQueueItem> items;
            for (const auto& qj : it.value()) {
                if (!qj.is_object()) return false;
                BarracksQueueItem qi;
                if (!json_util::readOptString(qj, "queue_id", qi.queue_id, "") ||
                    !json_util::readOptString(qj, "unit_type", qi.unit_type, "") ||
                    !json_util::readOptInt64(qj, "remaining_ms", qi.remaining_ms, 0)) {
                    return false;
                }
                if (qj.contains("paid_cost") && !parseBundleStrict(qj["paid_cost"], qi.paid_cost)) {
                    return false;
                }
                items.push_back(qi);
            }
            st.barracks_queues[it.key()] = items;
        }
    }

    if (j.contains("army")) {
        if (!j["army"].is_object()) return false;
        const auto& a = j["army"];
        if (a.contains("hero")) {
            if (!a["hero"].is_object()) return false;
            const auto& h = a["hero"];
            if (!json_util::readOptString(h, "id", st.army.hero.id, "hero_01") ||
                !json_util::readOptInt32(h, "level", st.army.hero.level, 1) ||
                !json_util::readOptInt64(h, "xp", st.army.hero.xp, 0) ||
                !json_util::readOptInt32(h, "current_hp", st.army.hero.current_hp, 0) ||
                !json_util::readOptString(h, "state", st.army.hero.state, "stationed") ||
                !json_util::readOptInt64(h, "recovery_remaining_ms", st.army.hero.recovery_remaining_ms, 0)) {
                return false;
            }
        }
        if (a.contains("troops")) {
            if (!a["troops"].is_array()) return false;
            for (const auto& tj : a["troops"]) {
                if (!tj.is_object()) return false;
                TroopState t;
                if (!json_util::readOptString(tj, "id", t.id, "") ||
                    !json_util::readOptString(tj, "type", t.type, "") ||
                    !json_util::readOptInt32(tj, "level", t.level, 1) ||
                    !json_util::readOptInt64(tj, "xp", t.xp, 0) ||
                    !json_util::readOptInt32(tj, "current_hp", t.current_hp, 0) ||
                    !json_util::readOptString(tj, "state", t.state, "stationed") ||
                    !json_util::readOptInt64(tj, "heal_remaining_ms", t.heal_remaining_ms, 0) ||
                    !json_util::readOptBool(tj, "heal_blocked", t.heal_blocked, false)) {
                    return false;
                }
                st.army.troops.push_back(t);
            }
        }
    }

    if (j.contains("raid_state")) {
        if (!j["raid_state"].is_object()) return false;
        const auto& r = j["raid_state"];
        if (!json_util::readOptString(r, "state", st.raid_state.state, "countdown") ||
            !json_util::readOptInt32(r, "wave_number", st.raid_state.wave_number, 1) ||
            !json_util::readOptInt32(r, "seconds_until_next_raid", st.raid_state.seconds_until_next_raid, 1200) ||
            !json_util::readOptBool(r, "is_boss_wave_next", st.raid_state.is_boss_wave_next, false)) {
            return false;
        }
    }

    if (j.contains("campaign_progress")) {
        if (!j["campaign_progress"].is_object()) return false;
        const auto& cp = j["campaign_progress"];
        if (!json_util::readOptInt32(cp, "highest_unlocked_level", st.campaign_progress.highest_unlocked_level, 1)) {
            return false;
        }
        if (cp.contains("stars_by_level")) {
            if (!cp["stars_by_level"].is_object()) return false;
            for (auto it = cp["stars_by_level"].begin(); it != cp["stars_by_level"].end(); ++it) {
                int32_t v = 0;
                if (!json_util::tryGetInt32(it.value(), v)) return false;
                st.campaign_progress.stars_by_level[it.key()] = v;
            }
        }
        if (cp.contains("loot_claimed_pct_by_level")) {
            if (!cp["loot_claimed_pct_by_level"].is_object()) return false;
            for (auto it = cp["loot_claimed_pct_by_level"].begin(); it != cp["loot_claimed_pct_by_level"].end(); ++it) {
                int32_t v = 0;
                if (!json_util::tryGetInt32(it.value(), v)) return false;
                st.campaign_progress.loot_claimed_pct_by_level[it.key()] = v;
            }
        }
        if (cp.contains("replay_epochs_ms_by_level")) {
            if (!cp["replay_epochs_ms_by_level"].is_object()) return false;
            for (auto it = cp["replay_epochs_ms_by_level"].begin(); it != cp["replay_epochs_ms_by_level"].end(); ++it) {
                if (!it.value().is_array()) return false;
                std::vector<int64_t> epochs;
                for (const auto& ep : it.value()) {
                    int64_t ev = 0;
                    if (!json_util::tryGetInt64(ep, ev)) return false;
                    epochs.push_back(ev);
                }
                st.campaign_progress.replay_epochs_ms_by_level[it.key()] = epochs;
            }
        }
    }

    if (j.contains("lan")) {
        if (!j["lan"].is_object()) return false;
        const auto& l = j["lan"];
        if (!json_util::readOptInt64(l, "shield_until_epoch_ms", st.lan.shield_until_epoch_ms, 0)) {
            return false;
        }
        if (l.contains("attack_log")) {
            if (!l["attack_log"].is_array()) return false;
            for (const auto& aj : l["attack_log"]) {
                if (!aj.is_object()) return false;
                LanAttackLogEntry entry;
                if (!json_util::readOptString(aj, "player_id", entry.player_id, "") ||
                    !json_util::readOptInt64(aj, "epoch_ms", entry.epoch_ms, 0)) {
                    return false;
                }
                st.lan.attack_log.push_back(entry);
            }
        }
    }

    if (j.contains("pending_offline_summary") && !j["pending_offline_summary"].is_null()) {
        if (!j["pending_offline_summary"].is_object()) return false;
        st.has_pending_offline_summary = true;
        if (!offlineSummaryFromJsonStrict(j["pending_offline_summary"], st.pending_offline_summary)) {
            return false;
        }
    } else {
        st.has_pending_offline_summary = false;
    }

    return true;
}

}  // namespace

nlohmann::json SaveMigrator::migrate(const nlohmann::json& raw, ErrorCode* outErr) {
    if (!raw.is_object()) {
        if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
        return nlohmann::json{};
    }

    int32_t version = 0;
    if (raw.contains("meta")) {
        if (!raw["meta"].is_object()) {
            if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
            return nlohmann::json{};
        }
        if (raw["meta"].contains("save_version")) {
            if (!json_util::tryGetInt32(raw["meta"]["save_version"], version)) {
                if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
                return nlohmann::json{};
            }
        } else if (raw.contains("resources") && raw["resources"].is_object() && raw["resources"].contains("wood_milli")) {
            version = 1;
        }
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

        if (out.contains("resources") && !out["resources"].is_object()) {
            if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
            return nlohmann::json{};
        }
        const nlohmann::json oldRes = out.contains("resources") ? out["resources"] : nlohmann::json::object();
        nlohmann::json newRes = nlohmann::json::object();
        auto readOldRes = [&](const char* milliKey, const char* legacyKey, int64_t& dst) -> bool {
            if (oldRes.contains(milliKey)) {
                return json_util::tryGetInt64(oldRes[milliKey], dst);
            }
            if (oldRes.contains(legacyKey)) {
                return parseJsonMilliStrict(oldRes[legacyKey], dst);
            }
            dst = 0;
            return true;
        };
        int64_t wm = 0, sm = 0, fm = 0, gm = 0, wr = 0, sr = 0, fr = 0, gr = 0;
        if (!readOldRes("wood_milli", "wood", wm) ||
            !readOldRes("stone_milli", "stone", sm) ||
            !readOldRes("food_milli", "food", fm) ||
            !readOldRes("gold_milli", "gold", gm) ||
            !json_util::readOptInt64(oldRes, "wood_rem", wr, 0) ||
            !json_util::readOptInt64(oldRes, "stone_rem", sr, 0) ||
            !json_util::readOptInt64(oldRes, "food_rem", fr, 0) ||
            !json_util::readOptInt64(oldRes, "gold_rem", gr, 0)) {
            if (outErr) *outErr = ErrorCode::ERR_SAVE_CORRUPT;
            return nlohmann::json{};
        }
        newRes["wood_milli"] = wm;
        newRes["stone_milli"] = sm;
        newRes["food_milli"] = fm;
        newRes["gold_milli"] = gm;
        newRes["wood_rem"] = wr;
        newRes["stone_rem"] = sr;
        newRes["food_rem"] = fr;
        newRes["gold_rem"] = gr;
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
    (void)fromJsonStrict(j, st);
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

    if (!fromJsonStrict(migrated, outState)) {
        return ErrorCode::ERR_SAVE_CORRUPT;
    }
    return ErrorCode::OK;
}

}  // namespace clashdev
