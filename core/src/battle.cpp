#include <clashdev/battle.h>
#include <clashdev/army.h>
#include <clashdev/campaign.h>
#include <clashdev/economy.h>
#include <clashdev/engine.h>
#include <clashdev/math.h>

#include <algorithm>
#include <cstdlib>
#include <cstring>

namespace clashdev {
namespace {

uint64_t mix64(uint64_t h, uint64_t v) {
    h ^= v;
    h *= 1099511628211ULL;
    return h;
}

int32_t atkTicksFromMs(int32_t atkMs, int32_t tickMs) {
    return static_cast<int32_t>(std::max<int64_t>(1, div_rnd(atkMs, std::max<int32_t>(1, tickMs))));
}

TargetSpec buildingTargetSpec(const BattleBuildingEntity& b, int32_t rangeMt, int32_t minRangeMt = 0) {
    TargetSpec t;
    t.x0 = b.grid_x;
    t.y0 = b.grid_y;
    t.w = b.width;
    t.h = b.height;
    t.range_mt = rangeMt;
    t.min_range_mt = minRangeMt;
    t.is_point = false;
    return t;
}

TargetSpec unitTargetSpec(const BattleUnitEntity& u, int32_t rangeMt, int32_t minRangeMt = 0) {
    TargetSpec t;
    t.range_mt = rangeMt;
    t.min_range_mt = minRangeMt;
    t.is_point = true;
    t.point_x_mt = u.x_mt;
    t.point_y_mt = u.y_mt;
    return t;
}

int64_t distSqPointMt(int32_t x1, int32_t y1, int32_t x2, int32_t y2) {
    const int64_t dx = static_cast<int64_t>(x1) - x2;
    const int64_t dy = static_cast<int64_t>(y1) - y2;
    return dx * dx + dy * dy;
}

int32_t signClampDir(int32_t d) {
    if (d > 0) return 1000;
    if (d < 0) return -1000;
    return 0;
}

uint16_t projectileTypeIdFor(const std::string& sourceType, bool isMortar) {
    if (isMortar) return 5;
    if (sourceType == "cannon") return 4;
    if (sourceType == "crossbowman") return 2;
    if (sourceType == "goblin_slinger") return 3;
    return 1;  // arrow (archer / archer_tower)
}

void writeU16Le(uint8_t* p, uint16_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFFu);
    p[1] = static_cast<uint8_t>((v >> 8u) & 0xFFu);
}

void writeU32Le(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>(v & 0xFFu);
    p[1] = static_cast<uint8_t>((v >> 8u) & 0xFFu);
    p[2] = static_cast<uint8_t>((v >> 16u) & 0xFFu);
    p[3] = static_cast<uint8_t>((v >> 24u) & 0xFFu);
}

void writeI32Le(uint8_t* p, int32_t v) {
    writeU32Le(p, static_cast<uint32_t>(v));
}

uint32_t parseNumericSuffixId(const std::string& id) {
    uint64_t val = 0;
    bool hasDigit = false;
    for (size_t i = id.size(); i > 0; --i) {
        const char c = id[i - 1];
        if (c < '0' || c > '9') {
            break;
        }
        hasDigit = true;
    }
    if (!hasDigit) {
        uint32_t h = 2166136261u;
        for (const char ch : id) {
            h ^= static_cast<uint8_t>(ch);
            h *= 16777619u;
        }
        return h;
    }
    size_t pos = id.size();
    while (pos > 0 && id[pos - 1] >= '0' && id[pos - 1] <= '9') {
        --pos;
    }
    for (size_t i = pos; i < id.size(); ++i) {
        val = val * 10ULL + static_cast<uint64_t>(id[i] - '0');
    }
    return static_cast<uint32_t>(val);
}

uint8_t buildingRenderState(const std::string& state) {
    if (state == "constructing") return 1;
    if (state == "upgrading") return 2;
    if (state == "ruined") return 3;
    if (state == "damaged") return 4;
    return 0;
}

}  // namespace

std::vector<Tile> BattleSim::computeHomeTiles(const GameConfig& config,
                                              const std::vector<BattleBuildingInput>& buildings,
                                              size_t neededCount) {
    std::vector<Tile> out;
    if (neededCount == 0) {
        return out;
    }

    int32_t thX0 = 18;
    int32_t thY0 = 18;
    int32_t thW = 4;
    int32_t thH = 4;
    for (const auto& b : buildings) {
        if (b.type == "town_hall") {
            const BuildingDef* def = config.findBuilding(b.type);
            thX0 = b.grid_x;
            thY0 = b.grid_y;
            thW = def ? def->width : 4;
            thH = def ? def->height : 4;
            break;
        }
    }

    Occupancy occ;
    const int32_t mapW = config.constants().map_w;
    const int32_t mapH = config.constants().map_h;
    for (int32_t y = 0; y < mapH; ++y) {
        for (int32_t x = 0; x < mapW; ++x) {
            if (!config.isWalkableTile(x, y)) {
                occ.set(x, y, 1);
            }
        }
    }
    for (const auto& b : buildings) {
        const BuildingDef* def = config.findBuilding(b.type);
        const int32_t bw = def ? def->width : 1;
        const int32_t bh = def ? def->height : 1;
        for (int32_t dy = 0; dy < bh; ++dy) {
            for (int32_t dx = 0; dx < bw; ++dx) {
                occ.set(b.grid_x + dx, b.grid_y + dy, 1);
            }
        }
    }

    // SPEC §21.9: scan tiles by increasing Chebyshev distance 3..6 from TH footprint, y asc, x asc
    for (int32_t d = 3; d <= 6 && out.size() < neededCount; ++d) {
        for (int32_t y = 0; y < mapH && out.size() < neededCount; ++y) {
            for (int32_t x = 0; x < mapW && out.size() < neededCount; ++x) {
                if (occ.at(x, y) != 0) continue;
                int32_t dx = 0;
                if (x < thX0) dx = thX0 - x;
                else if (x >= thX0 + thW) dx = x - (thX0 + thW - 1);
                int32_t dy = 0;
                if (y < thY0) dy = thY0 - y;
                else if (y >= thY0 + thH) dy = y - (thY0 + thH - 1);
                if (std::max(dx, dy) == d) {
                    out.push_back(Tile{x, y});
                    occ.set(x, y, 1);
                }
            }
        }
    }

    // Fallback scan if ring 3..6 was completely occupied
    for (int32_t y = 0; y < mapH && out.size() < neededCount; ++y) {
        for (int32_t x = 0; x < mapW && out.size() < neededCount; ++x) {
            if (occ.at(x, y) == 0) {
                out.push_back(Tile{x, y});
                occ.set(x, y, 1);
            }
        }
    }

    return out;
}

BattleSim BattleSim::create(const GameConfig& config, const BattleSetup& setup) {
    BattleSim sim;
    sim.config_ = config;
    sim.setup_ = setup;
    sim.rng_ = Rng{setup.seed};
    sim.timer_started_ = (setup.mode == BattleMode::Raid);

    const int32_t tickMs = config.constants().tick_ms;

    // Sort defender buildings by entityOrderKey(id) for deterministic entity_id assignment
    std::vector<BattleBuildingInput> sortedBlds = setup.defender_buildings;
    std::sort(sortedBlds.begin(), sortedBlds.end(), [](const BattleBuildingInput& a, const BattleBuildingInput& b) {
        return entityOrderKey(a.id) < entityOrderKey(b.id);
    });

    for (const auto& bi : sortedBlds) {
        const BuildingDef* def = config.findBuilding(bi.type);
        if (!def) continue;
        BattleBuildingEntity b;
        b.entity_id = sim.next_id_++;
        b.source_id = bi.id;
        b.type = bi.type;
        b.type_id = def->type_id;
        b.level = bi.level;
        b.grid_x = bi.grid_x;
        b.grid_y = bi.grid_y;
        b.width = def->width;
        b.height = def->height;
        b.max_hp = (bi.max_hp > 0) ? bi.max_hp : config.scaledHp(bi.type, bi.level);
        b.hp = (bi.current_hp > 0) ? std::min(bi.current_hp, b.max_hp) : b.max_hp;
        b.invuln_floor_hp = (setup.mode == BattleMode::Raid) ? def->invulnerable_floor_hp : 0;
        b.is_wall = def->hasTag("wall");
        b.is_defense = def->hasTag("defense");
        b.is_resource = def->hasTag("resource");
        b.is_tent = def->hasTag("tent");
        b.is_town_hall = (bi.type == "town_hall");
        b.is_countable = !b.is_wall;
        if (b.is_countable) {
            sim.total_countable_ += 1;
        }
        sim.buildings_.push_back(b);
    }

    auto makePlayerEntity = [&](const std::string& id,
                                const std::string& type,
                                int32_t level,
                                int64_t startXp,
                                int32_t curHp,
                                bool isHero,
                                uint8_t team,
                                bool playerOwned,
                                bool deployed,
                                int32_t xMt,
                                int32_t yMt) {
        BattleUnitEntity u;
        u.entity_id = (deployed || setup.mode != BattleMode::LanAttack) ? sim.next_id_++ : 0u;
        u.source_id = id;
        u.type = type;
        u.render_kind = 2;
        u.level = level;
        u.start_xp = startXp;
        u.team = team;
        u.is_player_owned = playerOwned;
        u.is_hero = isHero;
        u.deployed = deployed;
        u.x_mt = xMt;
        u.y_mt = yMt;
        u.home_x_mt = xMt;
        u.home_y_mt = yMt;

        if (isHero) {
            const HeroDef& h = config.hero();
            u.type_id = h.type_id;
            u.max_hp = config.scaledHeroHp(level);
            u.hp = (curHp > 0) ? std::min(curHp, u.max_hp) : u.max_hp;
            u.base_dmg = config.scaledHeroDmg(level);
            u.atk_interval_ticks = atkTicksFromMs(h.atk_spd_ms, tickMs);
            u.range_mt = h.range_mt;
            u.move_spd_mt_per_sec = h.move_spd_mt_per_sec;
            u.armor_bp = h.armor_bp;
            u.is_tank = true;
            u.is_infantry = true;
        } else if (const UnitDef* def = config.findUnit(type)) {
            u.type_id = def->type_id;
            u.max_hp = config.scaledUnitHp(type, level);
            u.hp = (curHp > 0) ? std::min(curHp, u.max_hp) : u.max_hp;
            u.base_dmg = config.scaledUnitDmg(type, level);
            u.atk_interval_ticks = atkTicksFromMs(def->atk_spd_ms, tickMs);
            u.range_mt = def->range_mt;
            u.move_spd_mt_per_sec = def->move_spd_mt_per_sec;
            u.armor_bp = def->armor_bp;
            u.armor_pierce_bp = def->armor_pierce_bp;
            u.proj_speed_mt_per_sec = def->proj_speed_mt_per_sec;
            u.bonus_vs_cavalry_bp = def->bonus_vs_cavalry_bp;
            u.bonus_vs_ranged_bp = def->bonus_vs_ranged_bp;
            u.ranged_shield_block_bp = def->ranged_shield_block_bp;
            u.target_pref = def->target_pref;
            u.is_ranged = def->hasTag("ranged");
            u.is_cavalry = def->hasTag("cavalry");
            u.is_infantry = def->hasTag("infantry");
            u.is_tank = def->hasTag("tank");
            u.is_frontal_shield = def->hasTag("frontal_shield");
        }
        return u;
    };

    // Defenders (Hero first, then sorted troops, stationed at HomeTile(i))
    std::vector<TroopState> sortedDef = setup.defender_troops;
    std::sort(sortedDef.begin(), sortedDef.end(), [](const TroopState& a, const TroopState& b) {
        return entityOrderKey(a.id) < entityOrderKey(b.id);
    });
    const bool hasDefHero = setup.include_defender_hero && setup.defender_hero.state == "stationed";
    const size_t defCount = (hasDefHero ? 1 : 0) + sortedDef.size();
    const std::vector<Tile> homeTiles = computeHomeTiles(config, sortedBlds, defCount);
    size_t tileIdx = 0;
    const uint8_t defTeam = (setup.mode == BattleMode::Raid) ? 0 : 1;
    const bool defOwned = (setup.mode == BattleMode::Raid);

    if (hasDefHero && tileIdx < homeTiles.size()) {
        const Tile& ht = homeTiles[tileIdx++];
        sim.units_.push_back(makePlayerEntity(
            setup.defender_hero.id, "hero", setup.defender_hero.level, setup.defender_hero.xp,
            setup.defender_hero.current_hp,
            true, defTeam, defOwned, true, ht.x * 1000 + 500, ht.y * 1000 + 500));
    }
    for (const auto& t : sortedDef) {
        if (t.state != "stationed") continue;
        const Tile ht = (tileIdx < homeTiles.size()) ? homeTiles[tileIdx++] : Tile{18, 15};
        sim.units_.push_back(makePlayerEntity(
            t.id, t.type, t.level, t.xp, t.current_hp,
            false, defTeam, defOwned, true, ht.x * 1000 + 500, ht.y * 1000 + 500));
    }

    // Attacker troops & hero (Campaign / LAN Attack, awaiting DEPLOY_UNIT; accept stationed or checkpoint away)
    if (setup.include_attacker_hero &&
        (setup.attacker_hero.state == "stationed" || setup.attacker_hero.state == "away")) {
        BattleUnitEntity heroEnt = makePlayerEntity(
            setup.attacker_hero.id, "hero", setup.attacker_hero.level, setup.attacker_hero.xp,
            setup.attacker_hero.current_hp,
            true, 0, true, false, 0, 0);
        if (setup.mode == BattleMode::LanAttack) {
            sim.reserve_attackers_.push_back(std::move(heroEnt));
        } else {
            sim.units_.push_back(std::move(heroEnt));
        }
    }
    std::vector<TroopState> sortedAtk = setup.attacker_troops;
    std::sort(sortedAtk.begin(), sortedAtk.end(), [](const TroopState& a, const TroopState& b) {
        return entityOrderKey(a.id) < entityOrderKey(b.id);
    });
    for (const auto& t : sortedAtk) {
        if (t.state != "stationed" && t.state != "away") continue;
        BattleUnitEntity trEnt = makePlayerEntity(
            t.id, t.type, t.level, t.xp, t.current_hp,
            false, 0, true, false, 0, 0);
        if (setup.mode == BattleMode::LanAttack) {
            sim.reserve_attackers_.push_back(std::move(trEnt));
        } else {
            sim.units_.push_back(std::move(trEnt));
        }
    }

    // Monsters (either scheduled raid spawns or campaign garrison)
    for (const auto& ms : setup.monster_spawns) {
        PendingMonsterSpawn p;
        p.spec = ms;
        p.spawned = false;
        sim.pending_spawns_.push_back(p);
    }

    sim.rebuildOccupancy();
    // Spawn tick 0 monsters immediately so initial occupancy/render includes garrison or wave start if 0
    sim.spawnDueMonsters();
    return sim;
}

