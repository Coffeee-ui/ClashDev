#pragma once

#include <clashdev/config.h>
#include <clashdev/math.h>
#include <clashdev/pathfinding.h>
#include <clashdev/state.h>
#include <cstdint>
#include <string>
#include <vector>

namespace clashdev {

struct RenderBuffer;

enum class BattleMode : uint8_t {
    Raid = 0,
    Campaign = 1,
    LanAttack = 2
};

enum class BattleOutcome : uint8_t {
    Running = 0,
    Victory = 1,
    Defeat = 2,
    Retreat = 3
};

struct BattleBuildingInput {
    std::string id;
    std::string type;
    int32_t level = 1;
    int32_t grid_x = 0;
    int32_t grid_y = 0;
    int32_t max_hp = 0;
    int32_t current_hp = 0;
};

struct BattleMonsterSpawn {
    std::string id;
    std::string type;
    int32_t level = 1;
    int32_t x_mt = 0;
    int32_t y_mt = 0;
    int32_t spawn_tick = 0;
    bool is_garrison = false;
};

struct BattleSetup {
    std::string battle_id;
    BattleMode mode = BattleMode::Raid;
    uint64_t seed = 0;
    int32_t difficulty_tier = 1;
    int32_t duration_cap_sec = 240;
    int32_t wave_number = 1;
    bool is_boss_wave = false;
    bool call_early = false;
    int32_t campaign_level_id = 0;
    int64_t now_epoch_ms = 0;
    int32_t town_hall_level = 1;
    bool has_terrain_blocks = true;
    std::string defender_player_id;
    std::string defender_village_name;
    bool headless_verify = false;

    std::vector<BattleBuildingInput> defender_buildings;
    std::vector<TroopState> defender_troops;
    HeroState defender_hero;
    bool include_defender_hero = false;

    std::vector<TroopState> attacker_troops;
    HeroState attacker_hero;
    bool include_attacker_hero = false;

    std::vector<BattleMonsterSpawn> monster_spawns;
};

struct BattleCommand {
    enum class Type : uint8_t {
        DeployUnit = 0,
        UseHeroRally = 1,
        Retreat = 2
    };

    Type type = Type::DeployUnit;
    std::string unit_id;
    int32_t x_mt = 0;
    int32_t y_mt = 0;
    int32_t tick = -1;
    int32_t spawn_type_id = 0;
    int32_t spawn_level = 1;
};

struct BattleEvent {
    std::string type;
    std::string id;
    int32_t level = 0;
    int32_t stars = 0;
    int32_t destruction_pct = 0;
    std::string outcome;
};

struct BattleBuildingEntity {
    uint32_t entity_id = 0;
    std::string source_id;
    std::string type;
    int32_t type_id = 0;
    int32_t level = 1;
    int32_t grid_x = 0;
    int32_t grid_y = 0;
    int32_t width = 1;
    int32_t height = 1;
    int32_t hp = 0;
    int32_t max_hp = 0;
    int32_t invuln_floor_hp = 0;
    bool is_wall = false;
    bool is_defense = false;
    bool is_resource = false;
    bool is_tent = false;
    bool is_town_hall = false;
    bool is_countable = false;
    bool destroyed = false;
    int32_t attack_cd_ticks = 0;
    int32_t fire_anim_ticks = 0;
    uint32_t target_entity_id = 0;
    int32_t retarget_ticks = 0;
};

struct BattleUnitEntity {
    uint32_t entity_id = 0;
    std::string source_id;
    std::string type;
    uint16_t render_kind = 2;  // 2 unit, 3 monster
    int32_t type_id = 0;
    int32_t level = 1;
    uint8_t team = 0;  // 0 defender, 1 attacker/monster (or in campaign/LAN: 0 player attacker, 1 defender)
    bool is_player_owned = false;
    bool is_hero = false;
    bool is_boss = false;
    bool is_heavy = false;
    bool is_ranged = false;
    bool is_cavalry = false;
    bool is_infantry = false;
    bool is_tank = false;
    bool is_frontal_shield = false;

    int32_t x_mt = 0;
    int32_t y_mt = 0;
    int32_t home_x_mt = 0;
    int32_t home_y_mt = 0;
    int32_t facing_dx = 1000;
    int32_t facing_dy = 0;

