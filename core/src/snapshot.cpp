#include <clashdev/snapshot.h>

#include <clashdev/math.h>
#include <clashdev/wave_director.h>

#include <algorithm>
#include <cstring>
#include <map>
#include <nlohmann/json.hpp>

#ifdef __ANDROID__
#include <zlib.h>
#endif

namespace clashdev {
namespace {

bool setErr(std::string* err, const char* msg) {
    if (err) {
        *err = msg;
    }
    return false;
}

bool isStrictInt32(const nlohmann::json& j, int32_t& out) {
    if (!j.is_number_integer()) {
        return false;
    }
    const int64_t v = j.get<int64_t>();
    if (v < INT32_MIN || v > INT32_MAX) {
        return false;
    }
    out = static_cast<int32_t>(v);
    return true;
}

#ifndef __ANDROID__
uint32_t crc32Ieee(const uint8_t* data, size_t len) {
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < len; ++i) {
        crc ^= static_cast<uint32_t>(data[i]);
        for (int b = 0; b < 8; ++b) {
            const uint32_t mask = static_cast<uint32_t>(-static_cast<int32_t>(crc & 1u));
            crc = (crc >> 1u) ^ (0xEDB88320u & mask);
        }
    }
    return ~crc;
}

void appendU16Le(std::vector<uint8_t>& out, uint16_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8u) & 0xFFu));
}

void appendU32Le(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8u) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 16u) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 24u) & 0xFFu));
}

uint16_t readU16Le(const uint8_t* p) {
    return static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8u);
}

uint32_t readU32Le(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8u) |
           (static_cast<uint32_t>(p[2]) << 16u) |
           (static_cast<uint32_t>(p[3]) << 24u);
}
#endif

}  // namespace

BaseSnapshot Snapshot::make(const GameState& state, const GameConfig& config) {
    BaseSnapshot snap;
    snap.player_id = state.meta.player_id;
    snap.chief_name = state.meta.chief_name;
    snap.village_name = state.meta.village_name;
    snap.crest_id = state.meta.crest_id;
    snap.th_level = state.town_hall_level;
    snap.bds = bds(state, config);

    std::vector<const Building*> sortedBuildings;
    sortedBuildings.reserve(state.buildings.size());
    for (const auto& b : state.buildings) {
        if (b.state != "ruined" && b.state != "constructing" && b.level >= 1) {
            sortedBuildings.push_back(&b);
        }
    }
    std::sort(sortedBuildings.begin(), sortedBuildings.end(), [](const Building* a, const Building* b) {
        return entityOrderKey(a->id) < entityOrderKey(b->id);
    });
    for (const Building* b : sortedBuildings) {
        const BuildingDef* def = config.findBuilding(b->type);
        if (!def) continue;
        SnapshotBuilding sb;
        sb.type_id = def->type_id;
        sb.level = b->level;
        sb.grid_x = b->grid_x;
        sb.grid_y = b->grid_y;
        snap.buildings.push_back(sb);
    }

    std::vector<const TroopState*> sortedTroops;
    sortedTroops.reserve(state.army.troops.size());
    for (const auto& t : state.army.troops) {
        if (t.state == "stationed") {
            sortedTroops.push_back(&t);
        }
    }
    std::sort(sortedTroops.begin(), sortedTroops.end(), [](const TroopState* a, const TroopState* b) {
        return entityOrderKey(a->id) < entityOrderKey(b->id);
    });
    for (const TroopState* t : sortedTroops) {
        const UnitDef* udef = config.findUnit(t->type);
        if (!udef) continue;
        const int32_t maxHp = std::max<int32_t>(1, config.scaledUnitHp(t->type, t->level));
        const int32_t curHp = (t->current_hp > 0) ? std::min(t->current_hp, maxHp) : maxHp;
        const int32_t hpBp = static_cast<int32_t>(std::clamp<int64_t>(
            div_rnd(static_cast<int64_t>(curHp) * 10000LL, maxHp), 1LL, 10000LL));
        snap.defenders.push_back(SnapshotDefender{udef->type_id, t->level, hpBp});
    }

    if (state.army.hero.state == "stationed") {
        const int32_t maxHp = std::max<int32_t>(1, config.scaledHeroHp(state.army.hero.level));
        const int32_t curHp = (state.army.hero.current_hp > 0) ? std::min(state.army.hero.current_hp, maxHp) : maxHp;
        const int32_t hpBp = static_cast<int32_t>(std::clamp<int64_t>(
            div_rnd(static_cast<int64_t>(curHp) * 10000LL, maxHp), 1LL, 10000LL));
        snap.has_hero = true;
        snap.hero = SnapshotHero{state.army.hero.level, hpBp};
    } else {
        snap.has_hero = false;
    }

    return snap;
}

