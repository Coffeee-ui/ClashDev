#include <clashdev/pathfinding.h>

#include <algorithm>
#include <array>
#include <cstdlib>

namespace clashdev {
namespace {

constexpr int32_t kGridCells = Occupancy::kSize * Occupancy::kSize;
constexpr int32_t kInf = 1000000000;

// Exact neighbor order from SPEC §21.4: N, NE, E, SE, S, SW, W, NW.
constexpr int32_t kDx[8] = {0, 1, 1, 1, 0, -1, -1, -1};
constexpr int32_t kDy[8] = {-1, -1, 0, 1, 1, 1, 0, -1};
constexpr int32_t kCost[8] = {10, 14, 10, 14, 10, 14, 10, 14};

int32_t heuristicCost(int32_t x, int32_t y, const TargetSpec& to) {
    if (to.is_point) {
        const int32_t tx = std::clamp(to.point_x_mt / 1000, 0, Occupancy::kSize - 1);
        const int32_t ty = std::clamp(to.point_y_mt / 1000, 0, Occupancy::kSize - 1);
        const int32_t dx = std::abs(x - tx);
        const int32_t dy = std::abs(y - ty);
        const int32_t octile = std::min(dx, dy) * 14 + std::abs(dx - dy) * 10;
        const int32_t rangeReach = (to.range_mt * 14) / 1000;
        return std::max<int32_t>(0, octile - rangeReach);
    }
    int32_t dx = 0;
    if (x < to.x0) {
        dx = to.x0 - x;
    } else if (x >= to.x0 + to.w) {
        dx = x - (to.x0 + to.w - 1);
    }
    int32_t dy = 0;
    if (y < to.y0) {
        dy = to.y0 - y;
    } else if (y >= to.y0 + to.h) {
        dy = y - (to.y0 + to.h - 1);
    }
    const int32_t octile = std::min(dx, dy) * 14 + std::abs(dx - dy) * 10;
    const int32_t rangeReach = (to.range_mt * 14) / 1000;
    return std::max<int32_t>(0, octile - rangeReach);
}

}  // namespace

int64_t GridPathfinder::distSquaredToTargetMt(int32_t actorXMt, int32_t actorYMt, const TargetSpec& to) {
    if (to.is_point) {
        const int64_t dx = static_cast<int64_t>(actorXMt) - to.point_x_mt;
        const int64_t dy = static_cast<int64_t>(actorYMt) - to.point_y_mt;
        return dx * dx + dy * dy;
    }
    const int32_t minX = to.x0 * 1000;
    const int32_t maxX = (to.x0 + to.w) * 1000;
    const int32_t minY = to.y0 * 1000;
    const int32_t maxY = (to.y0 + to.h) * 1000;
    const int64_t cx = std::clamp(actorXMt, minX, maxX);
    const int64_t cy = std::clamp(actorYMt, minY, maxY);
    const int64_t dx = static_cast<int64_t>(actorXMt) - cx;
    const int64_t dy = static_cast<int64_t>(actorYMt) - cy;
    return dx * dx + dy * dy;
}

bool GridPathfinder::inRangeMt(int32_t actorXMt, int32_t actorYMt, const TargetSpec& to) {
    const int64_t d2 = distSquaredToTargetMt(actorXMt, actorYMt, to);
    const int64_t maxR = static_cast<int64_t>(to.range_mt);
    const int64_t minR = static_cast<int64_t>(to.min_range_mt);
    return d2 <= maxR * maxR && (to.min_range_mt <= 0 || d2 >= minR * minR);
}

Path GridPathfinder::find(Tile from, const TargetSpec& to, const Occupancy& occ, bool allowWalls) {
    Path result;
    if (from.x < 0 || from.y < 0 || from.x >= Occupancy::kSize || from.y >= Occupancy::kSize) {
        return result;
    }

    auto isTileGoal = [&](int32_t x, int32_t y) -> bool {
        const uint8_t cell = occ.at(x, y);
        if (cell != 0 && !(allowWalls && cell == 2)) {
            return false;
        }
        return inRangeMt(x * 1000 + 500, y * 1000 + 500, to);
    };

    if (isTileGoal(from.x, from.y)) {
        result.found = true;
        result.steps.push_back(from);
        return result;
    }

    std::array<int32_t, kGridCells> gScore{};
    std::array<int32_t, kGridCells> fScore{};
    std::array<int32_t, kGridCells> hScore{};
    std::array<int16_t, kGridCells> parent{};
    std::array<uint8_t, kGridCells> closed{};
    std::array<uint8_t, kGridCells> inOpen{};
    gScore.fill(kInf);
    fScore.fill(kInf);
    hScore.fill(0);
    parent.fill(-1);

    const int32_t startIdx = from.y * Occupancy::kSize + from.x;
    gScore[static_cast<size_t>(startIdx)] = 0;
    hScore[static_cast<size_t>(startIdx)] = heuristicCost(from.x, from.y, to);
    fScore[static_cast<size_t>(startIdx)] = hScore[static_cast<size_t>(startIdx)];

    std::vector<int32_t> open;
    open.reserve(128);
    open.push_back(startIdx);
    inOpen[static_cast<size_t>(startIdx)] = 1;

    int32_t goalIdx = -1;

    while (!open.empty()) {
        // SPEC §21.4 open-set tie-break: lower f, lower h, lower y*40 + x
        size_t bestPos = 0;
        for (size_t i = 1; i < open.size(); ++i) {
            const int32_t a = open[i];
            const int32_t b = open[bestPos];
            if (fScore[static_cast<size_t>(a)] != fScore[static_cast<size_t>(b)]) {
                if (fScore[static_cast<size_t>(a)] < fScore[static_cast<size_t>(b)]) bestPos = i;
            } else if (hScore[static_cast<size_t>(a)] != hScore[static_cast<size_t>(b)]) {
                if (hScore[static_cast<size_t>(a)] < hScore[static_cast<size_t>(b)]) bestPos = i;
            } else if (a < b) {
                bestPos = i;
            }
        }

        const int32_t cur = open[bestPos];
        open[bestPos] = open.back();
        open.pop_back();
        inOpen[static_cast<size_t>(cur)] = 0;

        if (closed[static_cast<size_t>(cur)]) {
            continue;
        }
        closed[static_cast<size_t>(cur)] = 1;

        const int32_t cx = cur % Occupancy::kSize;
        const int32_t cy = cur / Occupancy::kSize;

        if (isTileGoal(cx, cy)) {
            goalIdx = cur;
            break;
        }

        for (int dir = 0; dir < 8; ++dir) {
            const int32_t nx = cx + kDx[dir];
            const int32_t ny = cy + kDy[dir];
            if (nx < 0 || ny < 0 || nx >= Occupancy::kSize || ny >= Occupancy::kSize) {
                continue;
            }
            const int32_t nIdx = ny * Occupancy::kSize + nx;
            if (closed[static_cast<size_t>(nIdx)]) {
                continue;
            }

            const uint8_t cell = occ.at(nx, ny);
            const bool passable = (cell == 0) || (allowWalls && cell == 2);
            if (!passable) {
                continue;
            }

            // No corner cutting (SPEC §21.4): diagonal requires both orthogonal neighbors walkable (0)
            if (kDx[dir] != 0 && kDy[dir] != 0) {
                if (occ.at(cx + kDx[dir], cy) != 0 || occ.at(cx, cy + kDy[dir]) != 0) {
                    continue;
                }
            }

            const int32_t wallPenalty = (allowWalls && cell == 2) ? 60 : 0;
            const int32_t candG = gScore[static_cast<size_t>(cur)] + kCost[dir] + wallPenalty;
            if (candG < gScore[static_cast<size_t>(nIdx)]) {
                gScore[static_cast<size_t>(nIdx)] = candG;
                hScore[static_cast<size_t>(nIdx)] = heuristicCost(nx, ny, to);
                fScore[static_cast<size_t>(nIdx)] = candG + hScore[static_cast<size_t>(nIdx)];
                parent[static_cast<size_t>(nIdx)] = static_cast<int16_t>(cur);
                if (!inOpen[static_cast<size_t>(nIdx)]) {
                    open.push_back(nIdx);
                    inOpen[static_cast<size_t>(nIdx)] = 1;
                }
            }
        }
    }

    if (goalIdx < 0) {
        return result;
    }

    std::vector<Tile> rev;
    int32_t trace = goalIdx;
    while (trace >= 0) {
        rev.push_back(Tile{trace % Occupancy::kSize, trace / Occupancy::kSize});
        if (trace == startIdx) {
            break;
        }
        trace = parent[static_cast<size_t>(trace)];
    }
    std::reverse(rev.begin(), rev.end());

    // Stop at the first wall tile along the route if Pass 2 hits a wall (SPEC §21.4)
    for (size_t i = 1; i < rev.size(); ++i) {
        if (occ.at(rev[i].x, rev[i].y) == 2) {
            result.found = true;
            result.hits_wall = true;
            result.first_wall = rev[i];
            result.steps.assign(rev.begin(), rev.begin() + static_cast<std::ptrdiff_t>(i));
            return result;
        }
    }

    result.found = true;
    result.steps = std::move(rev);
    return result;
}

}  // namespace clashdev
