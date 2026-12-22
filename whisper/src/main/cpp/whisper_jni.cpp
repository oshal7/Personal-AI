#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstring>
#include <map>
#include <sstream>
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
 * Which of [candidates] the audio Whisper last encoded is in. Whisper itself chooses among ~100
 * languages and mistakes short or accented speech for ones the user doesn't speak, so only theirs
 * are compared. Spoken Hindi often scores as Urdu, which is nearly the same language in another
 * script, so that counts as Hindi. Cheap: it asks the decoder for the single language token and
 * reuses the encoder's output, which is the slow part.
 */
std::string best_language(whisper_context *ctx, const std::vector<std::string> &candidates, int n_threads, const std::string &fallback) {
    const whisper_token start = whisper_token_sot(ctx);
    if (whisper_decode(ctx, &start, 1, 0, n_threads) != 0) return fallback;
    const float *logits = whisper_get_logits(ctx);
    const auto score = [&](const char *language) {
        const int id = whisper_lang_id(language);
        return id < 0 ? -INFINITY : logits[whisper_token_lang(ctx, id)];
    };
    std::string best = fallback;
    float best_score = -INFINITY;
    for (const auto &language : candidates) {
        float current = score(language.c_str());
        if (language == "hi") current = std::max(current, score("ur"));
        if (current > best_score) {
            best_score = current;
            best = language;
        }
    }
    return best;
}

/** Hears which language it is while a chunk is being transcribed in [assumed]. */
struct LanguageCheck {
    const std::vector<std::string> &candidates;
    std::string assumed;
    int n_threads;
    int n_windows = 0;
    std::string heard;

    void listen(whisper_context *ctx) {
        if (heard.empty()) heard = best_language(ctx, candidates, n_threads, assumed);
    }
};

bool transcribe(Engine *engine, const std::vector<float> &samples, const std::string &language,
                const std::string &hindi_prompt, int n_threads, LanguageCheck *check = nullptr) {
    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = n_threads;
    params.language = language.c_str();
    params.initial_prompt = language == "hi" && !hindi_prompt.empty() ? hindi_prompt.c_str() : nullptr;
    params.translate = false;
    if (check) {
        // Whisper retries a poor result up to five times, which is wasted time in the wrong language.
        params.temperature_inc = 0.0f;
        // Called before Whisper encodes each window. The first is the one to judge by, as the last may
        // be a short leftover, so listen just before its encoding is replaced.
        params.encoder_begin_callback = [](whisper_context *ctx, whisper_state *, void *data) {
            auto *language = static_cast<LanguageCheck *>(data);
            if (language->n_windows++ == 0) return true;
            language->listen(ctx);
            return language->heard == language->assumed;
        };
        params.encoder_begin_callback_user_data = check;
    }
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

/** Whether Whisper would have retried its last result: it was unsure of the words, or kept repeating itself. */
bool is_poor(whisper_context *ctx) {
    std::vector<whisper_token> tokens;
    double log_probability = 0;
    for (int i = 0; i < whisper_full_n_segments(ctx); i++) {
        for (int j = 0; j < whisper_full_n_tokens(ctx, i); j++) {
            tokens.push_back(whisper_full_get_token_id(ctx, i, j));
            log_probability += std::log(std::max(whisper_full_get_token_p(ctx, i, j), 1e-6f));
        }
    }
    if (tokens.empty()) return false;
    const whisper_full_params defaults = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    if (log_probability / tokens.size() < defaults.logprob_thold) return true;

    const size_t window = 32;
    if (tokens.size() <= window) return false;
    std::map<whisper_token, int> counts;
    for (size_t i = tokens.size() - window; i < tokens.size(); i++) counts[tokens[i]]++;
    double entropy = 0;
    for (const auto &[token, count] : counts) {
        const double p = static_cast<double>(count) / window;
        entropy -= p * std::log(p);
    }
    return entropy < defaults.entropy_thold;
}

/**
 * Transcribes speech that may switch between [candidates]. Assumes the language of the previous
 * chunk, then checks that assumption against what was heard and redoes the chunk only if it was
 * wrong. Detecting up front instead would run the encoder twice for every chunk.
 */
bool transcribe_any_of(Engine *engine, const std::vector<float> &samples, const std::vector<std::string> &candidates,
                       const std::string &hindi_prompt, int n_threads) {
    whisper_context *ctx = engine->ctx;
    const std::string assumed = engine->last_language;
    if (std::find(candidates.begin(), candidates.end(), assumed) == candidates.end()) {
        if (whisper_pcm_to_mel(ctx, samples.data(), static_cast<int>(samples.size()), n_threads) != 0) return false;
        if (whisper_encode(ctx, 0, n_threads) != 0) return false;
        engine->last_language = best_language(ctx, candidates, n_threads, candidates.front());
        return transcribe(engine, samples, engine->last_language, hindi_prompt, n_threads);
    }

    LanguageCheck check{candidates, assumed, n_threads};
    const bool ok = transcribe(engine, samples, assumed, hindi_prompt, n_threads, &check);
    if (engine->aborted) return false;
    if (ok) check.listen(ctx);
    if (check.heard.empty()) return false;
    if (check.heard == assumed && ok && !is_poor(ctx)) return true;
    engine->last_language = check.heard;
    return transcribe(engine, samples, check.heard, hindi_prompt, n_threads);
}

std::vector<std::string> split(const std::string &text, char separator) {
    std::vector<std::string> parts;
    std::stringstream stream(text);
    for (std::string part; std::getline(stream, part, separator);) {
        if (!part.empty()) parts.push_back(part);
    }
    return parts;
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
 * Transcribes up to ~30 seconds of 16 kHz mono audio. [jlanguages] holds Whisper language codes
 * separated by commas; with more than one, the language is decided from the audio. Returns UTF-8 bytes rather than a jstring because Whisper can
 * split a character across tokens and NewStringUTF aborts the process on invalid input.
 * Returns null on failure or abort.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_personalai_whisper_WhisperEngine_nativeTranscribe(
        JNIEnv *env, jobject, jlong handle, jfloatArray jsamples, jstring jlanguages, jstring jhindi_prompt, jint n_threads) {
    Engine *engine = from_handle(handle);
    engine->aborted = false;

    const jsize n_samples = env->GetArrayLength(jsamples);
    std::vector<float> samples(n_samples);
    env->GetFloatArrayRegion(jsamples, 0, n_samples, samples.data());

    const std::vector<std::string> languages = split(to_string(env, jlanguages), ',');
    if (languages.empty()) return nullptr;
    const std::string hindi_prompt = to_string(env, jhindi_prompt);
    const bool ok = languages.size() == 1 ? transcribe(engine, samples, languages.front(), hindi_prompt, n_threads)
                                          : transcribe_any_of(engine, samples, languages, hindi_prompt, n_threads);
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
