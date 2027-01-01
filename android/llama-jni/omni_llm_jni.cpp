#include "llama_engine.h"
#include <jni.h>
#include <string>
#include <vector>

static void throw_io_exception(JNIEnv * env, const std::string & message) {
    jclass cls = env->FindClass("java/io/IOException");
    if (cls) env->ThrowNew(cls, message.c_str());
}

// JNI 的 GetStringUTFChars/NewStringUTF 使用 Modified UTF-8（增补字符为 CESU-8），
// 而 llama.cpp 词表与 JSON 解析需要标准 UTF-8；这里显式做 UTF-16 <-> UTF-8 转换，
// 保证评论/输出里的 emoji 等 4 字节字符不会乱码或被 CheckJNI 拒绝。
static std::string jstring_to_string(JNIEnv * env, jstring value) {
    if (!value) return "";
    jsize len = env->GetStringLength(value);
    if (len <= 0) return "";
    const jchar * chars = env->GetStringChars(value, nullptr);
    if (!chars) return "";
    std::string out;
    out.reserve(static_cast<size_t>(len) * 3);
    for (jsize i = 0; i < len; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            } else {
                cp = 0xFFFD;
            }
        } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
            cp = 0xFFFD;
        }
        if (cp <= 0x7F) {
            out.push_back(static_cast<char>(cp));
        } else if (cp <= 0x7FF) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

static jstring string_to_jstring(JNIEnv * env, const std::string & value) {
    std::vector<jchar> units;
    units.reserve(value.size());
    size_t i = 0;
    const size_t n = value.size();
    while (i < n) {
        uint32_t cp = 0;
        unsigned char c = static_cast<unsigned char>(value[i]);
        if (c < 0x80) {
            cp = c; i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n) {
            cp = ((c & 0x1F) << 6) | (static_cast<unsigned char>(value[i + 1]) & 0x3F);
            i += 2;
            if (cp < 0x80) cp = 0xFFFD;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n) {
            cp = ((c & 0x0F) << 12) | ((static_cast<unsigned char>(value[i + 1]) & 0x3F) << 6)
                 | (static_cast<unsigned char>(value[i + 2]) & 0x3F);
            i += 3;
            if (cp < 0x800) cp = 0xFFFD;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n) {
            cp = ((c & 0x07) << 18) | ((static_cast<unsigned char>(value[i + 1]) & 0x3F) << 12)
                 | ((static_cast<unsigned char>(value[i + 2]) & 0x3F) << 6)
                 | (static_cast<unsigned char>(value[i + 3]) & 0x3F);
            i += 4;
            if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
        } else {
            cp = 0xFFFD; i += 1;
        }
        if (cp <= 0xFFFF) {
            units.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            units.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            units.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(units.empty() ? nullptr : units.data(), static_cast<jsize>(units.size()));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_douyin_extractor_LlamaBridge_nativeInit(JNIEnv *, jclass) {
    omni_llama_backend_init();
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_douyin_extractor_LlamaBridge_nativeLoad(JNIEnv * env, jclass, jstring modelPath, jint nCtx, jint nThreads) {
    std::string path = jstring_to_string(env, modelPath);
    std::string error;
    OmniLlamaSession * session = omni_llama_load(path.c_str(), nCtx, nThreads, &error);
    if (!session) {
        throw_io_exception(env, error.empty() ? "模型加载失败" : error);
        return 0;
    }
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_douyin_extractor_LlamaBridge_nativeGenerate(JNIEnv * env, jclass, jlong handle,
                                                      jstring prompt, jint maxTokens,
                                                      jfloat temperature, jint topK, jfloat topP,
                                                      jfloat minP, jfloat repeatPenalty, jint seed,
                                                      jstring grammar) {
    auto * session = reinterpret_cast<OmniLlamaSession *>(handle);
    if (!session) {
        throw_io_exception(env, "本地模型尚未加载");
        return nullptr;
    }
    std::string promptStr = jstring_to_string(env, prompt);
    std::string grammarStr = jstring_to_string(env, grammar);
    std::string error;
    std::string out = omni_llama_generate(session, promptStr, maxTokens, temperature,
                                           topK, topP, minP, repeatPenalty, seed, grammarStr, &error);
    if (!error.empty()) {
        throw_io_exception(env, error);
        return nullptr;
    }
    return string_to_jstring(env, out);
}

extern "C" JNIEXPORT void JNICALL
Java_com_douyin_extractor_LlamaBridge_nativeFree(JNIEnv *, jclass, jlong handle) {
    omni_llama_free(reinterpret_cast<OmniLlamaSession *>(handle));
}
