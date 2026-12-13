#pragma once

#include <cstdint>
#include <limits>
#include <string>

#include <nlohmann/json.hpp>

namespace clashdev::json_util {

inline bool tryGetInt64(const nlohmann::json& j, int64_t& out) {
    if (j.is_number_integer()) {
        if (j.is_number_unsigned()) {
            const uint64_t u = j.get<uint64_t>();
            if (u > static_cast<uint64_t>(std::numeric_limits<int64_t>::max())) return false;
            out = static_cast<int64_t>(u);
            return true;
        }
        out = j.get<int64_t>();
        return true;
    }
    return false;
}

inline bool tryGetInt32(const nlohmann::json& j, int32_t& out) {
    int64_t v = 0;
    if (!tryGetInt64(j, v)) return false;
    if (v < std::numeric_limits<int32_t>::min() || v > std::numeric_limits<int32_t>::max()) {
        return false;
    }
    out = static_cast<int32_t>(v);
    return true;
}

inline bool tryGetUint32(const nlohmann::json& j, uint32_t& out) {
    if (!j.is_number_integer()) return false;
    if (j.is_number_unsigned()) {
        const uint64_t u = j.get<uint64_t>();
        if (u > std::numeric_limits<uint32_t>::max()) return false;
        out = static_cast<uint32_t>(u);
        return true;
    }
    const int64_t v = j.get<int64_t>();
    if (v < 0 || v > static_cast<int64_t>(std::numeric_limits<uint32_t>::max())) return false;
    out = static_cast<uint32_t>(v);
    return true;
}

inline bool tryGetBool(const nlohmann::json& j, bool& out) {
    if (!j.is_boolean()) return false;
    out = j.get<bool>();
    return true;
}

inline bool tryGetString(const nlohmann::json& j, std::string& out) {
    if (!j.is_string()) return false;
    out = j.get<std::string>();
    return true;
}

inline bool readOptInt32(const nlohmann::json& obj, const char* key, int32_t& out, int32_t defVal) {
    if (!obj.is_object()) return false;
    auto it = obj.find(key);
    if (it == obj.end() || it->is_null()) {
        out = defVal;
        return true;
    }
    return tryGetInt32(*it, out);
}

inline bool readOptInt64(const nlohmann::json& obj, const char* key, int64_t& out, int64_t defVal) {
    if (!obj.is_object()) return false;
    auto it = obj.find(key);
    if (it == obj.end() || it->is_null()) {
        out = defVal;
        return true;
    }
    return tryGetInt64(*it, out);
}

inline bool readOptUint32(const nlohmann::json& obj, const char* key, uint32_t& out, uint32_t defVal) {
    if (!obj.is_object()) return false;
    auto it = obj.find(key);
    if (it == obj.end() || it->is_null()) {
        out = defVal;
        return true;
    }
    return tryGetUint32(*it, out);
}

inline bool readOptBool(const nlohmann::json& obj, const char* key, bool& out, bool defVal) {
    if (!obj.is_object()) return false;
    auto it = obj.find(key);
    if (it == obj.end() || it->is_null()) {
        out = defVal;
        return true;
    }
    return tryGetBool(*it, out);
}

inline bool readOptString(const nlohmann::json& obj, const char* key, std::string& out, const std::string& defVal) {
    if (!obj.is_object()) return false;
    auto it = obj.find(key);
    if (it == obj.end() || it->is_null()) {
        out = defVal;
        return true;
    }
    return tryGetString(*it, out);
}

} // namespace clashdev::json_util
