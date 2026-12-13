#pragma once

#include <clashdev/config.h>
#include <clashdev/state.h>
#include <cstdint>

namespace clashdev {

enum class Resource : uint8_t {
    Wood = 0,
    Stone = 1,
    Food = 2,
    Gold = 3
};

int64_t buildingRatePerHourMilli(const GameState& state, const GameConfig& config, const Building& building);
int64_t ratePerHourMilli(const GameState& state, const GameConfig& config, Resource resource);
void accumulate(GameState& state, const GameConfig& config, int64_t seconds, int32_t pct);

bool canAfford(const ResourcesState& res, const ResourceBundle& cost);
void deductCost(ResourcesState& res, const ResourceBundle& cost);
void refundCost(ResourcesState& res, const ResourceBundle& cost, int32_t pct);

}  // namespace clashdev
