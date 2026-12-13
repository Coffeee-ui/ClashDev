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

struct WeaponDef {
    bool has_weapon = false;
    int32_t damage = 0;
    int32_t atk_spd_ms = 1000;
    int32_t range_mt = 0;
    int32_t min_range_mt = 0;
    int32_t splash_radius_mt = 0;
    int32_t inner_splash_radius_mt = 1000;
    int32_t outer_falloff_bp = 5000;
    int32_t knockback_max_armor_bp = 1500;
    int32_t knockback_ticks = 6;
    int32_t armor_pierce_bp = 0;
    std::string targets = "all";
    int32_t proj_speed_mt_per_sec = 0;
    std::string dmg_scale = "dmg_scale_bp";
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
    WeaponDef weapon;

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

struct CampaignConstantsConfig {
    int32_t star1_pct_loot = 20;
    int32_t star2_pct_loot = 50;
    int32_t star3_pct_loot = 100;
    int32_t replay_loot_bp = 3500;
    std::map<int32_t, int32_t> replay_star_fraction_bp;
    std::vector<int32_t> replay_fatigue_bp;
    int32_t replay_window_sec = 3600;
};

struct LanConstantsConfig {
    int32_t snapshot_max_compressed_bytes = 15360;
    int32_t snapshot_max_raw_bytes = 65536;
    int32_t shield_sec = 900;
    int32_t peer_cooldown_sec = 3600;
    int32_t chest_daily_cap = 5;
    int32_t chest_minutes_of_production = 10;
    int32_t chest_gold_per_star = 2;
    int32_t connect_timeout_ms = 5000;
    int32_t read_timeout_ms = 5000;
    int32_t result_ack_timeout_ms = 5000;
};

struct CampaignStructureSpec {
    std::string type;
    int32_t level = 1;
    int32_t x = 0;
    int32_t y = 0;
};

struct CampaignWallsSpec {
    int32_t level = 0;
    std::vector<std::pair<int32_t, int32_t>> tiles;
};

struct CampaignMonsterSpec {
    std::string type;
    int32_t level = 1;
    int32_t x = 0;
    int32_t y = 0;
};

struct CampaignLevelDef {
    int32_t id = 0;
    int32_t act = 1;
    std::string name;
    int32_t recommended_th = 1;
    int32_t difficulty_tier = 1;
    bool is_boss = false;
    std::string tent;
    std::vector<CampaignStructureSpec> structures;
    CampaignWallsSpec walls;
    std::vector<CampaignMonsterSpec> monsters;
    ResourceCost first_clear_loot;
};

struct ConstantsConfig {
    int32_t tick_hz = 20;
    int32_t tick_ms = 50;
    int32_t map_w = 40;
    int32_t map_h = 40;
    int32_t raid_interval_sec = 1200;
    int32_t call_early_after_sec = 300;
    int32_t call_early_loot_bp = 11500;
    int32_t raid_grace_after_modal_sec = 20;
    int32_t raid_duration_cap_sec = 240;
    int32_t battle_duration_sec = 180;
    int32_t march_back_sec = 30;
    int32_t welcome_back_min_sec = 60;
    int64_t offline_max_process_sec = 2592000;
    int32_t builder_dispatch_delay_sec = 2;
    int32_t cancel_refund_queued_pct = 100;
    int32_t cancel_refund_active_pct = 75;
    int32_t instant_finish_build_sec_per_gold = 300;
    int32_t instant_finish_train_sec_per_gold = 240;
    int32_t instant_finish_hero_sec_per_gold = 120;
    int32_t instant_finish_min_gold = 1;
    int32_t heal_full_sec = 120;
    int32_t heal_food_pct_of_train_food = 20;
    int32_t plunder_stock_pct = 10;
    int32_t plunder_max_hours_of_production = 2;
    int32_t raid_loot_normal_minutes = 10;
    int32_t raid_loot_boss_minutes = 30;