    int32_t hp = 0;
    int32_t max_hp = 0;
    int32_t base_dmg = 0;
    int32_t atk_interval_ticks = 20;
    int32_t range_mt = 1000;
    int32_t move_spd_mt_per_sec = 2000;
    int32_t armor_bp = 0;
    int32_t armor_pierce_bp = 0;
    int32_t proj_speed_mt_per_sec = 0;
    int32_t bonus_vs_cavalry_bp = 10000;
    int32_t bonus_vs_ranged_bp = 10000;
    int32_t wall_defense_mult_bp = 10000;
    int32_t ranged_shield_block_bp = 0;
    int32_t xp_tier_mult_bp = 10000;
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
    int32_t slam_every_ticks = 0;
    int32_t slam_radius_mt = 0;
    int32_t slam_damage_pct = 0;
    std::string target_pref;

    int32_t atk_cd_ticks = 0;
    int32_t attack_anim_ticks = 0;
    int32_t knockback_ticks = 0;
    int32_t retarget_ticks = 0;
    int32_t repath_ticks = 0;

    bool rally_active = false;
    int32_t rally_ticks = 0;
    int32_t rally_cd_ticks = 0;
    bool enraged = false;
    int32_t burn_ticks = 0;
    int32_t burn_tick_dmg = 0;
    int32_t slam_cd_ticks = 0;

    bool awake = true;
    uint32_t target_entity_id = 0;
    bool target_is_building = false;
    std::vector<Tile> path;
    size_t path_index = 0;

    int64_t start_xp = 0;
    int64_t milli_xp = 0;
    bool alive = true;
    bool deployed = true;
};

struct BattleProjectile {
    uint32_t entity_id = 0;
    uint16_t type_id = 1;
    uint8_t team = 0;
    uint32_t source_entity_id = 0;
    int32_t source_x_mt = 0;
    int32_t source_y_mt = 0;
    int32_t x_mt = 0;
    int32_t y_mt = 0;
    uint32_t target_entity_id = 0;
    bool target_is_building = false;
    int32_t target_x_mt = 0;
    int32_t target_y_mt = 0;
    int32_t damage = 0;
    int32_t pre_armor_dmg = 0;
    int32_t armor_pierce_bp = 0;
    int32_t splash_radius_mt = 0;
    int32_t inner_splash_radius_mt = 1000;
    int32_t outer_falloff_bp = 5000;
    int32_t knockback_max_armor_bp = 1500;
    int32_t knockback_ticks = 6;
    int32_t ticks_remaining = 1;
    bool is_mortar = false;
    bool is_tower = false;
};

struct BattleFx {
    uint32_t entity_id = 0;
    uint16_t type_id = 1;  // 1=shield_block, 2=hit, 3=cleave, 4=rally
    int32_t x_mt = 0;
    int32_t y_mt = 0;
    int32_t ticks_remaining = 6;
};

struct UnitBattleFate {
    std::string id;
    std::string type;
    int32_t start_level = 1;
    int32_t final_level = 1;
    int64_t xp_gained = 0;
    int32_t final_hp = 0;
    int32_t max_hp = 0;
    bool survived = true;
    bool is_hero = false;
    int64_t start_xp = 0;
    int64_t final_xp = 0;
    int64_t next_level_xp = 0;
    bool permanently_lost = false;
    bool returning = false;
};

struct PendingMonsterSpawn {
    BattleMonsterSpawn spec;
    bool spawned = false;
};

struct BattleResult {
    std::string battle_id;
    BattleMode mode = BattleMode::Raid;
    BattleOutcome outcome = BattleOutcome::Running;
    int32_t ticks = 0;
    int32_t destruction_pct = 0;
    int32_t stars = 0;
    int32_t wave_number = 1;
    bool is_boss_wave = false;
    bool call_early = false;
    int32_t campaign_level_id = 0;
    bool is_replay = false;
    int32_t new_claimed_pct = 0;
    int32_t fatigue_bp = 10000;
    int64_t now_epoch_ms = 0;
    uint64_t state_hash = 0;
    std::string defender_player_id;
    std::string defender_village_name;
    uint64_t lan_result_hash = 0;
    ResourceBundle loot_gained;
    ResourceBundle plunder_lost;
    std::vector<UnitBattleFate> unit_fates;
};

class BattleSim {
public:
    static BattleSim create(const GameConfig& config, const BattleSetup& setup);
    static std::vector<Tile> computeHomeTiles(const GameConfig& config,
                                              const std::vector<BattleBuildingInput>& buildings,
                                              size_t neededCount);

