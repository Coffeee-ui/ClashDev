#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <cstdint>

namespace clashdev {

class OfflineResolver {
public:
    static OfflineSummary resolve(GameState& state, const GameConfig& config, int64_t dtRawSec);
};

}  // namespace clashdev
