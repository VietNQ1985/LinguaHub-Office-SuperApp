#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

#define LOG_TAG "HyMtNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int32_t DEFAULT_N_CTX = 512;
constexpr int32_t BATCH_SIZE = 256;

std::mutex g_mutex;
std::atomic<bool> g_cancel{false};

bool g_backend_ready = false;
llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
llama_batch g_batch = {};
bool g_batch_init = false;
llama_sampler * g_sampler = nullptr;

void android_llama_log(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    if (!text) return;
    int prio = ANDROID_LOG_DEBUG;
    if (level == GGML_LOG_LEVEL_ERROR) prio = ANDROID_LOG_ERROR;
    else if (level == GGML_LOG_LEVEL_WARN) prio = ANDROID_LOG_WARN;
    else if (level == GGML_LOG_LEVEL_INFO) prio = ANDROID_LOG_INFO;
    __android_log_print(prio, LOG_TAG, "%s", text);
}

void batch_add(llama_batch & batch, llama_token id, llama_pos pos, bool logits) {
    const int32_t idx = batch.n_tokens;
    batch.token[idx] = id;
    batch.pos[idx] = pos;
    batch.n_seq_id[idx] = 1;
    batch.seq_id[idx][0] = 0;
    batch.logits[idx] = logits ? 1 : 0;
    batch.n_tokens += 1;
}

bool is_valid_utf8(const std::string & s) {
    const auto * bytes = reinterpret_cast<const unsigned char *>(s.data());
    const size_t len = s.size();
    size_t i = 0;
    while (i < len) {
        unsigned char c = bytes[i];
        size_t need = 0;
        if ((c & 0x80) == 0x00) {
            need = 1;
        } else if ((c & 0xE0) == 0xC0) {
            if (c < 0xC2) return false;
            need = 2;
        } else if ((c & 0xF0) == 0xE0) {
            need = 3;
        } else if ((c & 0xF8) == 0xF0) {
            if (c > 0xF4) return false;
            need = 4;
        } else {
            return false;
        }
        if (i + need > len) {
            return false;
        }
        for (size_t k = 1; k < need; ++k) {
            if ((bytes[i + k] & 0xC0) != 0x80) {
                return false;
            }
        }
        i += need;
    }
    return true;
}

