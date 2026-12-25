#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <algorithm>
#include <string>
#include <thread>
#include <vector>

#include "llama.h"

#define LOG_TAG "StoryPLE-LFM2"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"

static void android_llama_log_cb(ggml_log_level level, const char* text, void* /*user_data*/) {
    if (!text) return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        LOGE("%s", text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        LOGW("%s", text);
    }
}

struct Lfm2Engine {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    const llama_vocab* vocab = nullptr;
    int32_t ctx_size = 1024;
    int32_t n_threads = 4;
    std::string model_path;
};

static std::atomic<bool> g_backend_initialized{false};

static void ensure_backend_init() {
    bool expected = false;
    if (g_backend_initialized.compare_exchange_strong(expected, true)) {
        llama_log_set(android_llama_log_cb, nullptr);
        llama_backend_init();
    }
}

static bool abort_cb(void* data) {
    auto* flag = static_cast<std::atomic<bool>*>(data);
    return flag != nullptr && flag->load(std::memory_order_relaxed);
}

static void throw_exception(JNIEnv* env, const char* class_name, const char* msg) {
    jclass cls = env->FindClass(class_name);
    if (cls != nullptr) {
        env->ThrowNew(cls, msg ? msg : "Native error");
        env->DeleteLocalRef(cls);
    }
}

static std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return "";
    jclass str_cls = env->FindClass("java/lang/String");
    jmethodID get_bytes = env->GetMethodID(str_cls, "getBytes", "(Ljava/lang/String;)[B");
    jstring utf8_name = env->NewStringUTF("UTF-8");
    auto* bytes = static_cast<jbyteArray>(env->CallObjectMethod(s, get_bytes, utf8_name));
    env->DeleteLocalRef(utf8_name);
    env->DeleteLocalRef(str_cls);
    if (!bytes) return "";
    jsize len = env->GetArrayLength(bytes);
    std::string out(static_cast<size_t>(len), '\0');
    if (len > 0) {
        env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(out.data()));
    }
    env->DeleteLocalRef(bytes);
    return out;
}

static void emit_utf8_chunk(
    JNIEnv* env,
    jobject listener,
    jmethodID on_token_mid,
    jclass string_cls,
    jmethodID string_ctor,
    jstring utf8_name,
    const std::string& chunk,
    int32_t gen_tokens,
    int32_t total_bytes,
    int64_t elapsed_ms
) {
    if (chunk.empty() || env->ExceptionCheck()) return;
    auto len = static_cast<jsize>(chunk.size());
    jbyteArray arr = env->NewByteArray(len);
    if (!arr) return;
    env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(chunk.data()));
    auto* str = static_cast<jstring>(env->NewObject(string_cls, string_ctor, arr, utf8_name));
    env->DeleteLocalRef(arr);
    if (!str) return;
    env->CallVoidMethod(listener, on_token_mid, str, gen_tokens, total_bytes, elapsed_ms);
    env->DeleteLocalRef(str);
}

static const char* const kEndTags[] = {
    "<|im_end|>",
    "<|endoftext|>",
};

static const char* const kStripTags[] = {
    "<|im_start|>",
    "<|startoftext|>",
};

static const char* const kAllControlTags[] = {
    "<|im_start|>",
    "<|im_end|>",
    "<|startoftext|>",
    "<|endoftext|>",
};

static size_t max_trailing_tag_prefix(const std::string& buf) {
    size_t best = 0;
    for (const char* tag_c : kAllControlTags) {
        size_t tag_len = std::strlen(tag_c);
        size_t max_k = std::min(buf.size(), tag_len > 0 ? tag_len - 1 : 0);
        for (size_t k = max_k; k >= 1; --k) {
            if (std::memcmp(buf.data() + buf.size() - k, tag_c, k) == 0) {
                if (k > best) best = k;
                break;
            }
            if (k == 1) break;
        }
    }
    return best;
}