std::string Snapshot::toJson(const BaseSnapshot& snap) {
    nlohmann::json bArr = nlohmann::json::array();
    for (const auto& b : snap.buildings) {
        bArr.push_back({b.type_id, b.level, b.grid_x, b.grid_y});
    }
    nlohmann::json dArr = nlohmann::json::array();
    for (const auto& d : snap.defenders) {
        dArr.push_back({d.type_id, d.level, d.hp_bp});
    }
    nlohmann::json heroVal = nullptr;
    if (snap.has_hero) {
        heroVal = nlohmann::json::array({snap.hero.level, snap.hero.hp_bp});
    }
    return nlohmann::json{
        {"player_id", snap.player_id},
        {"chief_name", snap.chief_name},
        {"village_name", snap.village_name},
        {"crest_id", snap.crest_id},
        {"th_level", snap.th_level},
        {"bds", snap.bds},
        {"buildings", bArr},
        {"defenders", dArr},
        {"hero", heroVal}
    }.dump();
}

bool Snapshot::fromJson(const std::string& jsonStr, BaseSnapshot& out, std::string* err) {
    if (jsonStr.empty() || jsonStr.size() > 65536u) {
        return setErr(err, "Snapshot JSON empty or exceeds 65536 bytes");
    }
    const nlohmann::json j = nlohmann::json::parse(jsonStr, nullptr, false);
    if (j.is_discarded() || !j.is_object()) {
        return setErr(err, "Invalid snapshot JSON object");
    }

    if (!j.contains("player_id") || !j["player_id"].is_string() ||
        !j.contains("chief_name") || !j["chief_name"].is_string() ||
        !j.contains("village_name") || !j["village_name"].is_string() ||
        !j.contains("crest_id") || !j["crest_id"].is_string() ||
        !j.contains("th_level") || !j.contains("bds") ||
        !j.contains("buildings") || !j["buildings"].is_array() ||
        !j.contains("defenders") || !j["defenders"].is_array()) {
        return setErr(err, "Missing required snapshot fields");
    }

    BaseSnapshot parsed;
    parsed.player_id = j["player_id"].get<std::string>();
    parsed.chief_name = j["chief_name"].get<std::string>();
    parsed.village_name = j["village_name"].get<std::string>();
    parsed.crest_id = j["crest_id"].get<std::string>();
    if (!isStrictInt32(j["th_level"], parsed.th_level) || !isStrictInt32(j["bds"], parsed.bds)) {
        return setErr(err, "Invalid integer th_level or bds");
    }

    for (const auto& item : j["buildings"]) {
        if (!item.is_array() || item.size() != 4) {
            return setErr(err, "Invalid building tuple");
        }
        SnapshotBuilding b;
        if (!isStrictInt32(item[0], b.type_id) ||
            !isStrictInt32(item[1], b.level) ||
            !isStrictInt32(item[2], b.grid_x) ||
            !isStrictInt32(item[3], b.grid_y)) {
            return setErr(err, "Non-integer building entry");
        }
        parsed.buildings.push_back(b);
    }

    for (const auto& item : j["defenders"]) {
        if (!item.is_array() || item.size() != 3) {
            return setErr(err, "Invalid defender tuple");
        }
        SnapshotDefender d;
        if (!isStrictInt32(item[0], d.type_id) ||
            !isStrictInt32(item[1], d.level) ||
            !isStrictInt32(item[2], d.hp_bp)) {
            return setErr(err, "Non-integer defender entry");
        }
        parsed.defenders.push_back(d);
    }

    if (j.contains("hero") && !j["hero"].is_null()) {
        if (!j["hero"].is_array() || j["hero"].size() != 2) {
            return setErr(err, "Invalid hero tuple");
        }
        parsed.has_hero = true;
        if (!isStrictInt32(j["hero"][0], parsed.hero.level) ||
            !isStrictInt32(j["hero"][1], parsed.hero.hp_bp)) {
            return setErr(err, "Non-integer hero entry");
        }
    } else {
        parsed.has_hero = false;
    }

    out = std::move(parsed);
    return true;
}

