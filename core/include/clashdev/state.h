#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <vector>

namespace clashdev {

// Closed error codes matching SPEC §28.2 verbatim.
enum class ErrorCode : int32_t {
    OK = 0,
    ERR_BAD_PARAMS = 1,
    ERR_UNKNOWN_CMD = 2,
    ERR_NOT_FOUND = 3,
    ERR_BAD_TERRAIN = 4,
    ERR_OVERLAP = 5,
    ERR_LIMIT = 6,
    ERR_NEEDS_QUARRY = 7,
    ERR_NEEDS_COAST = 8,
    ERR_NOT_PLACEABLE = 9,
    ERR_BUSY = 10,
    ERR_INSUFFICIENT_RESOURCES = 11,
    ERR_QUEUE_FULL = 12,
    ERR_TH_REQUIRED = 13,
    ERR_TH_BUSY = 14,
    ERR_MAX_LEVEL = 15,
    ERR_NO_FREE_BUILDER = 16,
    ERR_NO_SLOT = 17,
    ERR_HOUSING_FULL = 18,
    ERR_LOCKED = 19,
    ERR_WRONG_STATE = 20,
    ERR_COOLDOWN = 21,
    ERR_SNAPSHOT_INVALID = 22,
    ERR_SAVE_TOO_NEW = 23,
    ERR_SAVE_CORRUPT = 24,
    ERR_INTERNAL = 25
};

const char* errorCodeToString(ErrorCode code);
int32_t errorCodeIndex(ErrorCode code);

struct ResourceBundle {
    int64_t wood = 0;
    int64_t stone = 0;
    int64_t food = 0;
    int64_t gold = 0;
};

struct MetaState {
    int32_t save_version = 1;
    int32_t schema_version = 1;
    int32_t engine_version = 1;
    std::string player_id;
    std::string chief_name;
    std::string village_name;
    std::string crest_id;
    bool lan_enabled = false;
    int64_t created_epoch_ms = 0;
    int64_t last_saved_epoch_ms = 0;
    int64_t last_elapsed_realtime_ms = 0;
    int64_t boot_count = -1;
    std::string checksum;
};

struct SettingsState {
    int32_t sfx_volume = 80;
    int32_t music_volume = 60;
    bool haptics = true;
    bool colorblind = false;
    int32_t text_scale = 100;
    bool auto_update_check = true;
};

struct TutorialState {
    bool completed = false;
    int32_t step = 0;
};

struct RngState {
    uint32_t next_entity_id = 1;
    uint64_t state = 0;
};

struct ResourcesState {
    int64_t wood_milli = 0;
    int64_t stone_milli = 0;
    int64_t food_milli = 0;
    int64_t gold_milli = 0;
    int64_t wood_rem = 0;
    int64_t stone_rem = 0;
    int64_t food_rem = 0;
    int64_t gold_rem = 0;
};

struct Builder {
    std::string id;
    std::string type;
    std::string assigned_project_id;
    int64_t dispatch_wait_ms = 0;  // Runtime-only per-builder walk delay
};

struct Building {
    std::string id;
    std::string type;
    int32_t level = 1;
    int32_t grid_x = 0;
    int32_t grid_y = 0;
    std::string state = "active";
    std::vector<std::string> assigned_worker_ids;
};

struct ActiveProject {
    std::string project_id;
    std::string building_id;
    std::vector<std::string> building_ids;
    std::string building_type;
    std::string action;
    int32_t target_level = 1;
    int64_t work_remaining_ms = 0;
    int64_t work_carry = 0;
    int32_t desired_builders = 1;
    std::vector<std::string> assigned_builder_ids;
    int64_t dispatch_wait_ms = 0;
    bool paused = false;
    ResourceBundle paid_cost;
};

struct QueueEntry {
    std::string queue_id;
    std::string building_id;
    std::vector<std::string> building_ids;
    std::string building_type;
    std::string action;
    int32_t target_level = 1;
    int32_t grid_x = 0;
    int32_t grid_y = 0;
    int32_t desired_builders = 1;
    std::string requires_project_id;
    ResourceBundle reserved_cost;
    int64_t work_total_ms = 0;
};

struct Worker {
    std::string id;
    std::string type;
    int32_t level = 1;
    std::string assigned_building_id;
    int64_t upgrade_remaining_ms = 0;
};

struct BarracksQueueItem {
    std::string queue_id;
    std::string unit_type;
    int64_t remaining_ms = 0;
    ResourceBundle paid_cost;
};

struct HeroState {
    std::string id = "hero_01";
    int32_t level = 1;
    int64_t xp = 0;
    int32_t current_hp = 0;
    std::string state = "stationed";
    int64_t recovery_remaining_ms = 0;
};

struct TroopState {
    std::string id;
    std::string type;
    int32_t level = 1;
    int64_t xp = 0;
    int32_t current_hp = 0;
    std::string state = "stationed";
    int64_t heal_remaining_ms = 0;
    bool heal_blocked = false;
};

struct ArmyState {
    HeroState hero;
    std::vector<TroopState> troops;
};

struct RaidState {
    std::string state = "countdown";
    int32_t wave_number = 1;
    int32_t seconds_until_next_raid = 1200;
    bool is_boss_wave_next = false;
};

struct CampaignProgress {
    int32_t highest_unlocked_level = 1;
    std::map<std::string, int32_t> stars_by_level;
    std::map<std::string, int32_t> loot_claimed_pct_by_level;
    std::map<std::string, std::vector<int64_t>> replay_epochs_ms_by_level;
};

struct LanAttackLogEntry {
    std::string player_id;
    int64_t epoch_ms = 0;
};

struct LanState {
    int64_t shield_until_epoch_ms = 0;
    std::vector<LanAttackLogEntry> attack_log;
};

struct ResourceDelta {
    int64_t wood_milli = 0;
    int64_t stone_milli = 0;
    int64_t food_milli = 0;
    int64_t gold_milli = 0;
};

struct OfflineSummary {
    int64_t dt_raw_sec = 0;
    bool show_modal = false;
    ResourceDelta gained;
    std::vector<std::string> finished_buildings;
    int32_t troops_trained = 0;
    int32_t troops_healed = 0;
    int32_t workers_upgraded = 0;
    bool raid_ready = false;
};

struct GameState {
    MetaState meta;
    SettingsState settings;
    TutorialState tutorial;
    RngState rng;
    int32_t town_hall_level = 1;
    ResourcesState resources;
    std::vector<Builder> builders;
    std::vector<Building> buildings;
    std::vector<ActiveProject> active_projects;
    std::vector<QueueEntry> upgrade_queue;
    std::vector<Worker> workers;
    std::map<std::string, std::vector<BarracksQueueItem>> barracks_queues;
    ArmyState army;
    RaidState raid_state;
    CampaignProgress campaign_progress;
    LanState lan;
    bool has_pending_offline_summary = false;
    OfflineSummary pending_offline_summary;

    // Derived runtime-only flags (SPEC §26.4).
    std::map<std::string, bool> over_cap_types;

    std::string allocateId(const std::string& prefix);
    Building* findBuilding(const std::string& id);
    const Building* findBuilding(const std::string& id) const;
    Builder* findBuilder(const std::string& id);
    const Builder* findBuilder(const std::string& id) const;
    Worker* findWorker(const std::string& id);
    const Worker* findWorker(const std::string& id) const;
    ActiveProject* findActiveProject(const std::string& projectId);
    const ActiveProject* findActiveProject(const std::string& projectId) const;
};

/// Deterministic ascending sort key extracted from an entity string ID (SPEC §17.6).
uint64_t entityOrderKey(const std::string& id);

}  // namespace clashdev