static size_t utf8_safe_prefix_len(const std::string& s, size_t max_len) {
    if (max_len == 0) return 0;
    size_t n = std::min(s.size(), max_len);
    // Walk back from end if we are in the middle of a multi-byte UTF-8 sequence.
    size_t i = n;
    while (i > 0 && (static_cast<uint8_t>(s[i - 1]) & 0xC0) == 0x80) {
        --i;
    }
    if (i > 0 && i < n) {
        auto lead = static_cast<uint8_t>(s[i - 1]);
        size_t expected = 1;
        if ((lead & 0xE0) == 0xC0) expected = 2;
        else if ((lead & 0xF0) == 0xE0) expected = 3;
        else if ((lead & 0xF8) == 0xF0) expected = 4;
        if (i - 1 + expected > n) {
            return i - 1;
        }
    } else if (i == n && i > 0) {
        auto lead = static_cast<uint8_t>(s[i - 1]);
        if ((lead & 0xC0) == 0xC0) {
            // Incomplete leading byte right at end.
            return i - 1;
        }
    }
    return n;
}

static void strip_inplace(std::string& s, const char* const* tags, size_t count) {
    for (size_t i = 0; i < count; ++i) {
        std::string tag(tags[i]);
        size_t pos = 0;
        while ((pos = s.find(tag, pos)) != std::string::npos) {
            s.erase(pos, tag.size());
        }
    }
}

static std::string escape_json(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (static_cast<uint8_t>(c) >= 0x20) out += c;
                break;
        }
    }
    return out;
}

static std::string format_chat_prompt(
    const llama_model* model,
    const std::string& system_prompt,
    const std::string& user_prompt
) {
    const char* tmpl = llama_model_chat_template(model, nullptr);
    llama_chat_message msgs[2];
    msgs[0].role = "system";
    msgs[0].content = system_prompt.c_str();
    msgs[1].role = "user";
    msgs[1].content = user_prompt.c_str();

    if (tmpl && std::strlen(tmpl) > 0) {
        std::vector<char> buf((system_prompt.size() + user_prompt.size()) * 2 + 256);
        int32_t res = llama_chat_apply_template(
            tmpl, msgs, 2, true, buf.data(), static_cast<int32_t>(buf.size())
        );
        if (res > static_cast<int32_t>(buf.size())) {
            buf.resize(static_cast<size_t>(res) + 1);
            res = llama_chat_apply_template(
                tmpl, msgs, 2, true, buf.data(), static_cast<int32_t>(buf.size())
            );
        }
        if (res > 0) {
            return std::string(buf.data(), static_cast<size_t>(res));
        }
    }

    // Fallback to LiquidAI LFM2 ChatML format
    return "<|startoftext|><|im_start|>system\n" + system_prompt +
           "<|im_end|>\n<|im_start|>user\n" + user_prompt +
           "<|im_end|>\n<|im_start|>assistant\n";
}

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeInspectGguf(
    JNIEnv* env, jobject /*thiz*/, jstring path_j
) {
    std::string path = jstring_to_utf8(env, path_j);
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Failed to open GGUF file");
        return nullptr;
    }
    char magic[4] = {0};
    size_t read_n = std::fread(magic, 1, 4, f);
    uint32_t version = 0;
    uint64_t tensor_count = 0;
    uint64_t kv_count = 0;
    bool ok_header = (read_n == 4 && std::memcmp(magic, "GGUF", 4) == 0);
    if (ok_header) {
        ok_header = std::fread(&version, sizeof(version), 1, f) == 1 &&
                    std::fread(&tensor_count, sizeof(tensor_count), 1, f) == 1 &&
                    std::fread(&kv_count, sizeof(kv_count), 1, f) == 1;
    }
    std::fseek(f, 0, SEEK_END);
    long long fsize = static_cast<long long>(std::ftell(f));
    std::fclose(f);

    if (!ok_header || fsize < 24) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Invalid file: expected GGUF header magic");
        return nullptr;
    }

    char json[512];
    std::snprintf(
        json, sizeof(json),
        "{\"format\":\"GGUF\",\"version\":%u,\"tensorCount\":%llu,\"kvCount\":%llu,\"fileSizeBytes\":%lld}",
        version,
        static_cast<unsigned long long>(tensor_count),
        static_cast<unsigned long long>(kv_count),
        fsize
    );
    return env->NewStringUTF(json);
}