void BattleSim::rebuildOccupancy() {
    const int32_t mapW = config_.constants().map_w;
    const int32_t mapH = config_.constants().map_h;
    for (int32_t y = 0; y < mapH; ++y) {
        for (int32_t x = 0; x < mapW; ++x) {
            const bool blocked = setup_.has_terrain_blocks && !config_.isWalkableTile(x, y);
            occ_.set(x, y, blocked ? 1 : 0);
        }
    }
    for (const auto& b : buildings_) {
        if (b.destroyed) continue;
        const uint8_t code = b.is_wall ? 2 : 1;
        for (int32_t dy = 0; dy < b.height; ++dy) {
            for (int32_t dx = 0; dx < b.width; ++dx) {
                occ_.set(b.grid_x + dx, b.grid_y + dy, code);
            }
        }
    }
}

void BattleSim::command(const BattleCommand& cmd) {
    BattleCommand c = cmd;
    if (c.tick < tick_) {
        c.tick = tick_;
    }
    queued_commands_.push_back(c);
}

void BattleSim::applyCommand(const BattleCommand& cmd) {
    if (cmd.type == BattleCommand::Type::Retreat) {
        retreat_requested_ = true;
        return;
    }

    if (cmd.type == BattleCommand::Type::UseHeroRally) {
        const HeroDef& hdef = config_.hero();
        const int32_t tickMs = config_.constants().tick_ms;
        BattleUnitEntity* hero = nullptr;
        for (auto& u : units_) {
            if (u.is_hero && u.team == 0 && u.alive && u.deployed && u.rally_cd_ticks == 0) {
                hero = &u;
                break;
            }
        }
        if (!hero) return;

        hero->rally_cd_ticks = atkTicksFromMs(hdef.rally_cooldown_ms, tickMs);
        const int32_t durTicks = atkTicksFromMs(hdef.rally_duration_ms, tickMs);
        const int64_t r2 = static_cast<int64_t>(hdef.rally_radius_mt) * hdef.rally_radius_mt;
        for (auto& ally : units_) {
            if (ally.team == 0 && ally.alive && ally.deployed) {
                if (distSqPointMt(hero->x_mt, hero->y_mt, ally.x_mt, ally.y_mt) <= r2) {
                    ally.rally_active = true;
                    ally.rally_ticks = durTicks;
                }
            }
        }
        emitFx(4, hero->x_mt, hero->y_mt, 10);
        return;
    }

    if (cmd.type == BattleCommand::Type::DeployUnit) {
        if (setup_.mode == BattleMode::LanAttack) {
            if (!cmd.unit_id.empty()) {
                for (auto& r : reserve_attackers_) {
                    if (r.source_id == cmd.unit_id && !r.deployed) {
                        r.deployed = true;
                        BattleUnitEntity spawned = r;
                        spawned.entity_id = next_id_++;
                        spawned.deployed = true;
                        spawned.alive = true;
                        spawned.x_mt = cmd.x_mt;
                        spawned.y_mt = cmd.y_mt;
                        spawned.home_x_mt = cmd.x_mt;
                        spawned.home_y_mt = cmd.y_mt;
                        units_.push_back(std::move(spawned));
                        if (!timer_started_) {
                            timer_started_ = true;
                        }
                        break;
                    }
                }
            } else if (cmd.spawn_type_id > 0) {
                const int32_t tickMs = config_.constants().tick_ms;
                BattleUnitEntity spawned;
                spawned.entity_id = next_id_++;
                spawned.source_id = "verify_" + std::to_string(spawned.entity_id);
                spawned.render_kind = 2;
                spawned.team = 0;
                spawned.is_player_owned = true;
                spawned.deployed = true;
                spawned.alive = true;
                spawned.x_mt = cmd.x_mt;
                spawned.y_mt = cmd.y_mt;
                spawned.home_x_mt = cmd.x_mt;
                spawned.home_y_mt = cmd.y_mt;
                spawned.level = std::max<int32_t>(1, cmd.spawn_level);
                if (cmd.spawn_type_id == config_.hero().type_id) {
                    const HeroDef& h = config_.hero();
                    spawned.is_hero = true;
                    spawned.type = "hero";
                    spawned.type_id = h.type_id;
                    spawned.max_hp = config_.scaledHeroHp(spawned.level);
                    spawned.hp = spawned.max_hp;
                    spawned.base_dmg = config_.scaledHeroDmg(spawned.level);
                    spawned.atk_interval_ticks = atkTicksFromMs(h.atk_spd_ms, tickMs);
                    spawned.range_mt = h.range_mt;
                    spawned.move_spd_mt_per_sec = h.move_spd_mt_per_sec;
                    spawned.armor_bp = h.armor_bp;
                    spawned.is_tank = true;
                    spawned.is_infantry = true;
                    units_.push_back(std::move(spawned));
                    if (!timer_started_) {
                        timer_started_ = true;
                    }
                } else if (const UnitDef* udef = config_.findUnitByTypeId(cmd.spawn_type_id)) {
                    spawned.type = udef->id;
                    spawned.type_id = udef->type_id;
                    spawned.max_hp = config_.scaledUnitHp(udef->id, spawned.level);
                    spawned.hp = spawned.max_hp;
                    spawned.base_dmg = config_.scaledUnitDmg(udef->id, spawned.level);
                    spawned.atk_interval_ticks = atkTicksFromMs(udef->atk_spd_ms, tickMs);
                    spawned.range_mt = udef->range_mt;
                    spawned.move_spd_mt_per_sec = udef->move_spd_mt_per_sec;
                    spawned.armor_bp = udef->armor_bp;
                    spawned.armor_pierce_bp = udef->armor_pierce_bp;
                    spawned.proj_speed_mt_per_sec = udef->proj_speed_mt_per_sec;
                    spawned.bonus_vs_cavalry_bp = udef->bonus_vs_cavalry_bp;
                    spawned.bonus_vs_ranged_bp = udef->bonus_vs_ranged_bp;
                    spawned.ranged_shield_block_bp = udef->ranged_shield_block_bp;
                    spawned.target_pref = udef->target_pref;
                    spawned.is_ranged = udef->hasTag("ranged");
                    spawned.is_cavalry = udef->hasTag("cavalry");
                    spawned.is_infantry = udef->hasTag("infantry");
                    spawned.is_tank = udef->hasTag("tank");
                    spawned.is_frontal_shield = udef->hasTag("frontal_shield");
                    units_.push_back(std::move(spawned));
                    if (!timer_started_) {
                        timer_started_ = true;
                    }
                }
            }
            return;
        }
        for (auto& u : units_) {
            if (u.source_id == cmd.unit_id && !u.deployed) {
                u.deployed = true;
                u.alive = true;
                u.x_mt = cmd.x_mt;
                u.y_mt = cmd.y_mt;
                if (!timer_started_) {
                    timer_started_ = true;
                }
                break;
            }
        }
    }
}

void BattleSim::spawnDueMonsters() {
    const int32_t tickMs = config_.constants().tick_ms;
    for (auto& ps : pending_spawns_) {
        if (ps.spawned || ps.spec.spawn_tick > tick_) {
            continue;
        }
        ps.spawned = true;
        const MonsterDef* mdef = config_.findMonster(ps.spec.type);
        if (!mdef) continue;

        BattleUnitEntity u;
        u.entity_id = next_id_++;
        u.source_id = ps.spec.id;
        u.type = ps.spec.type;
        u.render_kind = 3;
        u.type_id = mdef->type_id;
        u.level = ps.spec.level;
        u.team = 1;
        u.is_player_owned = false;
        u.is_boss = mdef->hasTag("boss");
        u.is_heavy = mdef->hasTag("heavy");
        u.is_ranged = mdef->hasTag("ranged");
        u.is_cavalry = mdef->hasTag("cavalry");
        u.is_tank = mdef->hasTag("tank");
        u.x_mt = ps.spec.x_mt;
        u.y_mt = ps.spec.y_mt;
        u.home_x_mt = ps.spec.x_mt;
        u.home_y_mt = ps.spec.y_mt;
        u.max_hp = config_.scaledMonsterHp(u.type, u.level);
        u.hp = u.max_hp;
        u.base_dmg = config_.scaledMonsterDmg(u.type, u.level);
        u.atk_interval_ticks = atkTicksFromMs(mdef->atk_spd_ms, tickMs);
        u.range_mt = mdef->range_mt;
        u.move_spd_mt_per_sec = mdef->move_spd_mt_per_sec;
        u.armor_bp = mdef->armor_bp;
        u.proj_speed_mt_per_sec = mdef->proj_speed_mt_per_sec;
        u.wall_defense_mult_bp = mdef->wall_defense_mult_bp;
        u.xp_tier_mult_bp = mdef->xp_tier_mult_bp;
        u.cleave_radius_mt = mdef->cleave_radius_mt;
        u.cleave_pct = mdef->cleave_pct;
        u.enrage_below_hp_pct = mdef->enrage_below_hp_pct;
        u.enrage_move_bonus_bp = mdef->enrage_move_bonus_bp;
        u.enrage_atk_speed_bonus_bp = mdef->enrage_atk_speed_bonus_bp;
        u.has_burn = mdef->has_burn;
        u.burn_radius_mt = mdef->burn_radius_mt;
        u.burn_dps = mdef->burn_dps;
        u.burn_duration_ms = mdef->burn_duration_ms;
        u.has_slam = mdef->has_slam;
        u.slam_every_ticks = mdef->has_slam ? atkTicksFromMs(mdef->slam_every_ms, tickMs) : 0;
        u.slam_cd_ticks = u.slam_every_ticks;
        u.slam_radius_mt = mdef->slam_radius_mt;
        u.slam_damage_pct = mdef->slam_damage_pct;
        u.awake = !ps.spec.is_garrison;
        units_.push_back(u);
    }
}