bool Snapshot::validate(const BaseSnapshot& snap, const GameConfig& config, std::string* err) {
    if (snap.player_id.empty() || snap.player_id.size() > 64u ||
        snap.chief_name.empty() || snap.chief_name.size() > 32u ||
        snap.village_name.empty() || snap.village_name.size() > 32u) {
        return setErr(err, "Invalid identity fields in snapshot");
    }
    if (!config.hasCrest(snap.crest_id) || snap.bds < 0) {
        return setErr(err, "Invalid crest_id or bds");
    }
    const int32_t maxTh = config.maxTownHallLevel();
    if (snap.th_level < 1 || snap.th_level > maxTh) {
        return setErr(err, "th_level out of range");
    }

    const size_t totalEntries = snap.buildings.size() + snap.defenders.size() + (snap.has_hero ? 1u : 0u);
    if (totalEntries > 400u) {
        return setErr(err, "Total snapshot entries exceed 400");
    }

    const TownHallLimit& lim = config.thLimit(snap.th_level);
    const int32_t mapW = config.constants().map_w;
    const int32_t mapH = config.constants().map_h;
    std::vector<uint8_t> occupied(static_cast<size_t>(mapW * mapH), 0u);
    std::map<std::string, int32_t> countsByType;

    for (const auto& b : snap.buildings) {
        const BuildingDef* def = config.findBuildingByTypeId(b.type_id);
        if (!def) {
            return setErr(err, "Unknown building type_id");
        }
        const int32_t count = ++countsByType[def->id];
        if (count > lim.capFor(def->id)) {
            return setErr(err, "Building count exceeds town_hall_limits");
        }

        if (def->id == "town_hall") {
            if (b.level != snap.th_level) {
                return setErr(err, "Town hall level mismatch");
            }
        } else if (!def->has_levels) {
            if (b.level != 1) {
                return setErr(err, "Unleveled building level must be 1");
            }
        } else if (def->id == "ancient_gold_mine") {
            if (b.level < 1 || b.level > lim.gold_mine_cap) {
                return setErr(err, "Ancient Gold Mine level exceeds TH cap");
            }
        } else {
            if (b.level < 1 || b.level > snap.th_level) {
                return setErr(err, "Building level exceeds th_level");
            }
        }

        if (b.grid_x < 0 || b.grid_y < 0 ||
            b.grid_x + def->width > mapW || b.grid_y + def->height > mapH) {
            return setErr(err, "Building footprint out of bounds");
        }

        if (def->id == "fishing_port") {
            if (!config.isFootprintInTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::Shore) ||
                !config.isAdjacentToTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::Water)) {
                return setErr(err, "Fishing port off shore/water");
            }
        } else if (def->id == "miner") {
            if (!config.isFootprintInTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::Grass) ||
                !config.isAdjacentToTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::Rock)) {
                return setErr(err, "Stone miner off grass/rock");
            }
        } else if (def->id == "ancient_gold_mine") {
            if (b.grid_x != config.starter().gold_mine_x || b.grid_y != config.starter().gold_mine_y ||
                !config.isFootprintInTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::GoldVein)) {
                return setErr(err, "Ancient Gold Mine off reserved gold vein");
            }
        } else {
            if (!config.isFootprintInTerrain(b.grid_x, b.grid_y, def->width, def->height, TerrainType::Grass)) {
                return setErr(err, "Building not on buildable grass");
            }
        }

        for (int32_t dy = 0; dy < def->height; ++dy) {
            for (int32_t dx = 0; dx < def->width; ++dx) {
                const size_t idx = static_cast<size_t>((b.grid_y + dy) * mapW + (b.grid_x + dx));
                if (occupied[idx] != 0u) {
                    return setErr(err, "Overlapping building footprints");
                }
                occupied[idx] = 1u;
            }
        }
    }

    if (countsByType["town_hall"] != 1) {
        return setErr(err, "Snapshot must contain exactly 1 Town Hall");
    }

    // Max-level Barracks housing capacity implied by th_level (SPEC §25.3)
    const int32_t barracksCap = lim.capFor("barracks");
    const int32_t maxBarracksHousingEach = config.constants().barracks_housing_base +
                                           config.constants().barracks_housing_per_level * (snap.th_level - 1);
    const int32_t maxAllowedHousing = barracksCap * maxBarracksHousingEach;
    int32_t housingUsed = 0;

    for (const auto& d : snap.defenders) {
        const UnitDef* udef = config.findUnitByTypeId(d.type_id);
        if (!udef) {
            return setErr(err, "Unknown defender unit type_id");
        }
        if (d.level < 1 || d.level > lim.max_unit_lv) {
            return setErr(err, "Defender unit level exceeds th_level + 2");
        }
        if (d.hp_bp < 1 || d.hp_bp > 10000) {
            return setErr(err, "Invalid defender hp_bp");
        }
        housingUsed += udef->housing;
        if (housingUsed > maxAllowedHousing) {
            return setErr(err, "Defenders exceed maximum housing for TH level");
        }
    }

    if (snap.has_hero) {
        if (snap.hero.level < 1 || snap.hero.level > lim.max_unit_lv ||
            snap.hero.hp_bp < 1 || snap.hero.hp_bp > 10000) {
            return setErr(err, "Invalid hero level or hp_bp");
        }
    }

    return true;
}

