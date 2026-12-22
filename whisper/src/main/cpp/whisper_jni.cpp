#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "personalai_whisper", __VA_ARGS__)
#else
#include <cstdio>
#define LOGE(...) fprintf(stderr, __VA_ARGS__)
#endif

// JNI bridge between com.personalai.whisper.WhisperEngine (Kotlin) and whisper.cpp.

namespace {

struct Engine {
    whisper_context *ctx = nullptr;
    std::atomic<bool> aborted{false};
    /** What the previous chunk was in; people rarely switch every few seconds. */
    std::string last_language;
};

Engine *from_handle(jlong handle) { return reinterpret_cast<Engine *>(handle); }

std::string to_string(JNIEnv *env, jstring value) {
    if (value == nullptr) return "";
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

/**
 * Whether the audio Whisper last encoded is Hindi rather than English. Whisper's own detection
 * chooses among ~100 languages and often calls spoken Hindi "Urdu", which would come back in Urdu
 * script, so Urdu counts as Hindi here and everything else is ignored. Cheap: it asks the decoder
 * for the single language token and reuses the encoder's output, which is the slow part.
 */
bool sounds_hindi(whisper_context *ctx, int n_threads, bool fallback) {
    const whisper_token start = whisper_token_sot(ctx);
    if (whisper_decode(ctx, &start, 1, 0, n_threads) != 0) return fallback;
    const float *logits = whisper_get_logits(ctx);
    const auto score = [&](const char *language) { return logits[whisper_token_lang(ctx, whisper_lang_id(language))]; };
    return std::max(score("hi"), score("ur")) > score("en");
}

/** Like sounds_hindi, but encodes the start of the current spectrogram first. */
bool encode_and_check_hindi(whisper_context *ctx, int n_threads, bool fallback) {
    return whisper_encode(ctx, 0, n_threads) == 0 ? sounds_hindi(ctx, n_threads, fallback) : fallback;
}

bool transcribe(Engine *engine, const std::vector<float> &samples, const std::string &language,
                const std::string &hindi_prompt, int n_threads) {
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = n_threads;
    params.language = language.c_str();
    params.initial_prompt = language == "hi" && !hindi_prompt.empty() ? hindi_prompt.c_str() : nullptr;
    params.translate = false;
    // Each call is an independent chunk; carrying text over lets one mistake repeat forever.
    params.no_context = true;
    params.suppress_nst = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.abort_callback = [](void *data) { return static_cast<Engine *>(data)->aborted.load(); };
    params.abort_callback_user_data = engine;
    return whisper_full(engine->ctx, params, samples.data(), static_cast<int>(samples.size())) == 0 && !engine->aborted;
}

/**
 * Transcribes speech that may switch between Hindi and English. Assumes the language of the
 * previous chunk, then checks that assumption against what was heard and redoes the chunk only if
 * it was wrong. Detecting up front instead would run the encoder twice for every chunk.
 */
bool transcribe_hindi_or_english(Engine *engine, const std::vector<float> &samples, const std::string &hindi_prompt, int n_threads) {
    whisper_context *ctx = engine->ctx;
    if (engine->last_language.empty()) {
        if (whisper_pcm_to_mel(ctx, samples.data(), static_cast<int>(samples.size()), n_threads) != 0) return false;
        engine->last_language = encode_and_check_hindi(ctx, n_threads, false) ? "hi" : "en";
        return transcribe(engine, samples, engine->last_language, hindi_prompt, n_threads);
    }
    if (!transcribe(engine, samples, engine->last_language, hindi_prompt, n_threads)) return false;

    const bool assumed_hindi = engine->last_language == "hi";
    if (sounds_hindi(ctx, n_threads, assumed_hindi) == assumed_hindi) return true;
    // Whisper may have ended on a short leftover of the chunk, so look at its start before redoing it.
    if (encode_and_check_hindi(ctx, n_threads, assumed_hindi) == assumed_hindi) return true;
    engine->last_language = assumed_hindi ? "en" : "hi";
    return transcribe(engine, samples, engine->last_language, hindi_prompt, n_threads);
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_personalai_whisper_WhisperEngine_nativeLoad(JNIEnv *env, jobject, jstring jpath) {
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(to_string(env, jpath).c_str(), params);
    if (ctx == nullptr) return 0;
    auto *engine = new Engine();
    engine->ctx = ctx;
    return reinterpret_cast<jlong>(engine);
}

/**
 * Transcribes up to ~30 seconds of 16 kHz mono audio. An empty [jlanguage] means "decide
 * between Hindi and English". Returns UTF-8 bytes rather than a jstring because Whisper can
 * split a character across tokens and NewStringUTF aborts the process on invalid input.
 * Returns null on failure or abort.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_personalai_whisper_WhisperEngine_nativeTranscribe(
        JNIEnv *env, jobject, jlong handle, jfloatArray jsamples, jstring jlanguage, jstring jhindi_prompt, jint n_threads) {
    Engine *engine = from_handle(handle);
    engine->aborted = false;

    const jsize n_samples = env->GetArrayLength(jsamples);
    std::vector<float> samples(n_samples);
    env->GetFloatArrayRegion(jsamples, 0, n_samples, samples.data());

    const std::string language = to_string(env, jlanguage);
    const std::string hindi_prompt = to_string(env, jhindi_prompt);
    const bool ok = language.empty() ? transcribe_hindi_or_english(engine, samples, hindi_prompt, n_threads)
                                     : transcribe(engine, samples, language, hindi_prompt, n_threads);
    if (!ok) {
        LOGE("transcription failed or was aborted");
        return nullptr;
    }

    std::string text;
    const int n_segments = whisper_full_n_segments(engine->ctx);
    for (int i = 0; i < n_segments; i++) {
        text += whisper_full_get_segment_text(engine->ctx, i);
    }

    const auto size = static_cast<jsize>(text.size());
    jbyteArray result = env->NewByteArray(size);
    if (result == nullptr) return nullptr;
    env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte *>(text.data()));
    return result;
}

/** Safe to call from another thread while nativeTranscribe is running. */
JNIEXPORT void JNICALL
Java_com_personalai_whisper_WhisperEngine_nativeAbort(JNIEnv *, jobject, jlong handle) {
    from_handle(handle)->aborted = true;
}

JNIEXPORT void JNICALL
Java_com_personalai_whisper_WhisperEngine_nativeFree(JNIEnv *, jobject, jlong handle) {
    Engine *engine = from_handle(handle);
    whisper_free(engine->ctx);
    delete engine;
}

}  // extern "C"
