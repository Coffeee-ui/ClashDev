#pragma once

#include <clashdev/config.h>
#include <clashdev/pathfinding.h>
#include <clashdev/state.h>
#include <cstdint>
#include <string>
#include <vector>

namespace clashdev {

struct WaveGroup {
    std::string monster_type;
    int32_t count = 0;
    int32_t level = 1;
    bool is_boss = false;
};

struct WaveSpec {
    int32_t wave_number = 1;
    int32_t bds = 0;
    int32_t budget = 0;
    int32_t monster_level = 1;
    int32_t boss_level = 1;
    bool is_boss_wave = false;
    char spawn_edge = 'N';
    std::vector<Tile> spawn_window;
    std::vector<WaveGroup> groups;
};

int32_t bds(const GameState& state, const GameConfig& config);
WaveSpec makeWave(const GameState& state, const GameConfig& config, int32_t waveNumber);

}  // namespace clashdev
