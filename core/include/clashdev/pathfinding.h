#pragma once

#include <cstdint>
#include <vector>

namespace clashdev {

struct Tile {
    int32_t x = 0;
    int32_t y = 0;

    bool operator==(const Tile& other) const {
        return x == other.x && y == other.y;
    }
};

struct TargetSpec {
    int32_t x0 = 0;
    int32_t y0 = 0;
    int32_t w = 1;
    int32_t h = 1;
    int32_t range_mt = 1000;
    int32_t min_range_mt = 0;
    bool is_point = false;
    int32_t point_x_mt = 0;
    int32_t point_y_mt = 0;
};

struct Occupancy {
    static constexpr int32_t kSize = 40;
    // 0 = walkable, 1 = impassable terrain or non-wall structure, 2 = wall
    uint8_t cells[kSize * kSize]{};

    uint8_t at(int32_t x, int32_t y) const {
        if (x < 0 || y < 0 || x >= kSize || y >= kSize) {
            return 1;
        }
        return cells[y * kSize + x];
    }

    void set(int32_t x, int32_t y, uint8_t value) {
        if (x >= 0 && y >= 0 && x < kSize && y < kSize) {
            cells[y * kSize + x] = value;
        }
    }
};

struct Path {
    bool found = false;
    bool hits_wall = false;
    Tile first_wall{};
    std::vector<Tile> steps;
};

class GridPathfinder {
public:
    static int64_t distSquaredToTargetMt(int32_t actorXMt, int32_t actorYMt, const TargetSpec& to);
    static bool inRangeMt(int32_t actorXMt, int32_t actorYMt, const TargetSpec& to);
    static Path find(Tile from, const TargetSpec& to, const Occupancy& occ, bool allowWalls);
};

}  // namespace clashdev