void unload_locked() {
    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    if (g_batch_init) {
        llama_batch_free(g_batch);
        g_batch = {};
        g_batch_init = false;
    }
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeInit(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring j_native_lib_dir
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_backend_ready) {
        return JNI_TRUE;
    }
    llama_log_set(android_llama_log, nullptr);
    if (j_native_lib_dir != nullptr) {
        const char * lib_dir = env->GetStringUTFChars(j_native_lib_dir, nullptr);
        if (lib_dir != nullptr) {
            LOGI("Loading ggml backends from %s", lib_dir);
            ggml_backend_load_all_from_path(lib_dir);
            env->ReleaseStringUTFChars(j_native_lib_dir, lib_dir);
        }
    } else {
        ggml_backend_load_all();
    }
    llama_backend_init();
    g_backend_ready = true;
    LOGI("HY-MT native backend initialized");
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeLoadModel(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring j_model_path,
    jint n_threads
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_backend_ready) {
        llama_log_set(android_llama_log, nullptr);
        ggml_backend_load_all();
        llama_backend_init();
        g_backend_ready = true;
    }
    unload_locked();

    if (j_model_path == nullptr) {
        return JNI_FALSE;
    }
    const char * model_path = env->GetStringUTFChars(j_model_path, nullptr);
    if (model_path == nullptr) {
        return JNI_FALSE;
    }

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;  // STQ1_0 uses ARM NEON CPU kernels.

    LOGI("Loading HY-MT model from %s", model_path);
    llama_model * model = llama_model_load_from_file(model_path, mparams);
    env->ReleaseStringUTFChars(j_model_path, model_path);
    if (!model) {
        LOGE("llama_model_load_from_file failed");
        return JNI_FALSE;
    }

    const int32_t threads = std::max<int32_t>(1, std::min<int32_t>(8, n_threads));
    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = DEFAULT_N_CTX;
    cparams.n_batch = BATCH_SIZE;
    cparams.n_ubatch = BATCH_SIZE;
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("llama_init_from_model failed");
        llama_model_free(model);
        return JNI_FALSE;
    }

    const llama_vocab * vocab = llama_model_get_vocab(model);
    const int32_t n_vocab = llama_vocab_n_tokens(vocab);

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, 64, 1.05f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    g_model = model;
    g_context = ctx;
    g_batch = llama_batch_init(BATCH_SIZE, 0, 1);
    g_batch_init = true;
    g_sampler = smpl;

    LOGI("HY-MT model ready (threads=%d, n_ctx=%d)", threads, DEFAULT_N_CTX);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeTranslate(
    JNIEnv * env,
    jobject /*thiz*/,
    jstring j_prompt,
    jint max_tokens,
    jobject j_callback
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_context || !g_sampler || !g_batch_init || j_prompt == nullptr) {
        return nullptr;
    }

    g_cancel.store(false);
    llama_memory_clear(llama_get_memory(g_context), false);
    llama_sampler_reset(g_sampler);

    const char * raw_prompt = env->GetStringUTFChars(j_prompt, nullptr);
    if (raw_prompt == nullptr) {
        return nullptr;
    }
    const std::string formatted =
        std::string("<｜hy_begin▁of▁sentence｜><｜hy_User｜>") +
        raw_prompt +
        "<｜hy_Assistant｜>";
    env->ReleaseStringUTFChars(j_prompt, raw_prompt);

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    int32_t n_prompt = -llama_tokenize(
        vocab,
        formatted.c_str(),
        static_cast<int32_t>(formatted.size()),
        nullptr,
        0,
        false,
        true
    );
    if (n_prompt <= 0) {
        LOGE("llama_tokenize failed sizing prompt");
        return nullptr;
    }

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    const int32_t tokenized = llama_tokenize(
        vocab,
        formatted.c_str(),
        static_cast<int32_t>(formatted.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        false,
        true
    );
    if (tokenized < 0) {
        LOGE("llama_tokenize failed encoding prompt");
        return nullptr;
    }
    tokens.resize(static_cast<size_t>(tokenized));

    const int32_t n_ctx = static_cast<int32_t>(llama_n_ctx(g_context));
    if (static_cast<int32_t>(tokens.size()) >= n_ctx - 16) {
        LOGW("Prompt truncated to fit context (%zu -> %d)", tokens.size(), n_ctx - 16);
        tokens.resize(static_cast<size_t>(std::max<int32_t>(1, n_ctx - 16)));
    }

    for (size_t offset = 0; offset < tokens.size(); offset += BATCH_SIZE) {
        if (g_cancel.load()) {
            return env->NewStringUTF("");
        }
        const size_t chunk = std::min<size_t>(tokens.size() - offset, BATCH_SIZE);
        g_batch.n_tokens = 0;
        for (size_t i = 0; i < chunk; ++i) {
            const bool want_logits = (offset + i + 1 == tokens.size());
            batch_add(g_batch, tokens[offset + i], static_cast<llama_pos>(offset + i), want_logits);
        }
        if (llama_decode(g_context, g_batch) != 0) {
            LOGE("llama_decode failed during prompt prefill");
            return nullptr;
        }
    }

    jmethodID on_token_method = nullptr;
    if (j_callback != nullptr) {
        jclass cb_cls = env->GetObjectClass(j_callback);
        if (cb_cls != nullptr) {
            on_token_method = env->GetMethodID(cb_cls, "onToken", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(cb_cls);
        }
    }

    const int32_t limit = std::max<int32_t>(1, std::min<int32_t>(max_tokens, n_ctx - static_cast<int32_t>(tokens.size()) - 1));
    llama_pos pos = static_cast<llama_pos>(tokens.size());
    std::string pending_utf8;
    std::string full_output;
    char piece_buf[256];

    int32_t generated_tokens = 0;

    for (int32_t step = 0; step < limit; ++step) {
        if (g_cancel.load()) {
            break;
        }
        const llama_token next_tok = llama_sampler_sample(g_sampler, g_context, -1);
        llama_sampler_accept(g_sampler, next_tok);

        if (llama_vocab_is_eog(vocab, next_tok)) {
            break;
        }
        generated_tokens += 1;

        const int32_t piece_len = llama_token_to_piece(
            vocab,
            next_tok,
            piece_buf,
            sizeof(piece_buf),
            0,
            false
        );
        if (piece_len > 0) {
            pending_utf8.append(piece_buf, static_cast<size_t>(piece_len));
            if (is_valid_utf8(pending_utf8)) {
                full_output += pending_utf8;
                if (on_token_method != nullptr) {
                    jstring j_piece = env->NewStringUTF(pending_utf8.c_str());
                    if (j_piece != nullptr) {
                        env->CallVoidMethod(j_callback, on_token_method, j_piece);
                        env->DeleteLocalRef(j_piece);
                    }
                    if (env->ExceptionCheck()) {
                        env->ExceptionClear();
                    }
                }
                pending_utf8.clear();
            }
        }

        g_batch.n_tokens = 0;
        batch_add(g_batch, next_tok, pos, true);
        pos += 1;
        if (llama_decode(g_context, g_batch) != 0) {
            LOGE("llama_decode failed during token generation at step %d", step);
            break;
        }
    }

    if (!pending_utf8.empty() && is_valid_utf8(pending_utf8)) {
        full_output += pending_utf8;
    }

    LOGI("HY-MT translate done (n_prompt=%zu, n_gen=%d)", tokens.size(), generated_tokens);
    return env->NewStringUTF(full_output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeCancel(JNIEnv * /*env*/, jobject /*thiz*/) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeUnload(JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_mutex);
    unload_locked();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_linguahub_interpreter_offline_HyMtNative_nativeSystemInfo(JNIEnv * env, jobject /*thiz*/) {
    const char * info = llama_print_system_info();
    return env->NewStringUTF(info ? info : "");
}