std::vector<uint8_t> Snapshot::gzipCompress(const std::string& raw) {
#ifdef __ANDROID__
    z_stream zs{};
    if (deflateInit2(&zs, Z_DEFAULT_COMPRESSION, Z_DEFLATED, 15 + 16, 8, Z_DEFAULT_STRATEGY) != Z_OK) {
        return {};
    }
    zs.next_in = reinterpret_cast<Bytef*>(const_cast<char*>(raw.data()));
    zs.avail_in = static_cast<uInt>(raw.size());

    std::vector<uint8_t> out;
    uint8_t buf[4096];
    int ret = Z_OK;
    do {
        zs.next_out = buf;
        zs.avail_out = sizeof(buf);
        ret = deflate(&zs, Z_FINISH);
        const size_t have = sizeof(buf) - zs.avail_out;
        if (have > 0) {
            out.insert(out.end(), buf, buf + have);
        }
    } while (ret == Z_OK);
    deflateEnd(&zs);
    if (ret != Z_STREAM_END) {
        return {};
    }
    return out;
#else
    // RFC 1952 GZIP wrapper over RFC 1951 uncompressed DEFLATE blocks (readable by Java GZIPInputStream & zlib)
    std::vector<uint8_t> out;
    out.reserve(raw.size() + 32u);
    const uint8_t hdr[10] = {0x1Fu, 0x8Bu, 0x08u, 0x00u, 0u, 0u, 0u, 0u, 0x00u, 0x03u};
    out.insert(out.end(), hdr, hdr + 10);

    size_t pos = 0;
    const size_t total = raw.size();
    do {
        const size_t chunk = std::min<size_t>(65535u, total - pos);
        const bool last = (pos + chunk == total);
        out.push_back(last ? 0x01u : 0x00u);
        const uint16_t len = static_cast<uint16_t>(chunk);
        const uint16_t nlen = static_cast<uint16_t>(~len);
        appendU16Le(out, len);
        appendU16Le(out, nlen);
        if (chunk > 0) {
            const uint8_t* ptr = reinterpret_cast<const uint8_t*>(raw.data() + pos);
            out.insert(out.end(), ptr, ptr + chunk);
        }
        pos += chunk;
    } while (pos < total);

    const uint32_t crc = crc32Ieee(reinterpret_cast<const uint8_t*>(raw.data()), raw.size());
    appendU32Le(out, crc);
    appendU32Le(out, static_cast<uint32_t>(raw.size() & 0xFFFFFFFFu));
    return out;
#endif
}

