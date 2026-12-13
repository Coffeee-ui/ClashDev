#include <clashdev/state.h>

namespace clashdev {

const char* errorCodeToString(ErrorCode code) {
    switch (code) {
        case ErrorCode::OK: return "OK";
        case ErrorCode::ERR_BAD_PARAMS: return "ERR_BAD_PARAMS";
        case ErrorCode::ERR_UNKNOWN_CMD: return "ERR_UNKNOWN_CMD";
        case ErrorCode::ERR_NOT_FOUND: return "ERR_NOT_FOUND";
        case ErrorCode::ERR_BAD_TERRAIN: return "ERR_BAD_TERRAIN";
        case ErrorCode::ERR_OVERLAP: return "ERR_OVERLAP";
        case ErrorCode::ERR_LIMIT: return "ERR_LIMIT";
        case ErrorCode::ERR_NEEDS_QUARRY: return "ERR_NEEDS_QUARRY";
        case ErrorCode::ERR_NEEDS_COAST: return "ERR_NEEDS_COAST";
        case ErrorCode::ERR_NOT_PLACEABLE: return "ERR_NOT_PLACEABLE";
        case ErrorCode::ERR_BUSY: return "ERR_BUSY";
        case ErrorCode::ERR_INSUFFICIENT_RESOURCES: return "ERR_INSUFFICIENT_RESOURCES";
        case ErrorCode::ERR_QUEUE_FULL: return "ERR_QUEUE_FULL";
        case ErrorCode::ERR_TH_REQUIRED: return "ERR_TH_REQUIRED";
        case ErrorCode::ERR_TH_BUSY: return "ERR_TH_BUSY";
        case ErrorCode::ERR_MAX_LEVEL: return "ERR_MAX_LEVEL";
        case ErrorCode::ERR_NO_FREE_BUILDER: return "ERR_NO_FREE_BUILDER";
        case ErrorCode::ERR_NO_SLOT: return "ERR_NO_SLOT";
        case ErrorCode::ERR_HOUSING_FULL: return "ERR_HOUSING_FULL";
        case ErrorCode::ERR_LOCKED: return "ERR_LOCKED";
        case ErrorCode::ERR_WRONG_STATE: return "ERR_WRONG_STATE";
        case ErrorCode::ERR_COOLDOWN: return "ERR_COOLDOWN";
        case ErrorCode::ERR_SNAPSHOT_INVALID: return "ERR_SNAPSHOT_INVALID";
        case ErrorCode::ERR_SAVE_TOO_NEW: return "ERR_SAVE_TOO_NEW";
        case ErrorCode::ERR_SAVE_CORRUPT: return "ERR_SAVE_CORRUPT";
        case ErrorCode::ERR_INTERNAL: return "ERR_INTERNAL";
    }
    return "ERR_INTERNAL";
}

int32_t errorCodeIndex(ErrorCode code) {
    return static_cast<int32_t>(code);
}

std::string GameState::allocateId(const std::string& prefix) {
    const uint32_t idNum = rng.next_entity_id++;
    return prefix + std::to_string(idNum);
}

Building* GameState::findBuilding(const std::string& id) {
    for (auto& b : buildings) {
        if (b.id == id) {
            return &b;
        }
    }
    return nullptr;
}

const Building* GameState::findBuilding(const std::string& id) const {
    for (const auto& b : buildings) {
        if (b.id == id) {
            return &b;
        }
    }
    return nullptr;
}

Builder* GameState::findBuilder(const std::string& id) {
    for (auto& b : builders) {
        if (b.id == id) {
            return &b;
        }
    }
    return nullptr;
}

const Builder* GameState::findBuilder(const std::string& id) const {
    for (const auto& b : builders) {
        if (b.id == id) {
            return &b;
        }
    }
    return nullptr;
}

Worker* GameState::findWorker(const std::string& id) {
    for (auto& w : workers) {
        if (w.id == id) {
            return &w;
        }
    }
    return nullptr;
}

const Worker* GameState::findWorker(const std::string& id) const {
    for (const auto& w : workers) {
        if (w.id == id) {
            return &w;
        }
    }
    return nullptr;
}

ActiveProject* GameState::findActiveProject(const std::string& projectId) {
    for (auto& p : active_projects) {
        if (p.project_id == projectId) {
            return &p;
        }
    }
    return nullptr;
}

const ActiveProject* GameState::findActiveProject(const std::string& projectId) const {
    for (const auto& p : active_projects) {
        if (p.project_id == projectId) {
            return &p;
        }
    }
    return nullptr;
}

uint64_t entityOrderKey(const std::string& id) {
    if (id == "chief") {
        return 0;
    }
    const size_t pos = id.find_last_of('_');
    if (pos != std::string::npos && pos + 1 < id.size()) {
        uint64_t val = 0;
        bool ok = true;
        for (size_t i = pos + 1; i < id.size(); ++i) {
            const char c = id[i];
            if (c < '0' || c > '9') {
                ok = false;
                break;
            }
            val = val * 10ULL + static_cast<uint64_t>(c - '0');
        }
        if (ok) {
            return val;
        }
    }
    return UINT64_MAX;
}

}  // namespace clashdev