void BattleSim::updateTimersAndStatuses() {
    for (auto& b : buildings_) {
        if (b.attack_cd_ticks > 0) --b.attack_cd_ticks;
        if (b.fire_anim_ticks > 0) --b.fire_anim_ticks;
        if (b.retarget_ticks > 0) --b.retarget_ticks;
    }

    for (auto& u : units_) {
        if (!u.alive || !u.deployed) continue;
        if (u.atk_cd_ticks > 0) --u.atk_cd_ticks;
        if (u.attack_anim_ticks > 0) --u.attack_anim_ticks;
        if (u.knockback_ticks > 0) --u.knockback_ticks;
        if (u.retarget_ticks > 0) --u.retarget_ticks;
        if (u.repath_ticks > 0) --u.repath_ticks;
        if (u.rally_ticks > 0) {
            --u.rally_ticks;
            if (u.rally_ticks == 0) {
                u.rally_active = false;
            }
        }
        if (u.rally_cd_ticks > 0) {
            --u.rally_cd_ticks;
        }
        if (!u.enraged && u.enrage_below_hp_pct > 0 && u.hp * 100 < u.max_hp * u.enrage_below_hp_pct) {
            u.enraged = true;
        }
        if (u.burn_ticks > 0) {
            --u.burn_ticks;
            if (u.burn_ticks % config_.constants().tick_hz == 0 && u.burn_tick_dmg > 0) {
                u.hp = std::max<int32_t>(0, u.hp - u.burn_tick_dmg);
            }
        }
        if (u.has_slam && u.slam_every_ticks > 0) {
            if (u.slam_cd_ticks > 0) --u.slam_cd_ticks;
            if (u.slam_cd_ticks == 0) {
                u.slam_cd_ticks = u.slam_every_ticks;
                const int64_t r2 = static_cast<int64_t>(u.slam_radius_mt) * u.slam_radius_mt;
                bool slammed = false;
                const int32_t rawSlam = static_cast<int32_t>(div_rnd(
                    static_cast<int64_t>(u.base_dmg) * u.slam_damage_pct, 100));
                for (auto& tgt : units_) {
                    if (tgt.team != u.team && tgt.alive && tgt.deployed) {
                        if (distSqPointMt(u.x_mt, u.y_mt, tgt.x_mt, tgt.y_mt) <= r2) {
                            const int32_t slamDmg = static_cast<int32_t>(std::max<int64_t>(
                                1, mul_bp(rawSlam, 10000 - tgt.armor_bp)));
                            applyDamageToUnit(tgt, slamDmg, rawSlam, &u, false);
                            slammed = true;
                        }
                    }
                }
                if (slammed) {
                    emitFx(3, u.x_mt, u.y_mt, 8);
                }
            }
        }
    }

    // LAN defense AI hero Rally check (SPEC §20.4)
    if (setup_.mode == BattleMode::LanAttack) {
        const HeroDef& hdef = config_.hero();
        for (auto& hero : units_) {
            if (hero.is_hero && hero.team == 1 && hero.alive && hero.rally_cd_ticks == 0) {
                const int64_t r2 = static_cast<int64_t>(hdef.rally_radius_mt) * hdef.rally_radius_mt;
                int32_t allies = 0;
                int32_t enemies = 0;
                for (const auto& other : units_) {
                    if (!other.alive || !other.deployed) continue;
                    if (distSqPointMt(hero.x_mt, hero.y_mt, other.x_mt, other.y_mt) <= r2) {
                        if (other.team == 1) ++allies;
                        else ++enemies;
                    }
                }
                if (allies >= 3 && enemies >= 1) {
                    hero.rally_cd_ticks = atkTicksFromMs(hdef.rally_cooldown_ms, config_.constants().tick_ms);
                    const int32_t durTicks = atkTicksFromMs(hdef.rally_duration_ms, config_.constants().tick_ms);
                    for (auto& ally : units_) {
                        if (ally.team == 1 && ally.alive &&
                            distSqPointMt(hero.x_mt, hero.y_mt, ally.x_mt, ally.y_mt) <= r2) {
                            ally.rally_active = true;
                            ally.rally_ticks = durTicks;
                        }
                    }
                    emitFx(4, hero.x_mt, hero.y_mt, 10);
                }
            }
        }
    }

    for (auto it = fx_.begin(); it != fx_.end();) {
        it->ticks_remaining -= 1;
        if (it->ticks_remaining <= 0) {
            it = fx_.erase(it);
        } else {
            ++it;
        }
    }
}

void BattleSim::pickTargetForUnit(BattleUnitEntity& u) {
    u.target_entity_id = 0;
    u.target_is_building = false;
    const int64_t aggroMt = static_cast<int64_t>(config_.constants().ai_aggro_tiles) * 1000LL;
    const int64_t aggroSq = aggroMt * aggroMt;

    auto pickNearestUnit = [&](auto pred, int64_t maxSq) -> const BattleUnitEntity* {
        const BattleUnitEntity* best = nullptr;
        int64_t bestD2 = INT64_MAX;
        for (const auto& cand : units_) {
            if (!cand.alive || !cand.deployed || cand.team == u.team) continue;
            if (!pred(cand)) continue;
            const int64_t d2 = distSqPointMt(u.x_mt, u.y_mt, cand.x_mt, cand.y_mt);
            if (maxSq >= 0 && d2 > maxSq) continue;
            if (d2 < bestD2 || (d2 == bestD2 && (!best || cand.entity_id < best->entity_id))) {
                bestD2 = d2;
                best = &cand;
            }
        }
        return best;
    };

    auto pickNearestBuilding = [&](auto pred) -> const BattleBuildingEntity* {
        const BattleBuildingEntity* best = nullptr;
        int64_t bestD2 = INT64_MAX;
        for (const auto& cand : buildings_) {
            if (cand.destroyed) continue;
            if (!pred(cand)) continue;
            const int64_t d2 = GridPathfinder::distSquaredToTargetMt(
                u.x_mt, u.y_mt, buildingTargetSpec(cand, u.range_mt));
            if (d2 < bestD2 || (d2 == bestD2 && (!best || cand.entity_id < best->entity_id))) {
                bestD2 = d2;
                best = &cand;
            }
        }
        return best;
    };

    if (u.render_kind == 2) {
        const bool isDefender = (setup_.mode == BattleMode::Raid && u.team == 0) ||
                                (setup_.mode == BattleMode::LanAttack && u.team == 1);
        if (isDefender) {
            // Defenders stand at home tile, engage nearest enemy within aggro_tiles (7), leash 12 from home
            const int64_t leashMt = static_cast<int64_t>(config_.constants().ai_leash_tiles) * 1000LL;
            const int64_t leashSq = leashMt * leashMt;
            const BattleUnitEntity* enemy = pickNearestUnit([&](const BattleUnitEntity& c) {
                return distSqPointMt(u.home_x_mt, u.home_y_mt, c.x_mt, c.y_mt) <= leashSq;
            }, aggroSq);
            if (!enemy && distSqPointMt(u.x_mt, u.y_mt, u.home_x_mt, u.home_y_mt) <= 1000000LL) {
                // Also engage anything within aggroSq from unit
                enemy = pickNearestUnit([](const BattleUnitEntity&) { return true; }, aggroSq);
            }
            if (enemy) {
                u.target_entity_id = enemy->entity_id;
                u.target_is_building = false;
            }
            return;
        }

        // Player attacker in Campaign / LAN (SPEC §21.3)
        if (u.target_pref == "ranged") {
            if (const BattleUnitEntity* r = pickNearestUnit(
                    [](const BattleUnitEntity& c) { return c.is_ranged; }, aggroSq)) {
                u.target_entity_id = r->entity_id;
                u.target_is_building = false;
                return;
            }
        }
        if (u.type == "spearman" || u.type == "spartan") {
            if (const BattleUnitEntity* cav = pickNearestUnit(
                    [](const BattleUnitEntity& c) { return c.is_cavalry; }, aggroSq)) {
                u.target_entity_id = cav->entity_id;
                u.target_is_building = false;
                return;
            }
        }

        const BattleUnitEntity* nearUnit = pickNearestUnit([](const BattleUnitEntity&) { return true; }, aggroSq);
        const BattleBuildingEntity* nearDef = pickNearestBuilding(
            [](const BattleBuildingEntity& b) { return b.is_defense; });
        int64_t defD2 = nearDef ? GridPathfinder::distSquaredToTargetMt(
                                      u.x_mt, u.y_mt, buildingTargetSpec(*nearDef, u.range_mt))
                                : INT64_MAX;
        if (nearDef && defD2 > aggroSq) {
            nearDef = nullptr;
            defD2 = INT64_MAX;
        }
        const int64_t unitD2 = nearUnit ? distSqPointMt(u.x_mt, u.y_mt, nearUnit->x_mt, nearUnit->y_mt) : INT64_MAX;

        if (nearUnit && (!nearDef || unitD2 <= defD2)) {
            u.target_entity_id = nearUnit->entity_id;
            u.target_is_building = false;
            return;
        }
        if (nearDef) {
            u.target_entity_id = nearDef->entity_id;
            u.target_is_building = true;
            return;
        }

        if (const BattleBuildingEntity* anyStruct = pickNearestBuilding(
                [](const BattleBuildingEntity& b) { return !b.is_wall; })) {
            u.target_entity_id = anyStruct->entity_id;
            u.target_is_building = true;
            return;
        }
        if (const BattleUnitEntity* anyEnemy = pickNearestUnit([](const BattleUnitEntity&) { return true; }, -1)) {
            u.target_entity_id = anyEnemy->entity_id;
            u.target_is_building = false;
        }
        return;
    }

    // Monsters (SPEC §21.3 priority lists; fallback Town Hall, else nearest non-wall structure, else combat unit)
    auto setBuildingTarget = [&](const BattleBuildingEntity* b) -> bool {
        if (!b) return false;
        u.target_entity_id = b->entity_id;
        u.target_is_building = true;
        return true;
    };
    auto setUnitTarget = [&](const BattleUnitEntity* e) -> bool {
        if (!e) return false;
        u.target_entity_id = e->entity_id;
        u.target_is_building = false;
        return true;
    };

    if (u.type == "goblin_raider") {
        // resource buildings U player combat units (whichever nearest)
        const BattleBuildingEntity* rb = pickNearestBuilding(
            [](const BattleBuildingEntity& b) { return b.is_resource; });
        const BattleUnitEntity* pu = pickNearestUnit([](const BattleUnitEntity&) { return true; }, -1);
        const int64_t rbD2 = rb ? GridPathfinder::distSquaredToTargetMt(u.x_mt, u.y_mt, buildingTargetSpec(*rb, u.range_mt)) : INT64_MAX;
        const int64_t puD2 = pu ? distSqPointMt(u.x_mt, u.y_mt, pu->x_mt, pu->y_mt) : INT64_MAX;
        if (rb && (!pu || rbD2 <= puD2)) {
            if (setBuildingTarget(rb)) return;
        } else if (setUnitTarget(pu)) {
            return;
        }
    } else if (u.type == "goblin_slinger") {
        const BattleUnitEntity* pu = pickNearestUnit([](const BattleUnitEntity&) { return true; }, -1);
        const BattleBuildingEntity* df = pickNearestBuilding(
            [](const BattleBuildingEntity& b) { return b.is_defense; });
        const int64_t dfD2 = df ? GridPathfinder::distSquaredToTargetMt(u.x_mt, u.y_mt, buildingTargetSpec(*df, u.range_mt)) : INT64_MAX;
        const int64_t puD2 = pu ? distSqPointMt(u.x_mt, u.y_mt, pu->x_mt, pu->y_mt) : INT64_MAX;
        if (pu && (!df || puD2 <= dfD2)) {
            if (setUnitTarget(pu)) return;
        } else if (setBuildingTarget(df)) {
            return;
        }
    } else if (u.type == "dire_wolf") {
        if (setUnitTarget(pickNearestUnit([](const BattleUnitEntity& c) { return c.is_ranged; }, -1))) return;
        if (setUnitTarget(pickNearestUnit([](const BattleUnitEntity&) { return true; }, -1))) return;
    } else if (u.type == "orc_brute") {
        if (setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity& b) { return b.is_defense; }))) return;
        if (setUnitTarget(pickNearestUnit([](const BattleUnitEntity& c) { return c.is_infantry; }, -1))) return;
    } else if (u.is_boss) {
        if (setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity& b) { return b.is_wall; }))) return;
        if (setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity& b) { return b.is_defense; }))) return;
    }

    if (setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity& b) { return b.is_town_hall; }))) return;
    if (setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity& b) { return !b.is_wall; }))) return;
    if (setUnitTarget(pickNearestUnit([](const BattleUnitEntity&) { return true; }, -1))) return;
    setBuildingTarget(pickNearestBuilding([](const BattleBuildingEntity&) { return true; }));
}

