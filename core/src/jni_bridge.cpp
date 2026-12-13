#include <clashdev/config.h>
#include <clashdev/engine.h>
#include <clashdev/state.h>

#include <jni.h>
#include <nlohmann/json.hpp>
#include <cstdint>
#include <string>

namespace {

std::string jstringToUtf8(JNIEnv* env, jstring s) {
    if (!s) {
        return "";
    }
    const char* chars = env->GetStringUTFChars(s, nullptr);
    if (!chars) {
        return "";
    }
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

clashdev::Engine* fromHandle(jlong h) {
    if (h == 0) {
        return nullptr;
    }
    return reinterpret_cast<clashdev::Engine*>(static_cast<uintptr_t>(h));
}

jstring utf8ToJstring(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_dev_clashdev_game_engine_NativeEngine_create(JNIEnv* env,
                                                  jobject /*thiz*/,
                                                  jstring configJson,
                                                  jstring campaignJson) {
    try {
        const std::string cfgStr = jstringToUtf8(env, configJson);
        const std::string campStr = jstringToUtf8(env, campaignJson);
        clashdev::GameConfig cfg = clashdev::GameConfig::load(cfgStr, campStr);
        if (!cfg.isValid()) {
            return 0;
        }
        auto* engine = new clashdev::Engine(std::move(cfg));
        return static_cast<jlong>(reinterpret_cast<uintptr_t>(engine));
    } catch (...) {
        return 0;
    }
}

JNIEXPORT void JNICALL
Java_dev_clashdev_game_engine_NativeEngine_destroy(JNIEnv* /*env*/,
                                                   jobject /*thiz*/,
                                                   jlong h) {
    try {
        delete fromHandle(h);
    } catch (...) {
    }
}

JNIEXPORT jint JNICALL
Java_dev_clashdev_game_engine_NativeEngine_loadSave(JNIEnv* env,
                                                    jobject /*thiz*/,
                                                    jlong h,
                                                    jstring saveJson) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return clashdev::errorCodeIndex(clashdev::ErrorCode::ERR_INTERNAL);
        }
        return static_cast<jint>(engine->loadSave(jstringToUtf8(env, saveJson)));
    } catch (...) {
        return clashdev::errorCodeIndex(clashdev::ErrorCode::ERR_INTERNAL);
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_serializeSave(JNIEnv* env,
                                                         jobject /*thiz*/,
                                                         jlong h) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "");
        }
        return utf8ToJstring(env, engine->serializeSave());
    } catch (...) {
        return utf8ToJstring(env, "");
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_execute(JNIEnv* env,
                                                   jobject /*thiz*/,
                                                   jlong h,
                                                   jstring commandJson) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            const nlohmann::json err = {
                {"ok", false},
                {"code", clashdev::errorCodeToString(clashdev::ErrorCode::ERR_INTERNAL)},
                {"data", nlohmann::json::object()}
            };
            return utf8ToJstring(env, err.dump());
        }
        const clashdev::Engine::Result res = engine->execute(jstringToUtf8(env, commandJson));
        nlohmann::json data = nlohmann::json::parse(res.dataJson, nullptr, false);
        if (data.is_discarded()) {
            data = nlohmann::json::object();
        }
        const nlohmann::json reply = {
            {"ok", res.ok},
            {"code", res.code},
            {"data", data}
        };
        return utf8ToJstring(env, reply.dump());
    } catch (...) {
        const nlohmann::json err = {
            {"ok", false},
            {"code", clashdev::errorCodeToString(clashdev::ErrorCode::ERR_INTERNAL)},
            {"data", nlohmann::json::object()}
        };
        return utf8ToJstring(env, err.dump());
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_advance(JNIEnv* env,
                                                   jobject /*thiz*/,
                                                   jlong h,
                                                   jlong dtMs) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "[]");
        }
        return utf8ToJstring(env, engine->advance(static_cast<int64_t>(dtMs)));
    } catch (...) {
        return utf8ToJstring(env, "[]");
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_resolveOffline(JNIEnv* env,
                                                          jobject /*thiz*/,
                                                          jlong h,
                                                          jlong rawDeltaSec) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "{}");
        }
        return utf8ToJstring(env, engine->resolveOffline(static_cast<int64_t>(rawDeltaSec)));
    } catch (...) {
        return utf8ToJstring(env, "{}");
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_query(JNIEnv* env,
                                                 jobject /*thiz*/,
                                                 jlong h,
                                                 jstring name,
                                                 jstring argsJson) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "{}");
        }
        return utf8ToJstring(env, engine->query(jstringToUtf8(env, name), jstringToUtf8(env, argsJson)));
    } catch (...) {
        return utf8ToJstring(env, "{}");
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_battleStep(JNIEnv* env,
                                                      jobject /*thiz*/,
                                                      jlong h,
                                                      jint ticks) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "[]");
        }
        return utf8ToJstring(env, engine->battleStep(static_cast<int32_t>(ticks)));
    } catch (...) {
        return utf8ToJstring(env, "[]");
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_battleResult(JNIEnv* env,
                                                        jobject /*thiz*/,
                                                        jlong h) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "{}");
        }
        return utf8ToJstring(env, engine->battleResult());
    } catch (...) {
        return utf8ToJstring(env, "{}");
    }
}