JNIEXPORT jlong JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeLoadModel(
    JNIEnv* env, jobject /*thiz*/, jstring path_j, jint ctx_size_j
) {
    ensure_backend_init();
    std::string path = jstring_to_utf8(env, path_j);
    if (path.empty()) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Model path is empty");
        return 0;
    }

    int32_t ctx_size = std::clamp<int32_t>(ctx_size_j, 512, 4096);
    int32_t hw = static_cast<int32_t>(std::thread::hardware_concurrency());
    int32_t threads = std::clamp<int32_t>(hw > 0 ? hw : 4, 1, 4);

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP;

    llama_model* model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) {
        throw_exception(env, "java/lang/IllegalStateException", "Failed to load GGUF model with llama.cpp");
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(ctx_size);
    cparams.n_batch = static_cast<uint32_t>(std::min<int32_t>(512, ctx_size));
    cparams.n_ubatch = static_cast<uint32_t>(std::min<int32_t>(256, ctx_size));
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;

    llama_context* ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        llama_model_free(model);
        throw_exception(env, "java/lang/IllegalStateException", "Failed to create llama.cpp context");
        return 0;
    }

    auto* engine = new Lfm2Engine();
    engine->model = model;
    engine->ctx = ctx;
    engine->vocab = llama_model_get_vocab(model);
    engine->ctx_size = ctx_size;
    engine->n_threads = threads;
    engine->model_path = path;

    LOGI("Loaded GGUF model %s (ctx=%d, threads=%d, params=%llu)",
         path.c_str(), ctx_size, threads,
         static_cast<unsigned long long>(llama_model_n_params(model)));
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeFreeModel(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong handle
) {
    if (handle == 0) return;
    auto* engine = reinterpret_cast<Lfm2Engine*>(handle);
    if (engine->ctx) llama_free(engine->ctx);
    if (engine->model) llama_model_free(engine->model);
    delete engine;
}

JNIEXPORT jlong JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeCreateStopFlag(
    JNIEnv* /*env*/, jobject /*thiz*/
) {
    auto* flag = new std::atomic<bool>(false);
    return reinterpret_cast<jlong>(flag);
}