void BattleSim::pickTargetForBuilding(BattleBuildingEntity& b) {
    b.target_entity_id = 0;
    const BuildingDef* def = config_.findBuilding(b.type);
    if (!def || !def->weapon.has_weapon) return;

    const uint8_t targetTeam = (setup_.mode == BattleMode::Raid) ? 1 : 0;
    const TargetSpec spec = buildingTargetSpec(b, def->weapon.range_mt, def->weapon.min_range_mt);

    if (b.type == "mortar") {
        // SPEC §21.3: most enemies within 2.0 tiles of it (ties: nearest, then lowest id), ignore < 4.0 tiles
        const int64_t clusterR2 = 2000LL * 2000LL;
        const BattleUnitEntity* best = nullptr;
        int32_t bestCount = -1;
        int64_t bestD2 = INT64_MAX;
        for (const auto& cand : units_) {
            if (!cand.alive || !cand.deployed || cand.team != targetTeam) continue;
            if (!GridPathfinder::inRangeMt(cand.x_mt, cand.y_mt, spec)) continue;
            int32_t cnt = 0;
            for (const auto& other : units_) {
                if (other.alive && other.deployed && other.team == targetTeam &&
                    distSqPointMt(cand.x_mt, cand.y_mt, other.x_mt, other.y_mt) <= clusterR2) {
                    ++cnt;
                }
            }
            const int64_t d2 = GridPathfinder::distSquaredToTargetMt(cand.x_mt, cand.y_mt, spec);
            if (cnt > bestCount ||
                (cnt == bestCount && (d2 < bestD2 || (d2 == bestD2 && (!best || cand.entity_id < best->entity_id))))) {
                bestCount = cnt;
                bestD2 = d2;
                best = &cand;
            }
        }
        if (best) b.target_entity_id = best->entity_id;
        return;
    }

    if (b.type == "archer_tower") {
        // Prefer move_spd >= 3.0 tiles/s in range, then nearest
        const BattleUnitEntity* bestFast = nullptr;
        int64_t bestFastD2 = INT64_MAX;
        const BattleUnitEntity* bestAny = nullptr;
        int64_t bestAnyD2 = INT64_MAX;
        for (const auto& cand : units_) {
            if (!cand.alive || !cand.deployed || cand.team != targetTeam) continue;
            if (!GridPathfinder::inRangeMt(cand.x_mt, cand.y_mt, spec)) continue;
            const int64_t d2 = GridPathfinder::distSquaredToTargetMt(cand.x_mt, cand.y_mt, spec);
            if (cand.move_spd_mt_per_sec >= 3000) {
                if (d2 < bestFastD2 || (d2 == bestFastD2 && (!bestFast || cand.entity_id < bestFast->entity_id))) {
                    bestFastD2 = d2;
                    bestFast = &cand;
                }
            }
            if (d2 < bestAnyD2 || (d2 == bestAnyD2 && (!bestAny || cand.entity_id < bestAny->entity_id))) {
                bestAnyD2 = d2;
                bestAny = &cand;
            }
        }
        if (bestFast) b.target_entity_id = bestFast->entity_id;
        else if (bestAny) b.target_entity_id = bestAny->entity_id;
        return;
    }

    // Cannon: nearest ground unit in range
    const BattleUnitEntity* best = nullptr;
    int64_t bestD2 = INT64_MAX;
    for (const auto& cand : units_) {
        if (!cand.alive || !cand.deployed || cand.team != targetTeam) continue;
        if (!GridPathfinder::inRangeMt(cand.x_mt, cand.y_mt, spec)) continue;
        const int64_t d2 = GridPathfinder::distSquaredToTargetMt(cand.x_mt, cand.y_mt, spec);
        if (d2 < bestD2 || (d2 == bestD2 && (!best || cand.entity_id < best->entity_id))) {
            bestD2 = d2;
            best = &cand;
        }
    }
    if (best) b.target_entity_id = best->entity_id;
}

void BattleSim::retargetAll() {
    // Campaign garrison wake-up (SPEC §21.3)
    const int64_t wakeMt = static_cast<int64_t>(config_.constants().ai_campaign_wake_tiles) * 1000LL;
    const int64_t wakeSq = wakeMt * wakeMt;
    for (auto& u : units_) {
        if (!u.alive || u.awake) continue;
        for (const auto& pu : units_) {
            if (pu.alive && pu.deployed && pu.team == 0 &&
                distSqPointMt(u.x_mt, u.y_mt, pu.x_mt, pu.y_mt) <= wakeSq) {
                u.awake = true;
                break;
            }
        }
        if (!u.awake) {
            for (const auto& b : buildings_) {
                if (b.hp < b.max_hp &&
                    GridPathfinder::distSquaredToTargetMt(u.x_mt, u.y_mt, buildingTargetSpec(b, 0)) <= wakeSq) {
                    u.awake = true;
                    break;
                }
            }
        }
    }

    for (auto& u : units_) {
        if (!u.alive || !u.deployed || !u.awake || u.knockback_ticks > 0) continue;
        bool needRetarget = (u.target_entity_id == 0 || u.retarget_ticks == 0);
        if (!needRetarget) {
            if (u.target_is_building) {
                const BattleBuildingEntity* tb = findBuilding(u.target_entity_id);
                if (!tb || tb->destroyed) needRetarget = true;
            } else {
                const BattleUnitEntity* tu = findUnit(u.target_entity_id);
                if (!tu || !tu->alive) {
                    needRetarget = true;
                } else {
                    const bool isDefender = (setup_.mode == BattleMode::Raid && u.team == 0) ||
                                            (setup_.mode == BattleMode::LanAttack && u.team == 1);
                    if (isDefender) {
                        const int64_t leashMt = static_cast<int64_t>(config_.constants().ai_leash_tiles) * 1000LL;
                        if (distSqPointMt(u.home_x_mt, u.home_y_mt, tu->x_mt, tu->y_mt) > leashMt * leashMt) {
                            needRetarget = true;
                        }
                    }
                }
            }
        }
        if (needRetarget) {
            pickTargetForUnit(u);
            u.retarget_ticks = config_.constants().ai_retarget_ticks;
            u.path.clear();
            u.path_index = 0;
        }
    }

    for (auto& b : buildings_) {
        if (b.destroyed || !b.is_defense) continue;
        const BuildingDef* def = config_.findBuilding(b.type);
        if (!def || !def->weapon.has_weapon) continue;
        bool need = (b.target_entity_id == 0 || b.retarget_ticks == 0);
        if (!need) {
            const BattleUnitEntity* tu = findUnit(b.target_entity_id);
            if (!tu || !tu->alive ||
                !GridPathfinder::inRangeMt(
                    tu->x_mt, tu->y_mt,
                    buildingTargetSpec(b, def->weapon.range_mt, def->weapon.min_range_mt))) {
                need = true;
            }
        }
        if (need) {
            pickTargetForBuilding(b);
            b.retarget_ticks = config_.constants().ai_retarget_ticks;
        }
    }
}

void BattleSim::moveAll() {
    const int32_t tickHz = std::max<int32_t>(1, config_.constants().tick_hz);

    for (auto& u : units_) {
        if (!u.alive || !u.deployed || !u.awake || u.knockback_ticks > 0) continue;

        TargetSpec targetSpec;
        bool hasTarget = false;
        if (u.target_entity_id != 0) {
            if (u.target_is_building) {
                if (const BattleBuildingEntity* tb = findBuilding(u.target_entity_id)) {
                    if (!tb->destroyed) {
                        targetSpec = buildingTargetSpec(*tb, u.range_mt);
                        hasTarget = true;
                    }
                }
            } else {
                if (const BattleUnitEntity* tu = findUnit(u.target_entity_id)) {
                    if (tu->alive) {
                        targetSpec = unitTargetSpec(*tu, u.range_mt);
                        hasTarget = true;
                    }
                }
            }
        } else {
            const bool isDefender = (setup_.mode == BattleMode::Raid && u.team == 0) ||
                                    (setup_.mode == BattleMode::LanAttack && u.team == 1);
            if (isDefender && distSqPointMt(u.x_mt, u.y_mt, u.home_x_mt, u.home_y_mt) > 10000LL) {
                targetSpec.is_point = true;
                targetSpec.point_x_mt = u.home_x_mt;
                targetSpec.point_y_mt = u.home_y_mt;
                targetSpec.range_mt = 100;
                hasTarget = true;
            }
        }

        if (!hasTarget || GridPathfinder::inRangeMt(u.x_mt, u.y_mt, targetSpec)) {
            continue;
        }

        bool needRepath = u.path.empty() || u.path_index >= u.path.size() || u.repath_ticks == 0;
        if (!needRepath && u.path_index < u.path.size()) {
            const Tile& nextT = u.path[u.path_index];
            if (occ_.at(nextT.x, nextT.y) != 0) {
                needRepath = true;
            }
        }

        if (needRepath) {
            const Tile fromTile{
                std::clamp(u.x_mt / 1000, 0, Occupancy::kSize - 1),
                std::clamp(u.y_mt / 1000, 0, Occupancy::kSize - 1)
            };
            Path p;
            if (!u.is_boss) {
                p = GridPathfinder::find(fromTile, targetSpec, occ_, false);
            }
            if (!p.found) {
                p = GridPathfinder::find(fromTile, targetSpec, occ_, true);
            }
            if (p.found) {
                if (p.hits_wall) {
                    // Stop at first wall and retarget to that wall (SPEC §21.4)
                    for (const auto& wb : buildings_) {
                        if (!wb.destroyed && wb.is_wall &&
                            wb.grid_x == p.first_wall.x && wb.grid_y == p.first_wall.y) {
                            u.target_entity_id = wb.entity_id;
                            u.target_is_building = true;
                            targetSpec = buildingTargetSpec(wb, u.range_mt);
                            break;
                        }
                    }
                }
                u.path = std::move(p.steps);
                u.path_index = (u.path.size() > 1) ? 1 : 0;
            } else {
                u.path.clear();
                u.path_index = 0;
            }
            u.repath_ticks = config_.constants().ai_repath_ticks;
        }

        if (u.path.empty() || u.path_index >= u.path.size()) {
            continue;
        }
        if (GridPathfinder::inRangeMt(u.x_mt, u.y_mt, targetSpec)) {
            continue;
        }

        int64_t moveBonusBp = 0;
        if (u.rally_active) moveBonusBp += config_.hero().rally_move_bonus_bp;
        if (u.enraged) moveBonusBp += u.enrage_move_bonus_bp;
        const int64_t effSpeedMtPerSec = mul_bp(u.move_spd_mt_per_sec, 10000 + moveBonusBp);
        const int64_t step = effSpeedMtPerSec / tickHz;
        if (step <= 0) continue;

        const Tile& wp = u.path[u.path_index];
        const int32_t wpX = wp.x * 1000 + 500;
        const int32_t wpY = wp.y * 1000 + 500;
        const int64_t dx = static_cast<int64_t>(wpX) - u.x_mt;
        const int64_t dy = static_cast<int64_t>(wpY) - u.y_mt;
        const int64_t d = static_cast<int64_t>(isqrt64(static_cast<uint64_t>(dx * dx + dy * dy)));
        if (dx != 0 || dy != 0) {
            u.facing_dx = static_cast<int32_t>(dx);
            u.facing_dy = static_cast<int32_t>(dy);
        }
        if (d <= step) {
            u.x_mt = wpX;
            u.y_mt = wpY;
            u.path_index += 1;
        } else {
            u.x_mt += static_cast<int32_t>((dx * step) / d);
            u.y_mt += static_cast<int32_t>((dy * step) / d);
        }
    }
}

