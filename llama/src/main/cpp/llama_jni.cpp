#include <jni.h>
#include <cstdio>
#include <string>
#include <sstream>
#include <unistd.h>
#include <sampling.h>

#include "logging.h"
#include "chat.h"
#include "common.h"
#include "llama.h"
#include "mtmd.h"
#include "mtmd-helper.h"

// JNI bridge between com.personalai.llama.internal.LlamaEngineImpl (Kotlin) and llama.cpp.
// Adapted from llama.cpp's own examples/llama.android reference implementation
// (lib/src/main/cpp/ai_chat.cpp), trimmed to this app's v1 needs: load a single
// GGUF model, run one chat session at a time, stream generated tokens back to Kotlin.

constexpr int   N_THREADS_MIN        = 2;
constexpr int   N_THREADS_MAX        = 4;
constexpr int   N_THREADS_HEADROOM   = 2;

constexpr int   DEFAULT_CONTEXT_SIZE = 8192;
constexpr int   OVERFLOW_HEADROOM    = 4;
constexpr int   BATCH_SIZE           = 512;

static llama_model               *g_model;
static llama_context             *g_context;
static llama_batch                g_batch;
static common_chat_templates_ptr  g_chat_templates;
static common_sampler            *g_sampler;
static mtmd_context              *g_vision;
static int                        g_n_threads;

