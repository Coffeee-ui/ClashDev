#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <vector>

namespace clashdev {

struct ResourceCost {
    int64_t wood = 0;
    int64_t stone = 0;
    int64_t food = 0;
    int64_t gold = 0;
};

struct Rect {
    int32_t x0 = 0;
    int32_t y0 = 0;
    int32_t x1 = 0;
    int32_t y1 = 0;
};

enum class TerrainType : uint8_t {
    Open = 0,
    Forest = 1,
    Rock = 2,
    Water = 3,
    Shore = 4,
    Grass = 5,
    GoldVein = 6
};

struct BuildingDef {
    int32_t type_id = 0;
    std::string id;
    int32_t width = 1;
    int32_t height = 1;
    int32_t base_hp = 0;
    bool has_levels = false;
    std::vector<std::string> tags;
    ResourceCost base_cost;
    int32_t base_time_sec = 0;
    std::string hp_scale;
    bool has_rebuild = false;
    ResourceCost rebuild_cost;
    int32_t rebuild_time_sec = 0;
    int32_t invulnerable_floor_hp = 0;

    bool hasTag(const std::string& tag) const;
};

struct TownHallLimit {
    int32_t th_level = 1;
    std::map<std::string, int32_t> building_caps;
    int32_t gold_mine_cap = 0;
    int32_t queue_slots = 1;
    int32_t max_unit_lv = 3;

    int32_t capFor(const std::string& type) const;
};

struct TablesConfig {
    std::vector<int32_t> hp_scale_bp;
    std::vector<int32_t> dmg_scale_bp;
    std::vector<int32_t> wall_hp_scale_bp;
    std::vector<int32_t> bds_defense_bp;
    std::vector<int32_t> bds_wall_bp;
    std::vector<int32_t> bds_unit_bp;
    std::vector<int32_t> bds_hero_bp;
    std::vector<int32_t> cost_scale_bp;
    std::vector<int32_t> time_scale_milli;
    std::vector<int32_t> xp_next;
    std::vector<int32_t> builder_speed_bp;
};

struct EconomyConfig {
    int64_t offline_full_cap_sec = 0;
    int64_t offline_overflow_cap_sec = 0;
    int32_t offline_overflow_pct = 0;
    int64_t base_woodcutter_per_hr = 0;
    int64_t base_miner_per_hr = 0;
    int64_t base_farm_per_hr = 0;
    int64_t base_fishing_port_per_hr = 0;
    int64_t base_gold_mine_per_miner_per_hr = 0;
    int32_t building_level_bonus_bp = 0;
    int32_t worker_level_bonus_bp = 0;
    int32_t gold_miner_level_bonus_bp = 0;
    int32_t gold_mine_level_bonus_bp = 0;
    int32_t forest_edge_bonus_bp = 10000;
};

struct ConstantsConfig {
    int32_t tick_hz = 20;
    int32_t tick_ms = 50;
    int32_t map_w = 40;
    int32_t map_h = 40;
    int32_t raid_interval_sec = 1200;
    int32_t welcome_back_min_sec = 60;
    int64_t offline_max_process_sec = 2592000;
    int32_t builder_dispatch_delay_sec = 2;
    int32_t cancel_refund_queued_pct = 100;
    int32_t cancel_refund_active_pct = 75;
    int32_t instant_finish_build_sec_per_gold = 300;
    int32_t instant_finish_train_sec_per_gold = 240;
    int32_t instant_finish_hero_sec_per_gold = 120;
    int32_t instant_finish_min_gold = 1;
    std::map<std::string, ResourceCost> worker_hire_cost;
    int64_t worker_upgrade_food_base = 0;
    int32_t worker_upgrade_time_base_sec = 0;
    int32_t worker_max_concurrent_upgrades = 2;
    int32_t builder_hut_cost_n_scaling_bp = 16500;
};

struct StarterBuildingSpec {
    std::string type;
    int32_t x = 0;
    int32_t y = 0;
};

struct StarterWorkerSpec {
    std::string type;
    int32_t level = 1;
    std::string building_type;
};

struct StarterArmySpec {
    std::string type;
    int32_t count = 0;
};

struct StarterConfig {
    ResourceCost resources;
    std::vector<StarterBuildingSpec> buildings;
    int32_t gold_mine_x = 0;
    int32_t gold_mine_y = 0;
    std::string gold_mine_state;
    std::vector<StarterArmySpec> army;
    std::vector<StarterWorkerSpec> workers;
    bool tutorial_free_archer_tower = false;
};

struct UnitBaseDef {
    int32_t type_id = 0;
    std::string id;
    int32_t base_hp = 0;
};

class GameConfig {
public:
    static GameConfig load(const std::string& configJson, const std::string& campaignJson);

    bool isValid() const { return valid_; }
    const std::string& loadError() const { return load_error_; }
    int32_t schemaVersion() const { return schema_version_; }
    int32_t dataPatchVersion() const { return data_patch_version_; }
    int32_t engineMinVersion() const { return engine_min_version_; }
    std::string sha256Hex() const { return sha256_hex_; }

    const ConstantsConfig& constants() const { return constants_; }
    const TablesConfig& tables() const { return tables_; }
    const EconomyConfig& economy() const { return economy_; }
    const StarterConfig& starter() const { return starter_; }
    const std::vector<std::string>& crests() const { return crests_; }
    const std::vector<std::string>& emotes() const { return emotes_; }

    const BuildingDef& building(int32_t typeId) const;
    const BuildingDef* findBuilding(const std::string& type) const;
    const UnitBaseDef* findUnit(const std::string& type) const;
    int32_t heroBaseHp() const { return hero_base_hp_; }

    const TownHallLimit& thLimit(int32_t thLevel) const;
    int32_t maxTownHallLevel() const { return max_th_level_; }

    TerrainType tileAt(int32_t x, int32_t y) const;
    bool isFootprintInTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType expected) const;
    bool isAdjacentToTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType target) const;

    ResourceCost scaledCost(const std::string& type, int32_t targetLevel) const;
    int32_t scaledBuildTimeSec(const std::string& type, int32_t targetLevel) const;
    int32_t scaledHp(const std::string& type, int32_t level) const;

    ResourceCost builderHutCost(int32_t hutNumber) const;
    int32_t builderHutTimeSec(int32_t hutNumber) const;

    int64_t workerUpgradeFood(int32_t targetLevel) const;
    int32_t workerUpgradeTimeSec(int32_t targetLevel) const;

    bool hasCrest(const std::string& crestId) const;

private:
    bool valid_ = false;
    std::string load_error_;
    int32_t schema_version_ = 1;
    int32_t data_patch_version_ = 0;
    int32_t engine_min_version_ = 1;
    std::string sha256_hex_;

    ConstantsConfig constants_;
    TablesConfig tables_;
    EconomyConfig economy_;
    StarterConfig starter_;
    std::vector<std::string> crests_;
    std::vector<std::string> emotes_;

    std::map<std::string, BuildingDef> buildings_by_name_;
    std::map<int32_t, std::string> building_names_by_id_;
    BuildingDef empty_building_;

    std::map<std::string, UnitBaseDef> units_by_name_;
    int32_t hero_base_hp_ = 0;

    std::map<int32_t, TownHallLimit> th_limits_;
    int32_t max_th_level_ = 1;
    TownHallLimit empty_th_limit_;

    std::vector<TerrainType> terrain_grid_;
};

}  // namespace clashdev