void BattleSim::applyDamageToUnit(BattleUnitEntity& target,
                                  int32_t dmg,
                                  int32_t preArmorDmg,
                                  BattleUnitEntity* attacker,
                                  bool isRangedProj) {
    if (!target.alive) return;

    int32_t finalDmg = std::max<int32_t>(1, dmg);

    if (isRangedProj && target.is_frontal_shield && attacker) {
        // Spartan 180-deg frontal shield block (SPEC §21.5)
        const int64_t toShooterX = static_cast<int64_t>(attacker->x_mt) - target.x_mt;
        const int64_t toShooterY = static_cast<int64_t>(attacker->y_mt) - target.y_mt;
        const int64_t dot = static_cast<int64_t>(target.facing_dx) * toShooterX +
                            static_cast<int64_t>(target.facing_dy) * toShooterY;
        if (dot >= 0) {
            finalDmg = static_cast<int32_t>(std::max<int64_t>(
                1, mul_bp(finalDmg, 10000 - target.ranged_shield_block_bp)));
            emitFx(1, target.x_mt, target.y_mt, 6);
        }
    }

    const bool wasAlive = (target.hp > 0);
    const int32_t actualDealt = std::min(target.hp, finalDmg);
    target.hp -= actualDealt;
    emitFx(2, target.x_mt, target.y_mt, 4);

    if (target.is_player_owned && target.is_tank && preArmorDmg > finalDmg) {
        target.milli_xp += mul_bp(
            static_cast<int64_t>(preArmorDmg - finalDmg) * 1000LL,
            config_.constants().xp_tank_bp);
    }

    if (attacker && attacker->is_player_owned) {
        attacker->milli_xp += mul_bp(
            static_cast<int64_t>(actualDealt) * 1000LL,
            config_.constants().xp_dmg_bp);
    }
    if (attacker && attacker->is_player_owned && wasAlive && target.hp <= 0) {
        attacker->milli_xp += mul_bp(
            static_cast<int64_t>(config_.constants().xp_kill_base) * 1000LL * target.level,
            target.xp_tier_mult_bp);
    }
}

void BattleSim::applyDamageToBuilding(BattleBuildingEntity& target,
                                      int32_t dmg,
                                      BattleUnitEntity* attacker,
                                      std::vector<BattleEvent>& /*events*/) {
    if (target.destroyed) return;
    const int32_t floorHp = target.invuln_floor_hp;
    const int32_t minHp = (floorHp > 0) ? floorHp : 0;
    const int32_t maxDrop = std::max<int32_t>(0, target.hp - minHp);
    const int32_t actualDealt = std::min(maxDrop, std::max<int32_t>(1, dmg));
    if (target.hp > minHp) {
        target.hp = std::max(minHp, target.hp - std::max<int32_t>(1, dmg));
    }
    const int32_t cx = (target.grid_x * 2 + target.width) * 500;
    const int32_t cy = (target.grid_y * 2 + target.height) * 500;
    emitFx(2, cx, cy, 4);

    if (attacker && attacker->is_player_owned) {
        attacker->milli_xp += mul_bp(
            static_cast<int64_t>(actualDealt) * 1000LL,
            config_.constants().xp_dmg_bp);
    }
}

void BattleSim::emitFx(uint16_t typeId, int32_t xMt, int32_t yMt, int32_t ticks) {
    BattleFx fx;
    fx.entity_id = next_id_++;
    fx.type_id = typeId;
    fx.x_mt = xMt;
    fx.y_mt = yMt;
    fx.ticks_remaining = ticks;
    fx_.push_back(fx);
}

void BattleSim::attackAll() {
    const int32_t tickHz = std::max<int32_t>(1, config_.constants().tick_hz);
    std::vector<BattleEvent> unusedEvents;

    for (auto& u : units_) {
        if (!u.alive || !u.deployed || !u.awake || u.knockback_ticks > 0 || u.atk_cd_ticks > 0) {
            continue;
        }
        if (u.target_entity_id == 0) continue;

        if (u.target_is_building) {
            BattleBuildingEntity* tb = findBuilding(u.target_entity_id);
            if (!tb || tb->destroyed) continue;
            if (!GridPathfinder::inRangeMt(u.x_mt, u.y_mt, buildingTargetSpec(*tb, u.range_mt))) {
                continue;
            }
            const int32_t txMt = (tb->grid_x * 2 + tb->width) * 500;
            const int32_t tyMt = (tb->grid_y * 2 + tb->height) * 500;
            u.facing_dx = signClampDir(txMt - u.x_mt);
            u.facing_dy = signClampDir(tyMt - u.y_mt);

            int64_t atkBonus = 0;
            if (u.rally_active) atkBonus += config_.hero().rally_atk_speed_bonus_bp;
            if (u.enraged) atkBonus += u.enrage_atk_speed_bonus_bp;
            u.atk_cd_ticks = static_cast<int32_t>(std::max<int64_t>(
                1, div_rnd(static_cast<int64_t>(u.atk_interval_ticks) * 10000, 10000 + atkBonus)));
            u.attack_anim_ticks = 4;

            int64_t multBp = 10000;
            if (u.is_boss && (tb->is_wall || tb->is_defense)) {
                multBp = u.wall_defense_mult_bp;
            }
            const int32_t dmg = static_cast<int32_t>(std::max<int64_t>(1, mul_bp(u.base_dmg, multBp)));

            if (u.proj_speed_mt_per_sec > 0) {
                const int64_t d2 = GridPathfinder::distSquaredToTargetMt(
                    u.x_mt, u.y_mt, buildingTargetSpec(*tb, u.range_mt));
                const int64_t distMt = static_cast<int64_t>(isqrt64(static_cast<uint64_t>(d2)));
                const int64_t speedPerTick = std::max<int64_t>(1, u.proj_speed_mt_per_sec / tickHz);
                BattleProjectile p;
                p.entity_id = next_id_++;
                p.type_id = projectileTypeIdFor(u.type, false);
                p.team = u.team;
                p.source_entity_id = u.entity_id;
                p.source_x_mt = u.x_mt;
                p.source_y_mt = u.y_mt;
                p.x_mt = u.x_mt;
                p.y_mt = u.y_mt;
                p.target_entity_id = tb->entity_id;
                p.target_is_building = true;
                p.target_x_mt = txMt;
                p.target_y_mt = tyMt;
                p.damage = dmg;
                p.pre_armor_dmg = dmg;
                p.armor_pierce_bp = u.armor_pierce_bp;
                p.ticks_remaining = static_cast<int32_t>(std::max<int64_t>(1, ceil_div(distMt, speedPerTick)));
                projectiles_.push_back(p);
            } else {
                applyDamageToBuilding(*tb, dmg, &u, unusedEvents);
                if (u.is_boss && u.cleave_radius_mt > 0 && u.cleave_pct > 0) {
                    const int32_t cleaveDmg = static_cast<int32_t>(
                        std::max<int64_t>(1, div_rnd(static_cast<int64_t>(dmg) * u.cleave_pct, 100)));
                    const int64_t r2 = static_cast<int64_t>(u.cleave_radius_mt) * u.cleave_radius_mt;
                    for (auto& ob : buildings_) {
                        if (!ob.destroyed && ob.entity_id != tb->entity_id) {
                            if (GridPathfinder::distSquaredToTargetMt(
                                    txMt, tyMt, buildingTargetSpec(ob, u.cleave_radius_mt)) <= r2) {
                                applyDamageToBuilding(ob, cleaveDmg, &u, unusedEvents);
                            }
                        }
                    }
                    emitFx(3, txMt, tyMt, 6);
                }
            }
        } else {
            BattleUnitEntity* tu = findUnit(u.target_entity_id);
            if (!tu || !tu->alive) continue;
            if (!GridPathfinder::inRangeMt(u.x_mt, u.y_mt, unitTargetSpec(*tu, u.range_mt))) {
                continue;
            }
            u.facing_dx = signClampDir(tu->x_mt - u.x_mt);
            u.facing_dy = signClampDir(tu->y_mt - u.y_mt);

            int64_t atkBonus = 0;
            if (u.rally_active) atkBonus += config_.hero().rally_atk_speed_bonus_bp;
            if (u.enraged) atkBonus += u.enrage_atk_speed_bonus_bp;
            u.atk_cd_ticks = static_cast<int32_t>(std::max<int64_t>(
                1, div_rnd(static_cast<int64_t>(u.atk_interval_ticks) * 10000, 10000 + atkBonus)));
            u.attack_anim_ticks = 4;

            int64_t multBp = 10000;
            if ((u.type == "spearman" || u.type == "spartan") && tu->is_cavalry) {
                multBp = u.bonus_vs_cavalry_bp;
            } else if ((u.type == "light_cavalry" || u.type == "heavy_cavalry") && tu->is_ranged) {
                multBp = u.bonus_vs_ranged_bp;
            }
            const int32_t preArmor = static_cast<int32_t>(mul_bp(u.base_dmg, multBp));
            const int32_t effArmor = std::max<int32_t>(0, tu->armor_bp - u.armor_pierce_bp);
            const int32_t dmg = static_cast<int32_t>(std::max<int64_t>(1, mul_bp(preArmor, 10000 - effArmor)));

            if (u.proj_speed_mt_per_sec > 0) {
                const int64_t d2 = distSqPointMt(u.x_mt, u.y_mt, tu->x_mt, tu->y_mt);
                const int64_t distMt = static_cast<int64_t>(isqrt64(static_cast<uint64_t>(d2)));
                const int64_t speedPerTick = std::max<int64_t>(1, u.proj_speed_mt_per_sec / tickHz);
                BattleProjectile p;
                p.entity_id = next_id_++;
                p.type_id = projectileTypeIdFor(u.type, false);
                p.team = u.team;
                p.source_entity_id = u.entity_id;
                p.source_x_mt = u.x_mt;
                p.source_y_mt = u.y_mt;
                p.x_mt = u.x_mt;
                p.y_mt = u.y_mt;
                p.target_entity_id = tu->entity_id;
                p.target_is_building = false;
                p.target_x_mt = tu->x_mt;
                p.target_y_mt = tu->y_mt;
                p.damage = dmg;
                p.pre_armor_dmg = preArmor;
                p.armor_pierce_bp = u.armor_pierce_bp;
                p.ticks_remaining = static_cast<int32_t>(std::max<int64_t>(1, ceil_div(distMt, speedPerTick)));
                projectiles_.push_back(p);
            } else {
                const int32_t tgtX = tu->x_mt;
                const int32_t tgtY = tu->y_mt;
                applyDamageToUnit(*tu, dmg, preArmor, &u, false);
                if (u.is_boss && u.cleave_radius_mt > 0 && u.cleave_pct > 0) {
                    const int32_t cleavePre = static_cast<int32_t>(
                        std::max<int64_t>(1, div_rnd(static_cast<int64_t>(preArmor) * u.cleave_pct, 100)));
                    const int64_t r2 = static_cast<int64_t>(u.cleave_radius_mt) * u.cleave_radius_mt;
                    for (auto& ou : units_) {
                        if (ou.alive && ou.deployed && ou.team != u.team && ou.entity_id != tu->entity_id &&
                            distSqPointMt(tgtX, tgtY, ou.x_mt, ou.y_mt) <= r2) {
                            const int32_t cDmg = static_cast<int32_t>(
                                std::max<int64_t>(1, mul_bp(cleavePre, 10000 - ou.armor_bp)));
                            applyDamageToUnit(ou, cDmg, cleavePre, &u, false);
                        }
                    }
                    emitFx(3, tgtX, tgtY, 6);
                }
                if (u.has_burn && u.burn_radius_mt > 0) {
                    const int64_t br2 = static_cast<int64_t>(u.burn_radius_mt) * u.burn_radius_mt;
                    const int32_t scaledBurn = static_cast<int32_t>(mul_bp(
                        u.burn_dps, config_.tables().dmg_scale_bp[static_cast<size_t>(std::max(0, u.level - 1))]));
                    const int32_t bTicks = atkTicksFromMs(u.burn_duration_ms, config_.constants().tick_ms);
                    for (auto& ou : units_) {
                        if (ou.alive && ou.deployed && ou.team != u.team &&
                            distSqPointMt(tgtX, tgtY, ou.x_mt, ou.y_mt) <= br2) {
                            ou.burn_ticks = bTicks;
                            ou.burn_tick_dmg = scaledBurn;
                        }
                    }
                }
            }
        }
    }

    // Defensive buildings
    const uint8_t bldTeam = (setup_.mode == BattleMode::Raid) ? 0 : 1;
    for (auto& b : buildings_) {
        if (b.destroyed || !b.is_defense || b.attack_cd_ticks > 0 || b.target_entity_id == 0) {
            continue;
        }
        const BuildingDef* def = config_.findBuilding(b.type);
        const BattleUnitEntity* tu = findUnit(b.target_entity_id);
        if (!def || !def->weapon.has_weapon || !tu || !tu->alive) continue;
        if (!GridPathfinder::inRangeMt(
                tu->x_mt, tu->y_mt,
                buildingTargetSpec(b, def->weapon.range_mt, def->weapon.min_range_mt))) {
            continue;
        }
        b.attack_cd_ticks = atkTicksFromMs(def->weapon.atk_spd_ms, config_.constants().tick_ms);
        b.fire_anim_ticks = 4;

        const int32_t bx = (b.grid_x * 2 + b.width) * 500;
        const int32_t by = (b.grid_y * 2 + b.height) * 500;
        const int64_t d2 = distSqPointMt(bx, by, tu->x_mt, tu->y_mt);
        const int64_t distMt = static_cast<int64_t>(isqrt64(static_cast<uint64_t>(d2)));
        const int64_t speedPerTick = std::max<int64_t>(1, def->weapon.proj_speed_mt_per_sec / tickHz);

        const int32_t rawDmg = config_.scaledDefenseDmg(b.type, b.level);
        const bool isMortar = (b.type == "mortar");

        BattleProjectile p;
        p.entity_id = next_id_++;
        p.type_id = projectileTypeIdFor(b.type, isMortar);
        p.team = bldTeam;
        p.source_entity_id = b.entity_id;
        p.source_x_mt = bx;
        p.source_y_mt = by;
        p.x_mt = bx;
        p.y_mt = by;
        p.target_entity_id = tu->entity_id;
        p.target_is_building = false;
        p.target_x_mt = tu->x_mt;
        p.target_y_mt = tu->y_mt;
        p.pre_armor_dmg = rawDmg;
        p.armor_pierce_bp = def->weapon.armor_pierce_bp;
        p.splash_radius_mt = def->weapon.splash_radius_mt;
        p.inner_splash_radius_mt = def->weapon.inner_splash_radius_mt;
        p.outer_falloff_bp = def->weapon.outer_falloff_bp;
        p.knockback_max_armor_bp = def->weapon.knockback_max_armor_bp;
        p.knockback_ticks = def->weapon.knockback_ticks;
        p.is_mortar = isMortar;
        p.is_tower = true;
        if (isMortar) {
            p.damage = rawDmg;  // Armor applied per splashed unit at impact
        } else {
            const int32_t effArmor = std::max<int32_t>(0, tu->armor_bp - def->weapon.armor_pierce_bp);
            p.damage = static_cast<int32_t>(std::max<int64_t>(1, mul_bp(rawDmg, 10000 - effArmor)));
        }
        p.ticks_remaining = static_cast<int32_t>(std::max<int64_t>(1, ceil_div(distMt, speedPerTick)));
        projectiles_.push_back(p);
    }
}