extern "C"
JNIEXPORT void JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_init(JNIEnv *env, jobject /*unused*/, jstring jnative_lib_dir) {
    llama_log_set(personalai_android_log_callback, nullptr);
    mtmd_helper_log_set(personalai_android_log_callback, nullptr);
    // Picks the build of the CPU code that suits this phone's processor.
    const auto *native_lib_dir = env->GetStringUTFChars(jnative_lib_dir, nullptr);
    ggml_backend_load_all_from_path(native_lib_dir);
    env->ReleaseStringUTFChars(jnative_lib_dir, native_lib_dir);
    llama_backend_init();
    LOGi("llama backend initialized");
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_load(JNIEnv *env, jobject, jstring jmodel_path) {
    llama_model_params model_params = llama_model_default_params();

    const auto *model_path = env->GetStringUTFChars(jmodel_path, nullptr);
    LOGd("%s: loading model from %s", __func__, model_path);
    auto *model = llama_model_load_from_file(model_path, model_params);
    env->ReleaseStringUTFChars(jmodel_path, model_path);

    if (!model) {
        return 1;
    }
    g_model = model;
    return 0;
}

/**
 * Loads a model from a file descriptor, e.g. one another app shares through a ContentProvider
 * (so models downloaded by one app are used by the others without a copy). Takes ownership of
 * [fd]; the FILE stays open while the model is loaded and is closed in unload().
 */
static FILE *g_model_file = nullptr;

extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_loadFd(JNIEnv * /*env*/, jobject, jint fd) {
    FILE *file = fdopen(fd, "rb");
    if (!file) {
        close(fd);
        LOGe("%s: fdopen failed", __func__);
        return 1;
    }
    llama_model_params model_params = llama_model_default_params();
    fseek(file, 0, SEEK_SET);
    auto *model = llama_model_load_from_file_ptr(file, model_params);
    if (!model) {
        // Mapping another app's file can be refused; reading it into memory still works.
        LOGw("%s: load with mmap failed, retrying without", __func__);
        model_params.use_mmap = false;
        fseek(file, 0, SEEK_SET);
        model = llama_model_load_from_file_ptr(file, model_params);
    }
    if (!model) {
        fclose(file);
        return 1;
    }
    g_model = model;
    g_model_file = file;
    return 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_prepare(JNIEnv * /*env*/, jobject /*unused*/) {
    if (!g_model) {
        LOGe("%s: model not loaded", __func__);
        return 1;
    }

    g_n_threads = std::max(N_THREADS_MIN, std::min(N_THREADS_MAX,
                                    (int) sysconf(_SC_NPROCESSORS_ONLN) - N_THREADS_HEADROOM));
    LOGi("%s: using %d threads", __func__, g_n_threads);

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = DEFAULT_CONTEXT_SIZE;
    ctx_params.n_batch = BATCH_SIZE;
    ctx_params.n_ubatch = BATCH_SIZE;
    ctx_params.n_threads = g_n_threads;
    ctx_params.n_threads_batch = g_n_threads;

    g_context = llama_init_from_model(g_model, ctx_params);
    if (!g_context) {
        LOGe("%s: llama_init_from_model() returned null", __func__);
        return 2;
    }

    g_batch = llama_batch_init(BATCH_SIZE, 0, 1);
    g_chat_templates = common_chat_templates_init(g_model, "");

    return 0;
}

/** Loads the part of the model that understands images. Done on the first image, as it takes extra memory. */
extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_loadProjector(JNIEnv *env, jobject /*unused*/, jstring jpath) {
    if (g_vision) return 0;
    mtmd_context_params params = mtmd_context_params_default();
    params.use_gpu = false;
    params.n_threads = g_n_threads;
    params.print_timings = false;
    params.warmup = false;
    const auto *path = env->GetStringUTFChars(jpath, nullptr);
    g_vision = mtmd_init_from_file(path, g_model, params);
    env->ReleaseStringUTFChars(jpath, path);
    return g_vision && mtmd_support_vision(g_vision) ? 0 : 1;
}

/**
 * Chat state: position tracking + accumulated chat history for prompt formatting.
 */
constexpr const char *ROLE_SYSTEM    = "system";
constexpr const char *ROLE_USER      = "user";
constexpr const char *ROLE_ASSISTANT = "assistant";

static std::vector<common_chat_msg> g_chat_msgs;
static llama_pos g_system_prompt_position;
static llama_pos g_current_position;
static llama_pos g_stop_generation_position;
static std::string g_cached_token_chars;
static std::ostringstream g_assistant_stream;

static void reset_chat_state(bool clear_kv_cache) {
    g_chat_msgs.clear();
    g_system_prompt_position = 0;
    g_current_position = 0;
    g_stop_generation_position = 0;
    g_cached_token_chars.clear();
    g_assistant_stream.str("");
    if (clear_kv_cache && g_context) {
        llama_memory_clear(llama_get_memory(g_context), false);
    }
}

/** Makes room for [n_needed] more tokens by forgetting the oldest part of the conversation. False if that's impossible. */
static bool ensure_space(int n_needed) {
    const int limit = DEFAULT_CONTEXT_SIZE - OVERFLOW_HEADROOM;
    if (g_current_position + n_needed <= limit) return true;
    auto *memory = llama_get_memory(g_context);
    const int n_discardable = g_current_position - g_system_prompt_position;
    const int n_discard = std::max(g_current_position + n_needed - limit, n_discardable / 2);
    if (n_discard > n_discardable || !llama_memory_can_shift(memory)) return false;
    LOGi("%s: discarding %d tokens", __func__, n_discard);
    llama_memory_seq_rm(memory, 0, g_system_prompt_position, g_system_prompt_position + n_discard);
    llama_memory_seq_add(memory, 0, g_system_prompt_position + n_discard, g_current_position, -n_discard);
    g_current_position -= n_discard;
    return true;
}

/** The whole of [messages] written the way the model expects. Models that can "think" first are told not to: it takes a phone minutes. */
static std::string format_chat(const std::vector<common_chat_msg> &messages, bool add_generation_prompt) {
    common_chat_templates_inputs inputs;
    inputs.use_jinja = true;
    inputs.enable_thinking = false;
    inputs.add_generation_prompt = add_generation_prompt;
    inputs.messages = messages;
    return common_chat_templates_apply(g_chat_templates.get(), inputs).prompt;
}

/** Adds a message to the conversation and returns only the text it adds to the prompt. */
static std::string chat_add_and_format(const std::string &role, const std::string &content) {
    std::string before = g_chat_msgs.empty() ? "" : format_chat(g_chat_msgs, false);
    common_chat_msg message;
    message.role = role;
    message.content = content;
    g_chat_msgs.push_back(message);
    const std::string after = format_chat(g_chat_msgs, role == ROLE_USER);
    // The line break that follows an end marker isn't generated by the model, so it belongs to the next message.
    if (!before.empty() && before.back() == '\n') before.pop_back();
    size_t common = 0;
    while (common < before.size() && common < after.size() && before[common] == after[common]) common++;
    return after.substr(common);
}

/** Feeds [tokens] to the model and moves the position along. */
static int decode_tokens(const llama_tokens &tokens, bool compute_last_logit) {
    const int n_tokens = (int) tokens.size();
    for (int i = 0; i < n_tokens; i += BATCH_SIZE) {
        const int n_batch = std::min(n_tokens - i, BATCH_SIZE);
        common_batch_clear(g_batch);
        for (int j = 0; j < n_batch; j++) {
            common_batch_add(g_batch, tokens[i + j], g_current_position + j, {0}, compute_last_logit && i + j == n_tokens - 1);
        }
        if (llama_decode(g_context, g_batch) != 0) {
            LOGe("%s: llama_decode() failed", __func__);
            return 1;
        }
        g_current_position += n_batch;
    }
    return 0;
}

/** Feeds a prompt that contains an image, given as a path to a JPEG or PNG file. */
static int decode_with_image(const std::string &prompt, const std::string &image_path) {
    mtmd::bitmap bitmap(mtmd_helper_bitmap_init_from_file(g_vision, image_path.c_str(), false).bitmap);
    if (!bitmap.ptr) {
        LOGe("%s: couldn't read the image", __func__);
        return 1;
    }
    const mtmd_input_text text = {prompt.c_str(), /* add_special */ false, /* parse_special */ true};
    mtmd::input_chunks chunks(mtmd_input_chunks_init());
    const mtmd_bitmap *bitmaps[] = {bitmap.ptr.get()};
    if (mtmd_tokenize(g_vision, chunks.ptr.get(), &text, bitmaps, 1) != 0) {
        LOGe("%s: couldn't prepare the image", __func__);
        return 2;
    }
    if (!ensure_space((int) mtmd_helper_get_n_pos(chunks.ptr.get()))) return 3;
    llama_pos new_position = g_current_position;
    if (mtmd_helper_eval_chunks(g_vision, g_context, chunks.ptr.get(), g_current_position, 0, BATCH_SIZE, true, &new_position) != 0) {
        LOGe("%s: couldn't process the image", __func__);
        return 4;
    }
    g_current_position = new_position;
    return 0;
}

/** A reply that was stopped or reached its length limit has no end marker yet; without one the model would think it's still talking. */
static void close_unfinished_reply() {
    if (g_chat_msgs.empty() || g_chat_msgs.back().role != ROLE_USER) return;
    chat_add_and_format(ROLE_ASSISTANT, g_assistant_stream.str());
    llama_token end = llama_vocab_eot(llama_model_get_vocab(g_model));
    if (end == LLAMA_TOKEN_NULL) end = llama_vocab_eos(llama_model_get_vocab(g_model));
    if (end != LLAMA_TOKEN_NULL && ensure_space(1)) decode_tokens({end}, false);
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_processSystemPrompt(
        JNIEnv *env, jobject /*unused*/, jstring jsystem_prompt) {
    reset_chat_state(true);

    const auto *system_prompt = env->GetStringUTFChars(jsystem_prompt, nullptr);
    std::string formatted(system_prompt);
    env->ReleaseStringUTFChars(jsystem_prompt, system_prompt);

    const bool has_template = common_chat_templates_was_explicit(g_chat_templates.get());
    if (has_template) {
        formatted = chat_add_and_format(ROLE_SYSTEM, formatted);
    }

    const auto tokens = common_tokenize(g_context, formatted, has_template, has_template);
    const int max_size = DEFAULT_CONTEXT_SIZE - OVERFLOW_HEADROOM;
    if ((int) tokens.size() > max_size) {
        LOGe("%s: system prompt too long: %d tokens", __func__, (int) tokens.size());
        return 1;
    }

    if (decode_tokens(tokens, false)) {
        return 2;
    }

    g_system_prompt_position = g_current_position;
    return 0;
}

/** [jimage_path] is null for a text message; otherwise loadVision() must have succeeded first. */
extern "C"
JNIEXPORT jint JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_processUserPrompt(
        JNIEnv *env, jobject /*unused*/, jstring juser_prompt, jstring jimage_path, jint n_predict, jfloat temperature) {
    close_unfinished_reply();
    g_stop_generation_position = 0;
    g_cached_token_chars.clear();
    g_assistant_stream.str("");

    common_params_sampling sparams;
    sparams.temp = temperature;
    if (g_sampler) common_sampler_free(g_sampler);
    g_sampler = common_sampler_init(g_model, sparams);

    const auto *user_prompt = env->GetStringUTFChars(juser_prompt, nullptr);
    std::string formatted(user_prompt);
    env->ReleaseStringUTFChars(juser_prompt, user_prompt);
    if (jimage_path) formatted = std::string(mtmd_default_marker()) + "\n" + formatted;

    const bool has_template = common_chat_templates_was_explicit(g_chat_templates.get());
    if (has_template) {
        formatted = chat_add_and_format(ROLE_USER, formatted);
    }

    int result;
    if (jimage_path) {
        const auto *image_path = env->GetStringUTFChars(jimage_path, nullptr);
        result = g_vision ? decode_with_image(formatted, image_path) : 5;
        env->ReleaseStringUTFChars(jimage_path, image_path);
    } else {
        auto tokens = common_tokenize(g_context, formatted, false, has_template);
        result = ensure_space((int) tokens.size()) ? decode_tokens(tokens, true) : 3;
    }
    if (result != 0) {
        if (has_template) g_chat_msgs.pop_back();
        return result;
    }

    g_stop_generation_position = g_current_position + n_predict;
    return 0;
}

static bool is_valid_utf8(const char *s) {
    const auto *bytes = (const unsigned char *) s;
    while (*bytes) {
        int num;
        if ((*bytes & 0x80) == 0x00) num = 1;
        else if ((*bytes & 0xE0) == 0xC0) num = 2;
        else if ((*bytes & 0xF0) == 0xE0) num = 3;
        else if ((*bytes & 0xF8) == 0xF0) num = 4;
        else return false;
        bytes++;
        for (int i = 1; i < num; i++) {
            if ((*bytes & 0xC0) != 0x80) return false;
            bytes++;
        }
    }
    return true;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_generateNextToken(JNIEnv *env, jobject /*unused*/) {
    if (g_current_position >= g_stop_generation_position) {
        return nullptr;
    }
    const int n_left = g_stop_generation_position - g_current_position;
    if (!ensure_space(1)) return nullptr;
    g_stop_generation_position = g_current_position + n_left;

    const auto new_token_id = common_sampler_sample(g_sampler, g_context, -1);
    common_sampler_accept(g_sampler, new_token_id, true);

    common_batch_clear(g_batch);
    common_batch_add(g_batch, new_token_id, g_current_position, {0}, true);
    if (llama_decode(g_context, g_batch) != 0) {
        LOGe("%s: llama_decode() failed", __func__);
        return nullptr;
    }
    g_current_position++;

    if (llama_vocab_is_eog(llama_model_get_vocab(g_model), new_token_id)) {
        chat_add_and_format(ROLE_ASSISTANT, g_assistant_stream.str());
        return nullptr;
    }

    g_cached_token_chars += common_token_to_piece(g_context, new_token_id);

    if (is_valid_utf8(g_cached_token_chars.c_str())) {
        jstring result = env->NewStringUTF(g_cached_token_chars.c_str());
        g_assistant_stream << g_cached_token_chars;
        g_cached_token_chars.clear();
        return result;
    }
    // Multi-byte UTF-8 sequence still incomplete; wait for the next token.
    return env->NewStringUTF("");
}

extern "C"
JNIEXPORT void JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_unload(JNIEnv * /*unused*/, jobject /*unused*/) {
    reset_chat_state(false);
    if (g_sampler) common_sampler_free(g_sampler);
    g_chat_templates.reset();
    if (g_batch.token) llama_batch_free(g_batch);
    g_batch = {};
    if (g_vision) mtmd_free(g_vision);
    g_vision = nullptr;
    if (g_context) llama_free(g_context);
    if (g_model) llama_model_free(g_model);
    if (g_model_file) fclose(g_model_file);
    g_model_file = nullptr;
    g_sampler = nullptr;
    g_context = nullptr;
    g_model = nullptr;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_personalai_llama_internal_LlamaEngineImpl_shutdown(JNIEnv * /*unused*/, jobject /*unused*/) {
    llama_backend_free();
}