bool Snapshot::gzipDecompress(const std::vector<uint8_t>& gz, size_t maxRawBytes, std::string& out) {
    out.clear();
#ifdef __ANDROID__
    if (gz.empty()) return false;
    z_stream zs{};
    if (inflateInit2(&zs, 15 + 16) != Z_OK) {
        return false;
    }
    zs.next_in = const_cast<Bytef*>(gz.data());
    zs.avail_in = static_cast<uInt>(gz.size());

    uint8_t buf[4096];
    int ret = Z_OK;
    do {
        zs.next_out = buf;
        zs.avail_out = sizeof(buf);
        ret = inflate(&zs, Z_NO_FLUSH);
        if (ret != Z_OK && ret != Z_STREAM_END) {
            inflateEnd(&zs);
            out.clear();
            return false;
        }
        const size_t have = sizeof(buf) - zs.avail_out;
        if (out.size() + have > maxRawBytes) {
            inflateEnd(&zs);
            out.clear();
            return false;
        }
        out.append(reinterpret_cast<const char*>(buf), have);
    } while (ret != Z_STREAM_END);
    inflateEnd(&zs);
    return true;
#else
    if (gz.size() < 18u || gz[0] != 0x1Fu || gz[1] != 0x8Bu || gz[2] != 0x08u) {
        return false;
    }
    const uint8_t flg = gz[3];
    size_t pos = 10u;
    if (flg & 0x04u) {
        if (pos + 2u > gz.size()) return false;
        const uint16_t xlen = readU16Le(gz.data() + pos);
        pos += 2u + xlen;
    }
    if (flg & 0x08u) {
        while (pos < gz.size() && gz[pos] != 0u) ++pos;
        if (pos >= gz.size()) return false;
        ++pos;
    }
    if (flg & 0x10u) {
        while (pos < gz.size() && gz[pos] != 0u) ++pos;
        if (pos >= gz.size()) return false;
        ++pos;
    }
    if (flg & 0x02u) {
        pos += 2u;
    }
    if (pos + 8u > gz.size()) return false;

    const size_t deflateEndPos = gz.size() - 8u;
    bool bfinal = false;
    while (!bfinal) {
        if (pos + 5u > deflateEndPos) return false;
        const uint8_t hdr = gz[pos++];
        bfinal = (hdr & 0x01u) != 0u;
        const uint8_t btype = static_cast<uint8_t>((hdr >> 1u) & 0x03u);
        if (btype != 0u) {
            return false;
        }
        const uint16_t len = readU16Le(gz.data() + pos);
        const uint16_t nlen = readU16Le(gz.data() + pos + 2u);
        pos += 4u;
        if (static_cast<uint16_t>(len ^ nlen) != 0xFFFFu || pos + len > deflateEndPos) {
            return false;
        }
        if (out.size() + len > maxRawBytes) {
            out.clear();
            return false;
        }
        if (len > 0) {
            out.append(reinterpret_cast<const char*>(gz.data() + pos), len);
            pos += len;
        }
    }
    const uint32_t expectedCrc = readU32Le(gz.data() + deflateEndPos);
    const uint32_t expectedSize = readU32Le(gz.data() + deflateEndPos + 4u);
    const uint32_t actualCrc = crc32Ieee(reinterpret_cast<const uint8_t*>(out.data()), out.size());
    return actualCrc == expectedCrc &&
           expectedSize == static_cast<uint32_t>(out.size() & 0xFFFFFFFFu);
#endif
}

}  // namespace clashdev