void BattleSim::resolveProjectiles() {
    std::vector<BattleEvent> unusedEvents;

    for (auto it = projectiles_.begin(); it != projectiles_.end();) {
        BattleProjectile& p = *it;
        if (!p.is_mortar && !p.target_is_building) {
            if (const BattleUnitEntity* tu = findUnit(p.target_entity_id)) {
                if (tu->alive) {
                    p.target_x_mt = tu->x_mt;
                    p.target_y_mt = tu->y_mt;
                }
            }
        }
        if (p.ticks_remaining > 1) {
            const int64_t dx = static_cast<int64_t>(p.target_x_mt) - p.x_mt;
            const int64_t dy = static_cast<int64_t>(p.target_y_mt) - p.y_mt;
            p.x_mt += static_cast<int32_t>(dx / p.ticks_remaining);
            p.y_mt += static_cast<int32_t>(dy / p.ticks_remaining);
            p.ticks_remaining -= 1;
            ++it;
            continue;
        }

        p.x_mt = p.target_x_mt;
        p.y_mt = p.target_y_mt;

        BattleUnitEntity* unitAttacker = p.is_tower ? nullptr : findUnit(p.source_entity_id);

        if (p.is_mortar) {
            const int64_t splashSq = static_cast<int64_t>(p.splash_radius_mt) * p.splash_radius_mt;
            const int64_t innerSq = static_cast<int64_t>(p.inner_splash_radius_mt) * p.inner_splash_radius_mt;
            BattleUnitEntity pseudoTower;
            pseudoTower.x_mt = p.source_x_mt;
            pseudoTower.y_mt = p.source_y_mt;
            pseudoTower.is_player_owned = false;
            for (auto& tu : units_) {
                if (!tu.alive || !tu.deployed || tu.team == p.team) continue;
                const int64_t d2 = distSqPointMt(p.target_x_mt, p.target_y_mt, tu.x_mt, tu.y_mt);
                if (d2 > splashSq) continue;
                const int32_t falloffDmg = (d2 <= innerSq)
                                               ? p.damage
                                               : static_cast<int32_t>(mul_bp(p.damage, p.outer_falloff_bp));
                const int32_t effArmor = std::max<int32_t>(0, tu.armor_bp - p.armor_pierce_bp);
                const int32_t dmg = static_cast<int32_t>(std::max<int64_t>(1, mul_bp(falloffDmg, 10000 - effArmor)));
                applyDamageToUnit(tu, dmg, falloffDmg, &pseudoTower, true);

                // Knockback 1.0 tile away if armor <= knockback_max_armor_bp and not heavy/boss (SPEC §21.5)
                if (tu.alive && tu.armor_bp <= p.knockback_max_armor_bp && !tu.is_heavy && !tu.is_boss) {
                    int64_t kdx = static_cast<int64_t>(tu.x_mt) - p.source_x_mt;
                    int64_t kdy = static_cast<int64_t>(tu.y_mt) - p.source_y_mt;
                    const int64_t kd = static_cast<int64_t>(isqrt64(static_cast<uint64_t>(kdx * kdx + kdy * kdy)));
                    if (kd > 0) {
                        const int32_t nx = std::clamp(tu.x_mt + static_cast<int32_t>((kdx * 1000LL) / kd), 500, 39500);
                        const int32_t ny = std::clamp(tu.y_mt + static_cast<int32_t>((kdy * 1000LL) / kd), 500, 39500);
                        if (occ_.at(nx / 1000, ny / 1000) == 0) {
                            tu.x_mt = nx;
                            tu.y_mt = ny;
                        }
                    }
                    tu.knockback_ticks = p.knockback_ticks;
                }
            }
            emitFx(3, p.target_x_mt, p.target_y_mt, p.knockback_ticks);
        } else if (p.target_is_building) {
            BattleBuildingEntity* tb = findBuilding(p.target_entity_id);
            if (tb && !tb->destroyed) {
                applyDamageToBuilding(*tb, p.damage, unitAttacker, unusedEvents);
            }
        } else {
            BattleUnitEntity* tu = findUnit(p.target_entity_id);
            if (tu && tu->alive) {
                BattleUnitEntity pseudoTower;
                BattleUnitEntity* srcPtr = unitAttacker;
                if (p.is_tower) {
                    pseudoTower.x_mt = p.source_x_mt;
                    pseudoTower.y_mt = p.source_y_mt;
                    pseudoTower.is_player_owned = false;
                    srcPtr = &pseudoTower;
                }
                applyDamageToUnit(*tu, p.damage, p.pre_armor_dmg, srcPtr, true);
            }
        }

        it = projectiles_.erase(it);
    }
}

void BattleSim::processDeaths(std::vector<BattleEvent>& outEvents) {
    bool occDirty = false;
    const int32_t starsBefore = stars();

    for (auto& b : buildings_) {
        if (!b.destroyed && b.invuln_floor_hp == 0 && b.hp <= 0) {
            b.hp = 0;
            b.destroyed = true;
            occDirty = true;
            if (b.is_countable) {
                destroyed_countable_ += 1;
            }
            if (b.is_tent || (setup_.mode == BattleMode::LanAttack && b.is_town_hall)) {
                tent_destroyed_ = true;
            }
            BattleEvent ev;
            ev.type = "STRUCTURE_DESTROYED";
            ev.id = b.source_id;
            outEvents.push_back(ev);
        }
    }

    if (occDirty) {
        rebuildOccupancy();
    }

    const int32_t starsAfter = stars();
    if (starsAfter > starsBefore && setup_.mode != BattleMode::Raid) {
        for (int32_t s = starsBefore + 1; s <= starsAfter; ++s) {
            BattleEvent ev;
            ev.type = "STAR_EARNED";
            ev.stars = s;
            outEvents.push_back(ev);
        }
    }

    for (auto& u : units_) {
        if (u.alive && u.hp <= 0) {
            u.hp = 0;
            u.alive = false;
        }
    }
}

int32_t BattleSim::destructionPct() const {
    if (total_countable_ <= 0) return 0;
    return static_cast<int32_t>((100LL * destroyed_countable_) / total_countable_);
}

int32_t BattleSim::stars() const {
    if (setup_.mode == BattleMode::Raid) {
        return (outcome_ == BattleOutcome::Victory) ? 3 : 0;
    }
    const int32_t pct = destructionPct();
    if (pct >= 100) return 3;
    if (tent_destroyed_ && pct >= 50) return 2;
    if (pct >= 50) return 1;
    return 0;
}

void BattleSim::finalizeOutcome(BattleOutcome res, std::vector<BattleEvent>& outEvents) {
    if (outcome_ != BattleOutcome::Running) return;
    outcome_ = res;

    // Survival XP & UNIT_LEVEL_UP checks (SPEC §21.6, §28.3)
    const bool win = (setup_.mode == BattleMode::Raid) ? (res == BattleOutcome::Victory) : (stars() >= 1);
    const int32_t winMultBp = win ? config_.constants().xp_win_mult_bp : config_.constants().xp_retreat_mult_bp;
    const int32_t maxUnitLv = config_.thLimit(setup_.town_hall_level).max_unit_lv;
    const int64_t maxXp = config_.cumulativeXpForLevel(maxUnitLv);

    for (auto& u : units_) {
        if (!u.is_player_owned) continue;
        if (u.alive && u.deployed) {
            const int64_t surv = mul_bp(
                static_cast<int64_t>(config_.constants().xp_survival_base) * 1000LL *
                    std::max<int32_t>(1, setup_.difficulty_tier),
                winMultBp);
            u.milli_xp += surv;
        }
        if (u.is_hero) {
            u.milli_xp = mul_bp(u.milli_xp, config_.hero().xp_mult_bp);
        }
        if (u.deployed) {
            const int64_t xpGain = div_rnd(u.milli_xp, 1000);
            const int64_t totalXp = std::min(maxXp, u.start_xp + xpGain);
            int32_t lv = u.level;
            while (lv < maxUnitLv && totalXp >= config_.cumulativeXpForLevel(lv + 1)) {
                ++lv;
            }
            if (lv > u.level) {
                BattleEvent lup;
                lup.type = "UNIT_LEVEL_UP";
                lup.id = u.source_id;
                lup.level = lv;
                outEvents.push_back(lup);
                emitFx(5, u.x_mt, u.y_mt, 20);
            }
        }
    }

    BattleEvent ev;
    ev.type = "BATTLE_ENDED";
    ev.outcome = (res == BattleOutcome::Victory) ? "victory"
                 : (res == BattleOutcome::Defeat) ? "defeat"
                                                  : "retreat";
    ev.stars = stars();
    ev.destruction_pct = destructionPct();
    outEvents.push_back(ev);
}

