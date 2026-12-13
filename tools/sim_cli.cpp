#include <clashdev/config.h>
#include <clashdev/engine.h>

#include <fstream>
#include <iostream>
#include <nlohmann/json.hpp>
#include <sstream>
#include <string>

namespace {

std::string readFile(const std::string& path) {
    std::ifstream in(path, std::ios::in | std::ios::binary);
    if (!in.is_open()) {
        return "";
    }
    std::ostringstream ss;
    ss << in.rdbuf();
    return ss.str();
}

}  // namespace

int main(int argc, char** argv) {
    const std::string configPath = (argc >= 2) ? argv[1] : "app/src/main/assets/game_config.json";
    const std::string campaignPath = (argc >= 3) ? argv[2] : "app/src/main/assets/campaign_levels.json";

    const std::string cfgJson = readFile(configPath);
    const std::string campJson = readFile(campaignPath);
    const clashdev::GameConfig cfg = clashdev::GameConfig::load(cfgJson, campJson);
    if (!cfg.isValid()) {
        std::cerr << "Failed to load config: " << cfg.loadError() << "\n";
        return 1;
    }

    clashdev::Engine engine(cfg);
    const auto newGameRes = engine.execute(R"({
        "cmd": "NEW_GAME",
        "chief_name": "Chief_Proto",
        "village_name": "Prototype Keep",
        "crest_id": "shield_01"
    })");
    if (!newGameRes.ok) {
        std::cerr << "NEW_GAME failed: " << newGameRes.code << "\n";
        return 1;
    }

    // Place a Lv1 Stone Miner adjacent to rock quarry at (4,10)
    const auto minerRes = engine.execute(R"({"cmd":"PLACE_BUILDING","type":"miner","x":4,"y":10})");
    // Advance offline 10 hours to finish Stone Miner and stockpile resources for TH1 -> TH2
    engine.resolveOffline(36000);

    std::string thId;
    std::string farmId;
    const nlohmann::json blds = nlohmann::json::parse(engine.query("buildings", "{}"));
    for (const auto& b : blds["buildings"]) {
        if (b["type"] == "town_hall") thId = b["id"].get<std::string>();
        if (b["type"] == "farm") farmId = b["id"].get<std::string>();
    }

    // Upgrade Town Hall Lv1 -> Lv2 and complete offline
    const auto thUpRes = engine.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", thId}}.dump());
    engine.resolveOffline(36000);

    // At TH2: place a 2nd Farm and upgrade starter Farm Lv1 -> Lv2, then advance 2 hours (7200s) offline
    const auto placeFarm2Res = engine.execute(R"({"cmd":"PLACE_BUILDING","type":"farm","x":8,"y":22})");
    const auto upgradeFarm1Res = engine.execute(nlohmann::json{{"cmd", "UPGRADE_BUILDING"}, {"id", farmId}}.dump());

    const std::string offline2hJson = engine.resolveOffline(7200);
    const nlohmann::json out = {
        {"config_sha256", cfg.sha256Hex()},
        {"place_stone_miner", {{"ok", minerRes.ok}, {"code", minerRes.code}}},
        {"upgrade_th2", {{"ok", thUpRes.ok}, {"code", thUpRes.code}}},
        {"place_farm_2", {{"ok", placeFarm2Res.ok}, {"code", placeFarm2Res.code}}},
        {"upgrade_farm_1", {{"ok", upgradeFarm1Res.ok}, {"code", upgradeFarm1Res.code}}},
        {"offline_2h", nlohmann::json::parse(offline2hJson)},
        {"hud", nlohmann::json::parse(engine.query("hud", "{}"))},
        {"buildings", nlohmann::json::parse(engine.query("buildings", "{}"))}
    };
    std::cout << out.dump(2) << "\n";
    return 0;
}