JNIEXPORT void JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeTriggerStop(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong flag_handle
) {
    if (flag_handle == 0) return;
    reinterpret_cast<std::atomic<bool>*>(flag_handle)->store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeResetStop(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong flag_handle
) {
    if (flag_handle == 0) return;
    reinterpret_cast<std::atomic<bool>*>(flag_handle)->store(false, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeFreeStopFlag(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong flag_handle
) {
    if (flag_handle == 0) return;
    delete reinterpret_cast<std::atomic<bool>*>(flag_handle);
}

JNIEXPORT jint JNICALL
Java_com_example_engine_Lfm2NativeBridge_nativeGenerate(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jlong stop_handle,
    jstring system_prompt_j,
    jstring user_prompt_j,
    jint max_tokens_j,
    jfloat temperature_j,
    jfloat min_p_j,
    jfloat repeat_penalty_j,
    jlong seed_j,
    jobject listener
) {
    if (handle == 0 || listener == nullptr) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Invalid generate arguments");
        return -1;
    }

    auto* engine = reinterpret_cast<Lfm2Engine*>(handle);
    auto* stop_flag = reinterpret_cast<std::atomic<bool>*>(stop_handle);
    llama_set_abort_callback(engine->ctx, stop_flag ? abort_cb : nullptr, stop_flag);

    std::string system_prompt = jstring_to_utf8(env, system_prompt_j);
    std::string user_prompt = jstring_to_utf8(env, user_prompt_j);
    std::string formatted = format_chat_prompt(engine->model, system_prompt, user_prompt);

    const bool has_bos_marker = (formatted.find("<|startoftext|>") == 0);
    int32_t max_prompt_tokens = std::max<int32_t>(128, engine->ctx_size - 64);
    std::vector<llama_token> prompt_tokens(static_cast<size_t>(max_prompt_tokens));
    int32_t n_prompt = llama_tokenize(
        engine->vocab,
        formatted.c_str(),
        static_cast<int32_t>(formatted.size()),
        prompt_tokens.data(),
        max_prompt_tokens,
        !has_bos_marker,
        true
    );
    if (n_prompt < 0) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Prompt is too long for the selected context size");
        return -1;
    }
    prompt_tokens.resize(static_cast<size_t>(n_prompt));

    if (prompt_tokens.empty() || n_prompt >= engine->ctx_size - 16) {
        throw_exception(env, "java/lang/IllegalArgumentException", "Prompt length out of bounds for context size");
        return -1;
    }

    // Clear KV cache cleanly for each new story
    llama_memory_clear(llama_get_memory(engine->ctx), true);

    jclass listener_cls = env->GetObjectClass(listener);
    jmethodID on_token_mid = env->GetMethodID(listener_cls, "onToken", "(Ljava/lang/String;IIJ)V");
    env->DeleteLocalRef(listener_cls);
    jclass string_cls = env->FindClass("java/lang/String");
    jmethodID string_ctor = env->GetMethodID(string_cls, "<init>", "([BLjava/lang/String;)V");
    jstring utf8_name = env->NewStringUTF("UTF-8");
    if (!on_token_mid || !string_cls || !string_ctor || !utf8_name) {
        if (utf8_name) env->DeleteLocalRef(utf8_name);
        if (string_cls) env->DeleteLocalRef(string_cls);
        return -1;
    }

    const auto t0 = std::chrono::steady_clock::now();
    const int32_t batch_cap = std::min<int32_t>(256, engine->ctx_size);
    llama_batch batch = llama_batch_init(batch_cap, 0, 1);

    // Prefill prompt in batches
    int32_t n_cur = 0;
    while (n_cur < n_prompt) {
        if (stop_flag && stop_flag->load(std::memory_order_relaxed)) {
            llama_batch_free(batch);
            env->DeleteLocalRef(utf8_name);
            env->DeleteLocalRef(string_cls);
            return 0;
        }
        int32_t chunk_n = std::min<int32_t>(batch_cap, n_prompt - n_cur);
        batch.n_tokens = chunk_n;
        for (int32_t i = 0; i < chunk_n; ++i) {
            batch.token[i] = prompt_tokens[static_cast<size_t>(n_cur + i)];
            batch.pos[i] = n_cur + i;
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = 0;
            batch.logits[i] = (n_cur + i == n_prompt - 1) ? 1 : 0;
        }
        if (llama_decode(engine->ctx, batch) != 0) {
            llama_batch_free(batch);
            env->DeleteLocalRef(utf8_name);
            env->DeleteLocalRef(string_cls);
            if (stop_flag && stop_flag->load(std::memory_order_relaxed)) {
                return 0;
            }
            throw_exception(env, "java/lang/IllegalStateException", "llama_decode failed during prompt prefill");
            return -1;
        }
        n_cur += chunk_n;
    }

    // Configure LFM2 anti-loop sampler chain: penalties (256-token window + freq/present) -> DRY -> min_p -> temp -> dist (or greedy)
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    int32_t n_vocab = llama_vocab_n_tokens(engine->vocab);
    int32_t penalty_window = std::min<int32_t>(256, engine->ctx_size);
    float rep_pen = std::max(1.0f, repeat_penalty_j);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, penalty_window, rep_pen, 0.08f, 0.08f));
    static const char* kDryBreakers[] = { "\n", ":", "\"", "*" };
    int32_t dry_window = std::min<int32_t>(512, engine->ctx_size);
    llama_sampler_chain_add(
        smpl,
        llama_sampler_init_dry(engine->vocab, 0.8f, 1.75f, 2, dry_window, kDryBreakers, 4)
    );
    float temp = std::max(0.0f, temperature_j);
    if (temp <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        float min_p = std::clamp(min_p_j, 0.0f, 1.0f);
        if (min_p > 0.0f) {
            llama_sampler_chain_add(smpl, llama_sampler_init_min_p(min_p, 1));
        }
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(static_cast<uint32_t>(seed_j)));
    }

    int32_t max_available = std::max<int32_t>(1, engine->ctx_size - n_prompt - 1);
    int32_t target_tokens = std::min<int32_t>(std::max<int32_t>(1, max_tokens_j), max_available);

    int32_t generated = 0;
    int32_t total_bytes = 0;
    std::string pending;
    pending.reserve(128);
    char piece_buf[256];
    bool hit_end_tag = false;

    for (int32_t step = 0; step < target_tokens; ++step) {
        if (stop_flag && stop_flag->load(std::memory_order_relaxed)) {
            break;
        }
        llama_token next_id = llama_sampler_sample(smpl, engine->ctx, -1);
        llama_sampler_accept(smpl, next_id);

        if (llama_vocab_is_eog(engine->vocab, next_id)) {
            hit_end_tag = true;
            break;
        }

        int32_t piece_len = llama_token_to_piece(
            engine->vocab, next_id, piece_buf, static_cast<int32_t>(sizeof(piece_buf)), 0, true
        );
        if (piece_len > 0) {
            pending.append(piece_buf, static_cast<size_t>(piece_len));
        } else if (piece_len < 0) {
            std::vector<char> dyn(static_cast<size_t>(-piece_len) + 1);
            int32_t retry = llama_token_to_piece(
                engine->vocab, next_id, dyn.data(), static_cast<int32_t>(dyn.size()), 0, true
            );
            if (retry > 0) pending.append(dyn.data(), static_cast<size_t>(retry));
        }

        generated++;

        // Strip benign start/role tags before scanning for stop tags
        strip_inplace(pending, kStripTags, 2);

        size_t stop_pos = std::string::npos;
        for (const char* tag : kEndTags) {
            size_t found = pending.find(tag);
            if (found != std::string::npos && (stop_pos == std::string::npos || found < stop_pos)) {
                stop_pos = found;
            }
        }
        if (stop_pos != std::string::npos) {
            hit_end_tag = true;
            if (stop_pos > 0) {
                std::string head = pending.substr(0, stop_pos);
                total_bytes += static_cast<int32_t>(head.size());
                int64_t ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                    std::chrono::steady_clock::now() - t0
                ).count();
                emit_utf8_chunk(env, listener, on_token_mid, string_cls, string_ctor, utf8_name,
                                head, generated, total_bytes, ms);
            }
            pending.clear();
            break;
        }

        // Flush UTF-8 safe prefix leaving any partial control-tag suffix buffered
        size_t hold = max_trailing_tag_prefix(pending);
        size_t limit = pending.size() > hold ? pending.size() - hold : 0;
        size_t safe_len = utf8_safe_prefix_len(pending, limit);
        if (safe_len > 0) {
            std::string chunk = pending.substr(0, safe_len);
            pending.erase(0, safe_len);
            total_bytes += static_cast<int32_t>(chunk.size());
            int64_t ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t0
            ).count();
            emit_utf8_chunk(env, listener, on_token_mid, string_cls, string_ctor, utf8_name,
                            chunk, generated, total_bytes, ms);
            if (env->ExceptionCheck()) break;
        }

        if (n_cur >= engine->ctx_size - 1 || step + 1 >= target_tokens) {
            break;
        }

        batch.n_tokens = 1;
        batch.token[0] = next_id;
        batch.pos[0] = n_cur;
        batch.n_seq_id[0] = 1;
        batch.seq_id[0][0] = 0;
        batch.logits[0] = 1;

        if (llama_decode(engine->ctx, batch) != 0) {
            if (!(stop_flag && stop_flag->load(std::memory_order_relaxed))) {
                throw_exception(env, "java/lang/IllegalStateException", "llama_decode failed during generation");
                generated = -1;
            }
            break;
        }
        n_cur++;
    }

    if (generated >= 0 && !hit_end_tag && !pending.empty() && !env->ExceptionCheck()) {
        strip_inplace(pending, kStripTags, 2);
        strip_inplace(pending, kEndTags, 2);
        if (!pending.empty()) {
            total_bytes += static_cast<int32_t>(pending.size());
            int64_t ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t0
            ).count();
            emit_utf8_chunk(env, listener, on_token_mid, string_cls, string_ctor, utf8_name,
                            pending, generated, total_bytes, ms);
        }
    }

    llama_sampler_free(smpl);
    llama_batch_free(batch);
    llama_set_abort_callback(engine->ctx, nullptr, nullptr);
    env->DeleteLocalRef(utf8_name);
    env->DeleteLocalRef(string_cls);
    return generated;
}

} // extern "C"

#pragma clang diagnostic pop