void BattleSim::checkEndConditions(std::vector<BattleEvent>& outEvents) {
    if (retreat_requested_) {
        finalizeOutcome(BattleOutcome::Retreat, outEvents);
        return;
    }

    if (setup_.mode == BattleMode::Raid) {
        bool anyPending = false;
        for (const auto& ps : pending_spawns_) {
            if (!ps.spawned) {
                anyPending = true;
                break;
            }
        }
        bool anyMonsterAlive = false;
        for (const auto& u : units_) {
            if (u.render_kind == 3 && u.alive) {
                anyMonsterAlive = true;
                break;
            }
        }
        if (!anyPending && !anyMonsterAlive) {
            finalizeOutcome(BattleOutcome::Victory, outEvents);
            return;
        }

        bool thAlive = false;
        for (const auto& b : buildings_) {
            if (b.is_town_hall && !b.destroyed) {
                thAlive = true;
                break;
            }
        }
        const int32_t capTicks = setup_.duration_cap_sec * config_.constants().tick_hz;
        if (!thAlive || active_ticks_ >= capTicks) {
            finalizeOutcome(BattleOutcome::Defeat, outEvents);
            return;
        }
    } else {
        if (destructionPct() >= 100) {
            finalizeOutcome(BattleOutcome::Victory, outEvents);
            return;
        }
        bool anyUndeployed = false;
        bool anyAlivePlayer = false;
        if (setup_.mode == BattleMode::LanAttack) {
            if (setup_.headless_verify) {
                anyUndeployed = true;
            } else {
                for (const auto& r : reserve_attackers_) {
                    if (!r.deployed) anyUndeployed = true;
                }
            }
            for (const auto& u : units_) {
                if (u.is_player_owned && u.deployed && u.alive) anyAlivePlayer = true;
            }
        } else {
            for (const auto& u : units_) {
                if (!u.is_player_owned) continue;
                if (!u.deployed) anyUndeployed = true;
                if (u.deployed && u.alive) anyAlivePlayer = true;
            }
        }
        const int32_t capTicks = setup_.duration_cap_sec * config_.constants().tick_hz;
        if (active_ticks_ >= capTicks || (!anyUndeployed && !anyAlivePlayer)) {
            finalizeOutcome(stars() >= 1 ? BattleOutcome::Victory : BattleOutcome::Defeat, outEvents);
            return;
        }
    }
}

std::vector<BattleEvent> BattleSim::step() {
    std::vector<BattleEvent> events;
    if (outcome_ != BattleOutcome::Running) {
        return events;
    }

    // 1. Apply scheduled commands for this tick (SPEC §21.1)
    for (auto it = queued_commands_.begin(); it != queued_commands_.end();) {
        if (it->tick <= tick_) {
            const BattleCommand cmd = *it;
            it = queued_commands_.erase(it);
            applyCommand(cmd);
        } else {
            ++it;
        }
    }

    // 2. Raid spawns
    if (setup_.mode == BattleMode::Raid) {
        spawnDueMonsters();
    }

    // 3. Update timers/statuses
    updateTimersAndStatuses();

    // 4. Retarget
    retargetAll();

    // 5. Move
    moveAll();

    // 6. Attack
    attackAll();

    // 7. Resolve projectiles
    resolveProjectiles();

    // 8. Deaths
    processDeaths(events);

    // 9. Advance tick & End checks
    if (timer_started_) {
        active_ticks_ += 1;
    }
    tick_ += 1;
    checkEndConditions(events);
    return events;
}

BattleUnitEntity* BattleSim::findUnit(uint32_t id) {
    for (auto& u : units_) {
        if (u.entity_id == id) return &u;
    }
    return nullptr;
}

const BattleUnitEntity* BattleSim::findUnit(uint32_t id) const {
    for (const auto& u : units_) {
        if (u.entity_id == id) return &u;
    }
    return nullptr;
}

BattleBuildingEntity* BattleSim::findBuilding(uint32_t id) {
    for (auto& b : buildings_) {
        if (b.entity_id == id) return &b;
    }
    return nullptr;
}

const BattleBuildingEntity* BattleSim::findBuilding(uint32_t id) const {
    for (const auto& b : buildings_) {
        if (b.entity_id == id) return &b;
    }
    return nullptr;
}

int32_t BattleSim::timeRemainingSec() const {
    const int32_t capTicks = setup_.duration_cap_sec * config_.constants().tick_hz;
    const int32_t remTicks = std::max<int32_t>(0, capTicks - active_ticks_);
    return static_cast<int32_t>(ceil_div(remTicks, config_.constants().tick_hz));
}

int32_t BattleSim::heroRallyCdSec() const {
    for (const auto& u : units_) {
        if (u.is_hero && u.team == 0) {
            return static_cast<int32_t>(ceil_div(u.rally_cd_ticks, config_.constants().tick_hz));
        }
    }
    return 0;
}

bool BattleSim::heroRallyReady() const {
    for (const auto& u : units_) {
        if (u.is_hero && u.team == 0 && u.alive && u.deployed) {
            return u.rally_cd_ticks == 0;
        }
    }
    return false;
}

bool BattleSim::canDeployUnit(const std::string& unitId, ErrorCode* outErr) const {
    if (unitId.empty()) {
        if (outErr) *outErr = ErrorCode::ERR_BAD_PARAMS;
        return false;
    }
    const BattleUnitEntity* match = nullptr;
    const auto& pool = (setup_.mode == BattleMode::LanAttack) ? reserve_attackers_ : units_;
    for (const auto& u : pool) {
        if (u.is_player_owned && u.source_id == unitId) {
            match = &u;
            break;
        }
    }
    if (!match) {
        if (outErr) *outErr = ErrorCode::ERR_NOT_FOUND;
        return false;
    }
    if (match->deployed) {
        if (outErr) *outErr = ErrorCode::ERR_WRONG_STATE;
        return false;
    }
    for (const auto& c : queued_commands_) {
        if (c.type == BattleCommand::Type::DeployUnit && c.unit_id == unitId) {
            if (outErr) *outErr = ErrorCode::ERR_WRONG_STATE;
            return false;
        }
    }
    if (outErr) *outErr = ErrorCode::OK;
    return true;
}

bool BattleSim::heroAlive() const {
    for (const auto& u : units_) {
        if (u.is_hero && u.team == 0 && u.alive && u.deployed) {
            return true;
        }
    }
    return false;
}

uint64_t BattleSim::stateHash() const {
    uint64_t h = 14695981039346656037ULL;
    h = mix64(h, static_cast<uint64_t>(tick_));
    h = mix64(h, static_cast<uint64_t>(outcome_));
    for (const auto& b : buildings_) {
        h = mix64(h, b.entity_id);
        h = mix64(h, static_cast<uint64_t>(b.hp));
        h = mix64(h, b.destroyed ? 1ULL : 0ULL);
        h = mix64(h, static_cast<uint64_t>(b.attack_cd_ticks));
    }
    for (const auto& u : units_) {
        h = mix64(h, u.entity_id);
        h = mix64(h, static_cast<uint64_t>(u.hp));
        h = mix64(h, static_cast<uint64_t>(static_cast<uint32_t>(u.x_mt)));
        h = mix64(h, static_cast<uint64_t>(static_cast<uint32_t>(u.y_mt)));
        h = mix64(h, static_cast<uint64_t>(u.atk_cd_ticks));
        h = mix64(h, static_cast<uint64_t>(u.knockback_ticks));
        h = mix64(h, static_cast<uint64_t>(u.milli_xp));
        h = mix64(h, u.alive ? 1ULL : 0ULL);
        h = mix64(h, u.deployed ? 1ULL : 0ULL);
    }
    for (const auto& p : projectiles_) {
        h = mix64(h, p.entity_id);
        h = mix64(h, static_cast<uint64_t>(p.ticks_remaining));
        h = mix64(h, p.target_entity_id);
        h = mix64(h, static_cast<uint64_t>(p.damage));
    }
    return h;
}

uint64_t BattleSim::lanResultHash() const {
    uint64_t h = 14695981039346656037ULL;
    h = mix64(h, static_cast<uint64_t>(tick_));
    h = mix64(h, static_cast<uint64_t>(destructionPct()));
    h = mix64(h, static_cast<uint64_t>(stars()));
    for (const auto& b : buildings_) {
        h = mix64(h, b.entity_id);
        h = mix64(h, static_cast<uint64_t>(b.hp));
        h = mix64(h, b.destroyed ? 1ULL : 0ULL);
    }
    for (const auto& u : units_) {
        h = mix64(h, u.entity_id);
        h = mix64(h, static_cast<uint64_t>(u.type_id));
        h = mix64(h, static_cast<uint64_t>(u.level));
        h = mix64(h, static_cast<uint64_t>(u.team));
        h = mix64(h, static_cast<uint64_t>(u.hp));
        h = mix64(h, static_cast<uint64_t>(static_cast<uint32_t>(u.x_mt)));
        h = mix64(h, static_cast<uint64_t>(static_cast<uint32_t>(u.y_mt)));
        h = mix64(h, u.alive ? 1ULL : 0ULL);
    }
    return h;
}

BattleResult BattleSim::buildResult(const GameState& homeState, const GameConfig& config) const {
    BattleResult res;
    res.battle_id = setup_.battle_id;
    res.mode = setup_.mode;
    res.outcome = outcome_;
    res.ticks = tick_;
    res.destruction_pct = destructionPct();
    res.stars = stars();
    res.wave_number = setup_.wave_number;
    res.is_boss_wave = setup_.is_boss_wave;
    res.call_early = setup_.call_early;
    res.campaign_level_id = setup_.campaign_level_id;
    res.now_epoch_ms = setup_.now_epoch_ms;
    res.state_hash = stateHash();
    res.defender_player_id = setup_.defender_player_id;
    res.defender_village_name = setup_.defender_village_name;
    res.lan_result_hash = lanResultHash();

    if (setup_.mode == BattleMode::Raid) {
        const int64_t woodHr = ratePerHourMilli(homeState, config, Resource::Wood);
        const int64_t stoneHr = ratePerHourMilli(homeState, config, Resource::Stone);
        const int64_t foodHr = ratePerHourMilli(homeState, config, Resource::Food);

        if (outcome_ == BattleOutcome::Victory) {
            const int32_t mins = setup_.is_boss_wave
                                     ? config.constants().raid_loot_boss_minutes
                                     : config.constants().raid_loot_normal_minutes;
            const int64_t earlyBp = setup_.call_early ? config.constants().call_early_loot_bp : 10000;
            auto chestFor = [&](int64_t rateMilliHr) -> int64_t {
                const int64_t baseUnits = (rateMilliHr * mins) / 60000LL;
                return mul_bp(baseUnits, earlyBp);
            };
            res.loot_gained.wood = chestFor(woodHr);
            res.loot_gained.stone = chestFor(stoneHr);
            res.loot_gained.food = chestFor(foodHr);
            if (setup_.is_boss_wave) {
                res.loot_gained.gold = 25LL * (setup_.wave_number / 5) + 10LL * homeState.town_hall_level;
            }
        } else {
            const int32_t stockPct = config.constants().plunder_stock_pct;
            const int32_t maxHours = config.constants().plunder_max_hours_of_production;
            auto plunderFor = [&](int64_t stockMilli, int64_t rateMilliHr) -> int64_t {
                const int64_t stock = stockMilli / 1000LL;
                const int64_t pStock = (stock * stockPct) / 100LL;
                const int64_t pProd = (rateMilliHr * maxHours) / 1000LL;
                return std::max<int64_t>(0, std::min(stock, std::min(pStock, pProd)));
            };
            res.plunder_lost.wood = plunderFor(homeState.resources.wood_milli, woodHr);
            res.plunder_lost.stone = plunderFor(homeState.resources.stone_milli, stoneHr);
            res.plunder_lost.food = plunderFor(homeState.resources.food_milli, foodHr);
            res.plunder_lost.gold = 0;  // Never Gold (SPEC §22.7)
        }
    } else if (setup_.mode == BattleMode::Campaign) {
        if (const CampaignLevelDef* lvDef = config.findCampaignLevel(setup_.campaign_level_id)) {
            const CampaignLootOutcome lo =
                CampaignRules::lootFor(homeState, config, *lvDef, res.stars, setup_.now_epoch_ms);
            res.loot_gained = lo.loot;
            res.is_replay = lo.is_replay;
            res.new_claimed_pct = lo.new_claimed_pct;
            res.fatigue_bp = lo.fatigue_bp;
        }
    }

    const int32_t maxUnitLv = config.thLimit(homeState.town_hall_level).max_unit_lv;
    const int64_t maxXp = config.cumulativeXpForLevel(maxUnitLv);
    for (const auto& u : units_) {
        if (!u.is_player_owned || !u.deployed) continue;
        UnitBattleFate f;
        f.id = u.source_id;
        f.type = u.type;
        f.start_level = u.level;
        f.is_hero = u.is_hero;
        f.xp_gained = div_rnd(u.milli_xp, 1000);
        f.final_hp = u.alive ? u.hp : 0;
        f.max_hp = u.max_hp;
        f.survived = u.alive;
        f.permanently_lost = (!u.alive && !u.is_hero && setup_.mode != BattleMode::Raid);
        f.returning = (u.alive && !u.is_hero && setup_.mode != BattleMode::Raid);

        int64_t startXp = u.start_xp;
        if (u.is_hero) {
            startXp = homeState.army.hero.xp;
        } else {
            for (const auto& t : homeState.army.troops) {
                if (t.id == u.source_id) {
                    startXp = t.xp;
                    break;
                }
            }
        }
        const int64_t totalXp = std::min(maxXp, startXp + f.xp_gained);
        int32_t lv = u.level;
        while (lv < maxUnitLv && totalXp >= config.cumulativeXpForLevel(lv + 1)) {
            ++lv;
        }
        f.start_xp = startXp;
        f.final_xp = totalXp;
        f.next_level_xp = (lv < maxUnitLv) ? config.cumulativeXpForLevel(lv + 1) : maxXp;
        f.final_level = lv;
        res.unit_fates.push_back(f);
    }

    return res;
}

