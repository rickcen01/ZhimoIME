// Copyright 2026 Zhimo contributors. SPDX-License-Identifier: Apache-2.0
#include <jni.h>
#include <algorithm>
#include <memory>
#include <string>
#include <vector>
#include "correction.h"

namespace {
std::string utf8(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars); env->ReleaseStringUTFChars(value, chars); return result;
}
jstring javaString(JNIEnv* env, const std::string& value) {
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(value.size()));
    if (!bytes) return nullptr;
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(value.size()), reinterpret_cast<const jbyte*>(value.data()));
    jclass cls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "([BLjava/lang/String;)V");
    jstring charset = env->NewStringUTF("UTF-8");
    auto result = static_cast<jstring>(env->NewObject(cls, ctor, bytes, charset));
    env->DeleteLocalRef(bytes); env->DeleteLocalRef(charset); env->DeleteLocalRef(cls); return result;
}
void fail(JNIEnv* env) {
    if (env->ExceptionCheck()) return;
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    env->ThrowNew(cls, "Local input engine unavailable"); env->DeleteLocalRef(cls);
}
std::vector<sime::TokenID> context(JNIEnv* env, jintArray value, sime::Sime* engine) {
    if (!value || !engine) return {};
    int length = env->GetArrayLength(value), n = std::min(length, std::min(8, engine->ContextSize()));
    if (n <= 0) return {};
    std::vector<jint> source(n); env->GetIntArrayRegion(value, length - n, n, source.data());
    std::vector<sime::TokenID> result;
    for (jint id : source) if (id >= 0) result.push_back(static_cast<sime::TokenID>(id));
    return result;
}
jobjectArray candidates(JNIEnv* env, const std::vector<sime::DecodeResult>& results,
                        const std::string& prefix = {}, bool prediction = false) {
    jclass cls = env->FindClass("dev/zhimo/ime/core/Candidate");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(Ljava/lang/String;Ljava/lang/String;ID[II)V");
    const auto count = static_cast<jsize>(std::min<std::size_t>(results.size(), 80));
    jobjectArray array = env->NewObjectArray(count, cls, nullptr);
    for (jsize i = 0; i < count && !env->ExceptionCheck(); ++i) {
        const auto& item = results[i];
        std::size_t consumed = item.cnt;
        if (!prefix.empty()) {
            const std::size_t head = std::min(prefix.size(), consumed);
            consumed -= std::count(prefix.begin(), prefix.begin() + head, '\'');
        }
        jstring text = javaString(env, item.text), pinyin = javaString(env, item.units);
        jintArray ids = env->NewIntArray(static_cast<jsize>(item.tokens.size()));
        std::vector<jint> tokens(item.tokens.begin(), item.tokens.end());
        if (!tokens.empty()) env->SetIntArrayRegion(ids, 0, static_cast<jsize>(tokens.size()), tokens.data());
        jobject object = env->NewObject(cls, ctor, text, pinyin, prediction ? 0 : static_cast<jint>(consumed),
                static_cast<jdouble>(item.score), ids, static_cast<jint>(item.repair_kind));
        env->SetObjectArrayElement(array, i, object);
        env->DeleteLocalRef(text); env->DeleteLocalRef(pinyin); env->DeleteLocalRef(ids); env->DeleteLocalRef(object);
    }
    env->DeleteLocalRef(cls); return array;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_zhimo_ime_NativeEngine_open(JNIEnv* env, jclass, jstring directory) {
    try {
        const auto dir = std::filesystem::path(utf8(env, directory));
        auto engine = std::make_unique<KeyboardEngine>(dir / "sime.dict", dir / "sime.cnt");
        if (!engine->Ready()) return 0;
        engine->SetUserSentenceEnabled(false);
        engine->prepareCorrections();
        return reinterpret_cast<jlong>(engine.release());
    } catch (...) { fail(env); return 0; }
}
extern "C" JNIEXPORT jboolean JNICALL
Java_dev_zhimo_ime_NativeEngine_gruReady(JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<sime::Sime*>(handle); return engine && engine->GruReady();
}
extern "C" JNIEXPORT void JNICALL
Java_dev_zhimo_ime_NativeEngine_close(JNIEnv*, jclass, jlong handle) { delete reinterpret_cast<KeyboardEngine*>(handle); }
extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_zhimo_ime_NativeEngine_correct(JNIEnv* env, jclass, jlong handle, jstring code,
                                       jboolean numeric, jstring prefix, jintArray previous) {
    try {
        auto* engine = reinterpret_cast<KeyboardEngine*>(handle);
        if (!engine) return candidates(env, {});
        return candidates(env, engine->corrections(utf8(env, code), numeric, utf8(env, prefix), context(env, previous, engine)));
    } catch (...) { fail(env); return nullptr; }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_zhimo_ime_NativeEngine_trim(JNIEnv*, jclass, jlong handle) {
    auto* engine = reinterpret_cast<sime::Sime*>(handle); if (engine) engine->ResetCaches();
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_zhimo_ime_NativeEngine_decode(JNIEnv* env, jclass, jlong handle, jstring code,
                                     jboolean t9, jstring locked, jintArray previous) {
    try {
        auto* engine = reinterpret_cast<sime::Sime*>(handle);
        auto input = utf8(env, code), prefix = utf8(env, locked);
        if (!engine || input.empty() || input.size() > 80 || prefix.size() > 160) return candidates(env, {});
        auto ctx = context(env, previous, engine);
        if (!t9) return candidates(env, engine->DecodeSentence(input, ctx, 9));
        std::string digits;
        for (char c : prefix) {
            if (c == '\'') continue;
            if (c < 'a' || c > 'z') return candidates(env, {});
            digits += "22233344455566677778889999"[c - 'a'];
        }
        if (!input.starts_with(digits)) return candidates(env, {});
        return candidates(env, engine->DecodeNumSentence(input.substr(digits.size()), prefix, ctx, 9), prefix);
    } catch (...) { fail(env); return nullptr; }
}
extern "C" JNIEXPORT jobjectArray JNICALL
Java_dev_zhimo_ime_NativeEngine_next(JNIEnv* env, jclass, jlong handle, jintArray previous) {
    try {
        auto* engine = reinterpret_cast<sime::Sime*>(handle);
        auto ctx = context(env, previous, engine);
        return candidates(env, engine && !ctx.empty() ? engine->NextTokens(ctx, 16, false) : std::vector<sime::DecodeResult>{}, {}, true);
    } catch (...) { fail(env); return nullptr; }
}