    void command(const BattleCommand& cmd);
    std::vector<BattleEvent> step();

    BattleOutcome outcome() const { return outcome_; }
    bool isEnded() const { return outcome_ != BattleOutcome::Running; }
    int32_t tick() const { return tick_; }
    int32_t destructionPct() const;
    int32_t stars() const;
    uint64_t stateHash() const;
    uint64_t lanResultHash() const;

    const BattleSetup& setup() const { return setup_; }
    const std::vector<BattleBuildingEntity>& buildings() const { return buildings_; }
    const std::vector<BattleUnitEntity>& units() const { return units_; }
    const std::vector<BattleUnitEntity>& reserveAttackers() const { return reserve_attackers_; }
    const std::vector<BattleProjectile>& projectiles() const { return projectiles_; }
    const std::vector<BattleFx>& fx() const { return fx_; }
    bool timerStarted() const { return timer_started_; }
    int32_t timeRemainingSec() const;
    int32_t heroRallyCdSec() const;
    bool heroRallyReady() const;
    bool heroAlive() const;
    void setNowEpochMs(int64_t epochMs) { setup_.now_epoch_ms = epochMs; }
    bool canDeployUnit(const std::string& unitId, ErrorCode* outErr) const;

    BattleResult buildResult(const GameState& homeState, const GameConfig& config) const;
    static void applyResultToGameState(GameState& state,
                                         const GameConfig& config,
                                         const BattleResult& result);

    void fillRender(RenderBuffer& buf, const GameConfig& config, const std::string& selectedId = "") const;

private:
    void rebuildOccupancy();
    void applyCommand(const BattleCommand& cmd);
    void spawnDueMonsters();
    void updateTimersAndStatuses();
    void retargetAll();
    void moveAll();
    void attackAll();
    void resolveProjectiles();
    void processDeaths(std::vector<BattleEvent>& outEvents);
    void checkEndConditions(std::vector<BattleEvent>& outEvents);

    BattleUnitEntity* findUnit(uint32_t id);
    const BattleUnitEntity* findUnit(uint32_t id) const;
    BattleBuildingEntity* findBuilding(uint32_t id);
    const BattleBuildingEntity* findBuilding(uint32_t id) const;
    void pickTargetForUnit(BattleUnitEntity& u);
    void pickTargetForBuilding(BattleBuildingEntity& b);
    void applyDamageToUnit(BattleUnitEntity& target, int32_t dmg, int32_t preArmorDmg, BattleUnitEntity* attacker, bool isRangedProj);
    void applyDamageToBuilding(BattleBuildingEntity& target, int32_t dmg, BattleUnitEntity* attacker, std::vector<BattleEvent>& events);
    void emitFx(uint16_t typeId, int32_t xMt, int32_t yMt, int32_t ticks);
    void finalizeOutcome(BattleOutcome res, std::vector<BattleEvent>& outEvents);

    GameConfig config_;
    BattleSetup setup_;
    Rng rng_{};
    Occupancy occ_;
    uint32_t next_id_ = 1;
    int32_t tick_ = 0;
    BattleOutcome outcome_ = BattleOutcome::Running;
    bool timer_started_ = false;
    int32_t active_ticks_ = 0;
    int32_t total_countable_ = 0;
    int32_t destroyed_countable_ = 0;
    bool tent_destroyed_ = false;
    bool retreat_requested_ = false;

    std::vector<BattleBuildingEntity> buildings_;
    std::vector<BattleUnitEntity> units_;
    std::vector<BattleUnitEntity> reserve_attackers_;
    std::vector<PendingMonsterSpawn> pending_spawns_;
    std::vector<BattleCommand> queued_commands_;
    std::vector<BattleProjectile> projectiles_;
    std::vector<BattleFx> fx_;
};

}  // namespace clashdev