    std::map<std::string, int32_t> wave_mid_share_pct;
    int32_t wave_floor_per_th = 250;
    int32_t wave_ceil_per_th = 900;
    int32_t wave_wall_score_cap_per_th = 300;
    int32_t wave_spawn_interval_ticks = 4;
    std::map<std::string, Rect> wave_spawn_edges;

    int32_t ai_aggro_tiles = 7;
    int32_t ai_leash_tiles = 12;
    int32_t ai_retarget_ticks = 10;
    int32_t ai_repath_ticks = 20;
    int32_t ai_campaign_wake_tiles = 10;

    int32_t xp_dmg_bp = 1500;
    int32_t xp_tank_bp = 1000;
    int32_t xp_kill_base = 15;
    int32_t xp_survival_base = 40;
    int32_t xp_retreat_mult_bp = 2500;
    int32_t xp_win_mult_bp = 10000;

    std::map<std::string, ResourceCost> worker_hire_cost;
    int64_t worker_upgrade_food_base = 0;
    int32_t worker_upgrade_time_base_sec = 0;
    int32_t worker_max_concurrent_upgrades = 2;

    int32_t barracks_housing_base = 12;
    int32_t barracks_housing_per_level = 6;
    int32_t barracks_queue_base = 4;
    int32_t barracks_train_speedup_bp_per_level = 500;

    CampaignConstantsConfig campaign;
    LanConstantsConfig lan;

    int32_t builder_hut_cost_n_scaling_bp = 16500;

    int32_t raid_bds_th_base = 150;
    int32_t raid_bds_archer_tower = 80;
    int32_t raid_bds_cannon = 95;
    int32_t raid_bds_mortar = 120;
    int32_t raid_bds_wall_base = 8;

    int32_t wave_budget_base_bp = 6500;
    int32_t wave_budget_step_bp = 200;
    int32_t wave_budget_boss_mult_bp = 13000;
    int32_t wave_boss_every_waves = 5;
    int32_t wave_budget_slope_max_wave = 15;

    int32_t wall_batch_max = 25;
    int32_t train_batch_max = 20;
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

struct UnitDef {
    int32_t type_id = 0;
    std::string id;
    std::string category = "combat";
    bool has_levels = true;
    std::vector<std::string> tags;
    int32_t base_hp = 0;
    int32_t base_dmg = 0;
    int32_t atk_spd_ms = 1000;
    int32_t range_mt = 1000;
    int32_t move_spd_mt_per_sec = 2000;
    int32_t armor_bp = 0;
    int32_t threat_score = 0;
    int32_t housing = 1;
    int32_t unlock_barracks_lv = 1;
    ResourceCost train_cost;
    int32_t train_time_sec = 0;
    int32_t proj_speed_mt_per_sec = 0;
    int32_t bonus_vs_cavalry_bp = 10000;
    int32_t bonus_vs_ranged_bp = 10000;
    int32_t armor_pierce_bp = 0;
    int32_t ranged_shield_block_bp = 0;
    int32_t shield_arc_deg = 0;
    std::string target_pref;

    bool hasTag(const std::string& tag) const;
};

using UnitBaseDef = UnitDef;

struct HeroDef {
    int32_t type_id = 1;
    int32_t base_hp = 850;
    int32_t base_dmg = 55;
    int32_t atk_spd_ms = 1100;
    int32_t range_mt = 1200;
    int32_t move_spd_mt_per_sec = 2400;
    int32_t armor_bp = 3000;
    int32_t xp_mult_bp = 12500;
    int32_t threat_base = 180;
    std::vector<std::string> tags;
    int32_t rally_duration_ms = 8000;
    int32_t rally_radius_mt = 6000;
    int32_t rally_move_bonus_bp = 3000;
    int32_t rally_atk_speed_bonus_bp = 2000;
    int32_t rally_cooldown_ms = 45000;
    int32_t recovery_ko_sec = 600;
    int32_t recovery_full_heal_sec = 180;
    int32_t gold_to_xp = 20;

