#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace clashdev {

struct SnapshotBuilding {
    int32_t type_id = 0;
    int32_t level = 1;
    int32_t grid_x = 0;
    int32_t grid_y = 0;
};

struct SnapshotDefender {
    int32_t type_id = 0;
    int32_t level = 1;
    int32_t hp_bp = 10000;
};

struct SnapshotHero {
    int32_t level = 1;
    int32_t hp_bp = 10000;
};

struct BaseSnapshot {
    std::string player_id;
    std::string chief_name;
    std::string village_name;
    std::string crest_id;
    int32_t th_level = 1;
    int32_t bds = 0;
    std::vector<SnapshotBuilding> buildings;
    std::vector<SnapshotDefender> defenders;
    bool has_hero = false;
    SnapshotHero hero;
};

/// BaseSnapshot serializer, strict validator, and bounded GZIP helper (SPEC §25.3, §29.1).
class Snapshot {
public:
    static BaseSnapshot make(const GameState& state, const GameConfig& config);
    static std::string toJson(const BaseSnapshot& snap);
    static bool fromJson(const std::string& jsonStr, BaseSnapshot& out, std::string* err = nullptr);
    static bool validate(const BaseSnapshot& snap, const GameConfig& config, std::string* err = nullptr);

    static std::vector<uint8_t> gzipCompress(const std::string& raw);
    static bool gzipDecompress(const std::vector<uint8_t>& gz, size_t maxRawBytes, std::string& out);
};

}  // namespace clashdev
