#pragma once

#include <clashdev/state.h>
#include <nlohmann/json.hpp>
#include <string>

namespace clashdev {

class SaveMigrator {
public:
    static nlohmann::json migrate(const nlohmann::json& raw, ErrorCode* outErr = nullptr);
};

GameState fromJson(const nlohmann::json& j);
nlohmann::json toJson(const GameState& state);

std::string serializeWithChecksum(const GameState& state);
ErrorCode loadWithChecksum(const std::string& rawJson, GameState& outState);

}  // namespace clashdev