    bool hasTag(const std::string& tag) const;
};

struct MonsterDef {
    int32_t type_id = 0;
    std::string id;
    int32_t base_hp = 0;
    int32_t hp_mult_bp = 10000;
    int32_t base_dmg = 0;
    int32_t atk_spd_ms = 1000;
    int32_t range_mt = 1000;
    int32_t move_spd_mt_per_sec = 2000;
    int32_t armor_bp = 0;
    int32_t threat_cost = 0;
    int32_t earliest_wave = 1;
    int32_t xp_tier_mult_bp = 10000;
    std::vector<std::string> tags;
    int32_t proj_speed_mt_per_sec = 0;
    int32_t wall_defense_mult_bp = 10000;
    int32_t cleave_radius_mt = 0;
    int32_t cleave_pct = 0;
    int32_t enrage_below_hp_pct = 0;
    int32_t enrage_move_bonus_bp = 0;
    int32_t enrage_atk_speed_bonus_bp = 0;
    bool has_burn = false;
    int32_t burn_radius_mt = 0;
    int32_t burn_dps = 0;
    int32_t burn_duration_ms = 0;
    bool has_slam = false;
    int32_t slam_every_ms = 0;
    int32_t slam_radius_mt = 0;
    int32_t slam_damage_pct = 0;

    bool hasTag(const std::string& tag) const;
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
    const BuildingDef* findBuildingByTypeId(int32_t typeId) const;
    const UnitDef* findUnit(const std::string& type) const;
    const UnitDef* findUnitByTypeId(int32_t typeId) const;
    const std::map<std::string, UnitDef>& allUnits() const { return units_by_name_; }
    const HeroDef& hero() const { return hero_; }
    int32_t heroBaseHp() const { return hero_.base_hp; }
    const MonsterDef* findMonster(const std::string& type) const;
    const std::vector<CampaignLevelDef>& campaignLevels() const { return campaign_levels_; }
    const CampaignLevelDef* findCampaignLevel(int32_t levelId) const;

    const TownHallLimit& thLimit(int32_t thLevel) const;
    int32_t maxTownHallLevel() const { return max_th_level_; }

    TerrainType tileAt(int32_t x, int32_t y) const;
    bool isWalkableTile(int32_t x, int32_t y) const;
    bool isFootprintInTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType expected) const;
    bool isAdjacentToTerrain(int32_t x, int32_t y, int32_t w, int32_t h, TerrainType target) const;

    ResourceCost scaledCost(const std::string& type, int32_t targetLevel) const;
    int32_t scaledBuildTimeSec(const std::string& type, int32_t targetLevel) const;
    int32_t scaledHp(const std::string& type, int32_t level) const;
    int32_t scaledDefenseDmg(const std::string& type, int32_t level) const;

    int32_t scaledUnitHp(const std::string& type, int32_t level) const;
    int32_t scaledUnitDmg(const std::string& type, int32_t level) const;
    int32_t scaledHeroHp(int32_t level) const;
    int32_t scaledHeroDmg(int32_t level) const;
    int32_t scaledMonsterHp(const std::string& type, int32_t level) const;
    int32_t scaledMonsterDmg(const std::string& type, int32_t level) const;
    int64_t cumulativeXpForLevel(int32_t level) const;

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

    std::map<std::string, UnitDef> units_by_name_;
    std::map<int32_t, std::string> unit_names_by_id_;
    HeroDef hero_;
    std::map<std::string, MonsterDef> monsters_by_name_;

    std::map<int32_t, TownHallLimit> th_limits_;
    int32_t max_th_level_ = 1;
    TownHallLimit empty_th_limit_;

    std::vector<CampaignLevelDef> campaign_levels_;
    std::vector<TerrainType> terrain_grid_;
};

}  // namespace clashdev
