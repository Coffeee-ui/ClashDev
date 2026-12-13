#include <clashdev/wave_director.h>
#include <clashdev/math.h>

#include <algorithm>

namespace clashdev {
namespace {

uint64_t playerIdLow64(const std::string& playerId) {
    uint64_t h = 14695981039346656037ULL;
    for (const char ch : playerId) {
        h ^= static_cast<uint64_t>(static_cast<unsigned char>(ch));
        h *= 1099511628211ULL;
    }
    return h;
}

int32_t defenseBaseScore(const GameConfig& config, const std::string& type) {
    // SPEC §22.1 defense bases from GameConfig
    if (type == "archer_tower") return config.constants().raid_bds_archer_tower;
    if (type == "cannon") return config.constants().raid_bds_cannon;
    if (type == "mortar") return config.constants().raid_bds_mortar;
    return 0;
}

}  // namespace

int32_t bds(const GameState& state, const GameConfig& config) {
    int64_t total = 0;
    int64_t wallScore = 0;

    const auto& tblDef = config.tables().bds_defense_bp;
    const auto& tblWall = config.tables().bds_wall_bp;
    const auto& tblUnit = config.tables().bds_unit_bp;
    const auto& tblHero = config.tables().bds_hero_bp;

    for (const auto& b : state.buildings) {
        if (b.state == "constructing") {
            continue;
        }
        const int32_t lvIdx = std::max<int32_t>(0, b.level - 1);
        const int32_t defBase = defenseBaseScore(config, b.type);
        if (defBase > 0 && static_cast<size_t>(lvIdx) < tblDef.size()) {
            total += mul_bp(defBase, tblDef[static_cast<size_t>(lvIdx)]);
        } else if (b.type == "wall" && static_cast<size_t>(lvIdx) < tblWall.size()) {
            wallScore += mul_bp(config.constants().raid_bds_wall_base, tblWall[static_cast<size_t>(lvIdx)]);
        }
    }

    const int64_t wallCap = static_cast<int64_t>(config.constants().wave_wall_score_cap_per_th) *
                            static_cast<int64_t>(state.town_hall_level);
    total += std::min(wallScore, wallCap);

    // Town Hall score (SPEC §22.1)
    total += static_cast<int64_t>(config.constants().raid_bds_th_base) *
             static_cast<int64_t>(state.town_hall_level);

    // Stationed / away / hurt units (SPEC §20.5, §22.1)
    for (const auto& t : state.army.troops) {
        const UnitDef* udef = config.findUnit(t.type);
        if (!udef) continue;
        const size_t lvIdx = static_cast<size_t>(std::max<int32_t>(0, t.level - 1));
        if (lvIdx >= tblUnit.size()) continue;
        const int64_t fullScore = mul_bp(udef->threat_score, tblUnit[lvIdx]);
        const int32_t maxHp = config.scaledUnitHp(t.type, t.level);
        const bool halved = (t.state == "away" || t.state == "returning" ||
                             t.state == "healing" || (maxHp > 0 && t.current_hp * 2 < maxHp));
        total += halved ? div_rnd(fullScore, 2) : fullScore;
    }

    // Hero score (SPEC §22.1)
    {
        const size_t lvIdx = static_cast<size_t>(std::max<int32_t>(0, state.army.hero.level - 1));
        if (lvIdx < tblHero.size()) {
            const int64_t fullHero = mul_bp(config.hero().threat_base, tblHero[lvIdx]);
            const int32_t maxHp = config.scaledHeroHp(state.army.hero.level);
            const bool halved = (state.army.hero.state == "away" ||
                                 state.army.hero.state == "returning" ||
                                 state.army.hero.state == "recovering" ||
                                 (maxHp > 0 && state.army.hero.current_hp * 2 < maxHp));
            total += halved ? div_rnd(fullHero, 2) : fullHero;
        }
    }

    return static_cast<int32_t>(total);
}

WaveSpec makeWave(const GameState& state, const GameConfig& config, int32_t waveNumber) {
    WaveSpec spec;
    const int32_t w = std::max<int32_t>(1, waveNumber);
    const int32_t th = std::max<int32_t>(1, state.town_hall_level);
    spec.wave_number = w;
    spec.bds = bds(state, config);
    const int32_t bossEvery = std::max<int32_t>(1, config.constants().wave_boss_every_waves);
    spec.is_boss_wave = (w % bossEvery == 0);

    const int64_t slopeCap = std::max<int32_t>(1, config.constants().wave_budget_slope_max_wave);
    const int64_t f = static_cast<int64_t>(config.constants().wave_budget_base_bp) +
                      static_cast<int64_t>(config.constants().wave_budget_step_bp) *
                          std::min<int64_t>(w, slopeCap);
    const int64_t raw = mul_bp(spec.bds, f);
    const int64_t typeMult = spec.is_boss_wave ? config.constants().wave_budget_boss_mult_bp : 10000;
    const int64_t floorB = mul_bp(static_cast<int64_t>(config.constants().wave_floor_per_th) * th, f);
    const int64_t ceilB = mul_bp(static_cast<int64_t>(config.constants().wave_ceil_per_th) * th, f);
    const int64_t clamped = std::max(floorB, std::min(ceilB, raw));
    spec.budget = static_cast<int32_t>(mul_bp(clamped, typeMult));

    spec.monster_level = std::min<int32_t>(th + 1, std::max<int32_t>(1, static_cast<int32_t>(div_rnd(w, 3))));
    spec.boss_level = std::min<int32_t>(spec.monster_level + 2, th + 2);

    int32_t remBudget = spec.budget;

    if (spec.is_boss_wave) {
        const int32_t b = w / bossEvery;
        std::string bossType = "flame_siege_troll";
        if (b % 3 == 1) {
            bossType = "siege_troll";
        } else if (b % 3 == 2) {
            bossType = "armored_siege_troll";
        }
        if (const MonsterDef* bdef = config.findMonster(bossType)) {
            spec.groups.push_back(WaveGroup{bossType, 1, spec.boss_level, true});
            remBudget = std::max<int32_t>(0, remBudget - bdef->threat_cost);
        }
        if (w >= 15) {
            if (const MonsterDef* b2 = config.findMonster("siege_troll")) {
                spec.groups.push_back(WaveGroup{"siege_troll", 1, spec.boss_level, true});
                remBudget = std::max<int32_t>(0, remBudget - b2->threat_cost);
            }
        }
    }

    static const char* kOrder[] = {"goblin_raider", "goblin_slinger", "dire_wolf", "orc_brute"};
    for (const char* mId : kOrder) {
        const MonsterDef* mdef = config.findMonster(mId);
        if (!mdef || w < mdef->earliest_wave || mdef->threat_cost <= 0) {
            continue;
        }
        const auto shareIt = config.constants().wave_mid_share_pct.find(mId);
        const int32_t sharePct = (shareIt != config.constants().wave_mid_share_pct.end()) ? shareIt->second : 0;
        const int64_t count = (static_cast<int64_t>(remBudget) * sharePct) /
                              (100LL * static_cast<int64_t>(mdef->threat_cost));
        if (count > 0) {
            spec.groups.push_back(WaveGroup{mId, static_cast<int32_t>(count), spec.monster_level, false});
        }
    }

    // Spawn edge & window per SPEC §17.5, §22.3
    const uint64_t seed = hash64(playerIdLow64(state.meta.player_id) ^ static_cast<uint64_t>(w));
    Rng rng{seed};
    static const char kEdges[3] = {'N', 'E', 'W'};
    spec.spawn_edge = kEdges[rng.range(3)];
    const std::string edgeKey(1, spec.spawn_edge);
    const auto edgeIt = config.constants().wave_spawn_edges.find(edgeKey);
    if (edgeIt != config.constants().wave_spawn_edges.end()) {
        const Rect& r = edgeIt->second;
        for (int32_t y = r.y0; y <= r.y1; ++y) {
            for (int32_t x = r.x0; x <= r.x1; ++x) {
                spec.spawn_window.push_back(Tile{x, y});
            }
        }
    }

    return spec;
}

}  // namespace clashdev