void BattleSim::applyResultToGameState(GameState& state,
                                       const GameConfig& config,
                                       const BattleResult& result) {
    const int32_t maxUnitLv = config.thLimit(state.town_hall_level).max_unit_lv;
    const int64_t maxXp = config.cumulativeXpForLevel(maxUnitLv);

    // Apply loot / plunder
    state.resources.wood_milli = std::max<int64_t>(
        0, state.resources.wood_milli + (result.loot_gained.wood - result.plunder_lost.wood) * 1000LL);
    state.resources.stone_milli = std::max<int64_t>(
        0, state.resources.stone_milli + (result.loot_gained.stone - result.plunder_lost.stone) * 1000LL);
    state.resources.food_milli = std::max<int64_t>(
        0, state.resources.food_milli + (result.loot_gained.food - result.plunder_lost.food) * 1000LL);
    state.resources.gold_milli = std::max<int64_t>(
        0, state.resources.gold_milli + (result.loot_gained.gold - result.plunder_lost.gold) * 1000LL);

    // Apply unit & hero XP + post-battle state
    for (const auto& fate : result.unit_fates) {
        if (fate.is_hero) {
            HeroState& h = state.army.hero;
            h.xp = std::min(maxXp, h.xp + fate.xp_gained);
            while (h.level < maxUnitLv && h.xp >= config.cumulativeXpForLevel(h.level + 1)) {
                h.level += 1;
            }
            const int32_t newMaxHp = config.scaledHeroHp(h.level);
            if (!fate.survived) {
                h.current_hp = 0;
                h.state = "recovering";
                h.recovery_remaining_ms = static_cast<int64_t>(config.hero().recovery_ko_sec) * 1000LL;
            } else if (fate.final_hp < fate.max_hp && fate.max_hp > 0) {
                const int32_t missing = fate.max_hp - fate.final_hp;
                const int64_t recSec = ceil_div(
                    static_cast<int64_t>(config.hero().recovery_full_heal_sec) * missing, fate.max_hp);
                h.current_hp = std::min(fate.final_hp, newMaxHp);
                h.state = "recovering";
                h.recovery_remaining_ms = std::max<int64_t>(1, recSec) * 1000LL;
            } else {
                h.current_hp = newMaxHp;
                h.state = "stationed";
                h.recovery_remaining_ms = 0;
            }
            continue;
        }

        for (size_t i = 0; i < state.army.troops.size(); ++i) {
            TroopState& t = state.army.troops[i];
            if (t.id != fate.id) continue;

            if (!fate.survived && result.mode != BattleMode::Raid) {
                // Non-raid battles permanently lose KO'd troops (SPEC §20.6)
                state.army.troops.erase(state.army.troops.begin() + static_cast<std::ptrdiff_t>(i));
                break;
            }

            t.xp = std::min(maxXp, t.xp + fate.xp_gained);
            while (t.level < maxUnitLv && t.xp >= config.cumulativeXpForLevel(t.level + 1)) {
                t.level += 1;
            }
            const int32_t newMaxHp = config.scaledUnitHp(t.type, t.level);
            if (result.mode != BattleMode::Raid) {
                // Surviving offensive troops march back for 30s before healing/stationed (SPEC §20.5)
                t.current_hp = std::min(fate.final_hp, newMaxHp);
                t.state = "returning";
                t.heal_remaining_ms = static_cast<int64_t>(config.constants().march_back_sec) * 1000LL;
                t.heal_blocked = false;
            } else if (!fate.survived) {
                // Raid KO'd defenders revive 100% under §20.6 healing rule
                t.current_hp = 0;
                Army::startHealing(state, config, t.id);
            } else if (fate.final_hp < fate.max_hp) {
                t.current_hp = std::min(fate.final_hp, newMaxHp);
                Army::startHealing(state, config, t.id);
            } else {
                t.current_hp = newMaxHp;
                t.state = "stationed";
                t.heal_remaining_ms = 0;
                t.heal_blocked = false;
            }
            break;
        }
    }

    // Any troops/hero still flagged "away" that were never deployed return cleanly
    if (state.army.hero.state == "away") {
        state.army.hero.state = "stationed";
    }
    for (auto& t : state.army.troops) {
        if (t.state == "away") {
            t.state = "stationed";
        }
    }

    if (result.mode == BattleMode::Raid) {
        // Post-raid 100% auto-repair; Ancient Gold Mine leaves damaged (SPEC §22.7)
        for (auto& b : state.buildings) {
            if (b.state == "damaged") {
                b.state = "active";
            }
        }
        state.raid_state.wave_number += 1;
        state.raid_state.state = "countdown";
        state.raid_state.seconds_until_next_raid = config.constants().raid_interval_sec;
        state.raid_state.is_boss_wave_next = (state.raid_state.wave_number % 5 == 0);
    } else if (result.mode == BattleMode::Campaign) {
        if (const CampaignLevelDef* lvDef = config.findCampaignLevel(result.campaign_level_id)) {
            CampaignLootOutcome lo;
            lo.loot = result.loot_gained;
            lo.is_replay = result.is_replay;
            lo.new_claimed_pct = result.new_claimed_pct;
            lo.fatigue_bp = result.fatigue_bp;
            CampaignRules::recordOutcome(state, *lvDef, result.stars, lo, result.now_epoch_ms);
        }
    }
}

void BattleSim::fillRender(RenderBuffer& buf, const GameConfig& config, const std::string& selectedId) const {
    if (!buf.data || buf.capacity < 16) {
        buf.entity_count = 0;
        return;
    }
    const size_t maxEntities = (buf.capacity - 16) / 32;
    size_t count = 0;

    auto writeRecord = [&](uint32_t id,
                           uint16_t kind,
                           uint16_t typeId,
                           int32_t xMt,
                           int32_t yMt,
                           uint16_t wTiles,
                           uint16_t hTiles,
                           uint16_t hpBp,
                           uint8_t level,
                           uint8_t team,
                           uint8_t stateByte,
                           uint8_t animByte,
                           uint16_t flags) {
        if (count >= maxEntities) return;
        uint8_t* rec = buf.data + 16 + count * 32;
        std::memset(rec, 0, 32);
        writeU32Le(rec + 0, id);
        writeU16Le(rec + 4, kind);
        writeU16Le(rec + 6, typeId);
        writeI32Le(rec + 8, xMt);
        writeI32Le(rec + 12, yMt);
        writeU16Le(rec + 16, wTiles);
        writeU16Le(rec + 18, hTiles);
        writeU16Le(rec + 20, hpBp);
        rec[22] = level;
        rec[23] = team;
        rec[24] = stateByte;
        rec[25] = animByte;
        writeU16Le(rec + 26, flags);
        ++count;
    };

    const uint8_t bldTeam = (setup_.mode == BattleMode::Raid) ? 0 : 1;
    for (const auto& b : buildings_) {
        const uint16_t hpBp = (b.max_hp > 0)
                                  ? static_cast<uint16_t>(std::clamp(
                                        (static_cast<int64_t>(b.hp) * 10000LL) / b.max_hp, 0LL, 10000LL))
                                  : 10000;
        uint16_t flags = 0;
        if (!selectedId.empty() && b.source_id == selectedId) flags |= 1u;
        if (b.destroyed) flags |= 4u;
        const uint8_t stByte = b.destroyed
                                   ? 3
                                   : ((b.invuln_floor_hp > 0 && b.hp <= b.invuln_floor_hp)
                                          ? buildingRenderState("damaged")
                                          : buildingRenderState("active"));
        const uint8_t animByte = (b.fire_anim_ticks > 0) ? 1 : 0;
        writeRecord(
            parseNumericSuffixId(b.source_id),
            1,
            static_cast<uint16_t>(b.type_id),
            b.grid_x * 1000,
            b.grid_y * 1000,
            static_cast<uint16_t>(b.width),
            static_cast<uint16_t>(b.height),
            hpBp,
            static_cast<uint8_t>(b.level),
            bldTeam,
            stByte,
            animByte,
            flags);
    }

    for (const auto& u : units_) {
        if (!u.alive || !u.deployed) continue;
        const uint16_t hpBp = (u.max_hp > 0)
                                  ? static_cast<uint16_t>(std::clamp(
                                        (static_cast<int64_t>(u.hp) * 10000LL) / u.max_hp, 0LL, 10000LL))
                                  : 10000;
        uint8_t anim = 0;
        if (u.knockback_ticks > 0) anim = 2;
        else if (u.attack_anim_ticks > 0) anim = 1;

        uint16_t flags = 0;
        if (u.is_hero) flags |= 8u;
        if (u.is_boss) flags |= 16u;
        if (u.burn_ticks > 0) flags |= 32u;

        writeRecord(
            u.entity_id,
            u.render_kind,
            static_cast<uint16_t>(u.type_id),
            u.x_mt,
            u.y_mt,
            1,
            1,
            hpBp,
            static_cast<uint8_t>(u.level),
            u.team,
            0,
            anim,
            flags);
    }

    for (const auto& p : projectiles_) {
        writeRecord(
            p.entity_id,
            4,
            p.type_id,
            p.x_mt,
            p.y_mt,
            1,
            1,
            10000,
            1,
            p.team,
            p.is_mortar ? 1 : 0,
            0,
            0);
    }

    for (const auto& f : fx_) {
        writeRecord(
            f.entity_id,
            5,
            f.type_id,
            f.x_mt,
            f.y_mt,
            1,
            1,
            10000,
            1,
            0,
            0,
            0,
            0);
    }

    (void)config;
    writeU32Le(buf.data + 0, 0x43445242u);  // 'CDRB'
    writeU32Le(buf.data + 4, 1u);
    writeU32Le(buf.data + 8, static_cast<uint32_t>(count));
    writeU32Le(buf.data + 12, static_cast<uint32_t>(tick_));
    buf.entity_count = static_cast<int32_t>(count);
}

}  // namespace clashdev