JNIEXPORT jbyteArray JNICALL
Java_dev_clashdev_game_engine_NativeEngine_buildSnapshot(JNIEnv* env,
                                                         jobject /*thiz*/,
                                                         jlong h) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return env->NewByteArray(0);
        }
        const std::vector<uint8_t> gz = engine->buildSnapshot();
        jbyteArray out = env->NewByteArray(static_cast<jsize>(gz.size()));
        if (!out) {
            return env->NewByteArray(0);
        }
        if (!gz.empty()) {
            env->SetByteArrayRegion(out, 0, static_cast<jsize>(gz.size()),
                                    reinterpret_cast<const jbyte*>(gz.data()));
        }
        return out;
    } catch (...) {
        return env->NewByteArray(0);
    }
}

JNIEXPORT jboolean JNICALL
Java_dev_clashdev_game_engine_NativeEngine_verifyLanResult(JNIEnv* env,
                                                           jobject /*thiz*/,
                                                           jlong h,
                                                           jstring snapshotJson,
                                                           jstring resultJson) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return JNI_FALSE;
        }
        const std::string snapStr = jstringToUtf8(env, snapshotJson);
        const std::string resStr = jstringToUtf8(env, resultJson);
        return engine->verifyLanResult(snapStr, resStr) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jint JNICALL
Java_dev_clashdev_game_engine_NativeEngine_fillRenderBuffer(JNIEnv* env,
                                                            jobject /*thiz*/,
                                                            jlong h,
                                                            jobject buf) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine || !buf) {
            return 0;
        }
        void* addr = env->GetDirectBufferAddress(buf);
        const jlong cap = env->GetDirectBufferCapacity(buf);
        if (!addr || cap <= 0) {
            return 0;
        }
        clashdev::RenderBuffer rb;
        rb.data = static_cast<uint8_t*>(addr);
        rb.capacity = static_cast<size_t>(cap);
        engine->fillRender(rb);
        return static_cast<jint>(rb.entity_count);
    } catch (...) {
        return 0;
    }
}

JNIEXPORT jstring JNICALL
Java_dev_clashdev_game_engine_NativeEngine_configHash(JNIEnv* env,
                                                      jobject /*thiz*/,
                                                      jlong h) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return utf8ToJstring(env, "");
        }
        return utf8ToJstring(env, engine->configHash());
    } catch (...) {
        return utf8ToJstring(env, "");
    }
}

JNIEXPORT jlong JNICALL
Java_dev_clashdev_game_engine_NativeEngine_stateHash(JNIEnv* /*env*/,
                                                     jobject /*thiz*/,
                                                     jlong h) {
    try {
        clashdev::Engine* engine = fromHandle(h);
        if (!engine) {
            return 0;
        }
        return static_cast<jlong>(engine->stateHash());
    } catch (...) {
        return 0;
    }
}

JNIEXPORT jint JNICALL
Java_dev_clashdev_game_engine_NativeEngine_engineVersion(JNIEnv* /*env*/,
                                                         jobject /*thiz*/) {
    return static_cast<jint>(clashdev::Engine::engineVersion());
}

}  // extern "C"
