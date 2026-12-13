#pragma once

#include <cstdint>

namespace clashdev {

// Frozen constant tables from SPEC §17.3 (1-based level -> index Lv - 1).
extern const int32_t HP_SCALE[12];
extern const int32_t DMG_SCALE[12];
extern const int32_t WALL_HP_SCALE[12];
extern const int32_t BDS_DEFENSE_BP[12];
extern const int32_t BDS_WALL_BP[12];
extern const int32_t BDS_UNIT_BP[12];
extern const int32_t BDS_HERO_BP[12];
extern const int32_t COST_SCALE[10];
extern const int32_t TIME_SCALE_MILLI[10];
extern const int32_t XP_NEXT[11];
extern const int32_t BUILDER_SPEED_BP[6];

}  // namespace clashdev
