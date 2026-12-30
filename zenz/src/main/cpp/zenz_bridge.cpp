#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstring>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include "llama.h"

#define LOG_TAG "UnikeyZenz"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_mutex;
std::atomic<bool> g_cancel{false};
std::atomic<bool> g_backend_initialized{false};

llama_model *g_model = nullptr;
llama_context *g_ctx = nullptr;
const llama_vocab *g_vocab = nullptr;
std::vector<llama_token> g_cached_prompt_tokens;

bool abort_callback(void *data) {
    auto *flag = static_cast<std::atomic<bool> *>(data);
    return flag->load(std::memory_order_relaxed);
}

void cleanup_locked() {
    g_cached_prompt_tokens.clear();
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_vocab = nullptr;
}

std::string token_to_utf8(const llama_vocab *vocab, llama_token token) {
    char stack_buf[128];
    int32_t n = llama_token_to_piece(vocab, token, stack_buf, sizeof(stack_buf), 0, false);
    if (n >= 0) {
        return std::string(stack_buf, static_cast<size_t>(n));
    }
    std::string heap_buf(static_cast<size_t>(-n), '\0');
    int32_t n2 = llama_token_to_piece(vocab, token, heap_buf.data(), static_cast<int32_t>(heap_buf.size()), 0, false);
    if (n2 > 0) {
        heap_buf.resize(static_cast<size_t>(n2));
        return heap_buf;
    }
    return {};
}

bool is_stop_piece(const std::string &piece) {
    // Stop if model begins emitting another Zenzai control tag (\uEE00..\uEE0F = EF B8 80..8F)
    for (size_t i = 0; i + 2 < piece.size(); ++i) {
        unsigned char b0 = static_cast<unsigned char>(piece[i]);
        unsigned char b1 = static_cast<unsigned char>(piece[i + 1]);
        unsigned char b2 = static_cast<unsigned char>(piece[i + 2]);
        if (b0 == 0xEE && b1 == 0xB8 && (b2 >= 0x80 && b2 <= 0x8F)) {
            return true;
        }
    }
    return false;
}

std::string greedy_continue_from_token(
    llama_token first_token,
    int32_t max_tokens
) {
    std::string output;
    llama_token current = first_token;

    for (int32_t step = 0; step < max_tokens; ++step) {
        if (g_cancel.load(std::memory_order_relaxed)) {
            return {};
        }
        if (llama_vocab_is_eog(g_vocab, current)) {
            break;
        }
        std::string piece = token_to_utf8(g_vocab, current);
        if (is_stop_piece(piece)) {
            break;
        }
        output.append(piece);

        if (step + 1 >= max_tokens) {
            break;
        }

        llama_batch batch = llama_batch_get_one(&current, 1);
        if (llama_decode(g_ctx, batch) != 0) {
            break;
        }
        if (g_cancel.load(std::memory_order_relaxed)) {
            return {};
        }

        const float *logits = llama_get_logits_ith(g_ctx, -1);
        if (!logits) {
            break;
        }
        const int32_t n_vocab = llama_vocab_n_tokens(g_vocab);
        llama_token best_id = 0;
        float best_val = logits[0];
        for (int32_t id = 1; id < n_vocab; ++id) {
            if (logits[id] > best_val) {
                best_val = logits[id];
                best_id = id;
            }
        }
        current = best_id;
    }

    return output;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_unikey_zenz_ZenzNative_nativeInitModel(
    JNIEnv *env,
    jobject /* thiz */,
    jbyteArray jModelPathUtf8,
    jint nThreads
) {
    if (!jModelPathUtf8) return JNI_FALSE;
    jsize pathLen = env->GetArrayLength(jModelPathUtf8);
    std::string modelPath(static_cast<size_t>(pathLen), '\0');
    env->GetByteArrayRegion(jModelPathUtf8, 0, pathLen, reinterpret_cast<jbyte *>(modelPath.data()));

    g_cancel.store(true, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(g_mutex);
    g_cancel.store(false, std::memory_order_relaxed);

    cleanup_locked();

    if (!g_backend_initialized.exchange(true)) {
        llama_backend_init();
    }

    LOGI("Loading Zenzai model: %s", modelPath.c_str());

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    mparams.use_mmap = true;

    g_model = llama_model_load_from_file(modelPath.c_str(), mparams);
    if (!g_model) {
        LOGE("Failed to load model from %s", modelPath.c_str());
        return JNI_FALSE;
    }

    g_vocab = llama_model_get_vocab(g_model);
    if (!g_vocab) {
        LOGE("Failed to obtain vocabulary from model");
        cleanup_locked();
        return JNI_FALSE;
    }

    int32_t threads = nThreads;
    if (threads <= 0) {
        unsigned int hw = std::thread::hardware_concurrency();
        threads = std::max(2, std::min(4, static_cast<int>(hw / 2)));
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = 256;
    cparams.n_batch = 256;
    cparams.n_ubatch = 256;
    cparams.n_threads = threads;
    cparams.n_threads_batch = std::max(threads, 4);
    cparams.no_perf = true;
    cparams.abort_callback = abort_callback;
    cparams.abort_callback_data = &g_cancel;

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        LOGE("Failed to create llama_context");
        cleanup_locked();
        return JNI_FALSE;
    }

    LOGI("Zenzai model initialized successfully (threads=%d, vocab=%d)", threads, llama_vocab_n_tokens(g_vocab));
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_unikey_zenz_ZenzNative_nativeRelease(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    g_cancel.store(true, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(g_mutex);
    cleanup_locked();
    g_cancel.store(false, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_unikey_zenz_ZenzNative_nativeIsLoaded(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return (g_model != nullptr && g_ctx != nullptr && g_vocab != nullptr) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_unikey_zenz_ZenzNative_nativeCancel(
    JNIEnv * /* env */,
    jobject /* thiz */
) {
    g_cancel.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_unikey_zenz_ZenzNative_nativeGenerateCandidates(
    JNIEnv *env,
    jobject /* thiz */,
    jbyteArray jPromptUtf8,
    jint maxTokens,
    jint maxCandidates
) {
    if (!jPromptUtf8) return nullptr;
    jsize promptLen = env->GetArrayLength(jPromptUtf8);
    std::string prompt(static_cast<size_t>(promptLen), '\0');
    env->GetByteArrayRegion(jPromptUtf8, 0, promptLen, reinterpret_cast<jbyte *>(prompt.data()));

    std::lock_guard<std::mutex> lock(g_mutex);
    g_cancel.store(false, std::memory_order_relaxed);

    if (!g_model || !g_ctx || !g_vocab) {
        return nullptr;
    }

    // Tokenize prompt
    std::vector<llama_token> tokens(prompt.size() + 16);
    int32_t n_tokens = llama_tokenize(
        g_vocab,
        prompt.c_str(),
        static_cast<int32_t>(prompt.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        /* add_special = */ true,
        /* parse_special = */ true
    );
    if (n_tokens < 0) {
        tokens.resize(static_cast<size_t>(-n_tokens));
        n_tokens = llama_tokenize(
            g_vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            true,
            true
        );
    }
    if (n_tokens <= 0) {
        return nullptr;
    }
    tokens.resize(static_cast<size_t>(n_tokens));

    // Guard context window (256 tokens max)
    const int32_t safeMaxTokens = std::max(1, std::min(static_cast<int32_t>(maxTokens), 64));
    if (n_tokens + safeMaxTokens >= 256) {
        return nullptr;
    }

    // Reuse matching KV cache prefix from the previous keystroke when available.
    // Keep at least 1 trailing token to decode so logits for the final prompt token are always produced.
    int32_t commonPrefix = 0;
    const int32_t maxPrefix = std::min(static_cast<int32_t>(g_cached_prompt_tokens.size()), n_tokens - 1);
    while (commonPrefix < maxPrefix && g_cached_prompt_tokens[commonPrefix] == tokens[commonPrefix]) {
        ++commonPrefix;
    }

    if (commonPrefix > 0) {
        if (!llama_kv_cache_seq_rm(g_ctx, 0, commonPrefix, -1)) {
            llama_kv_cache_clear(g_ctx);
            g_cached_prompt_tokens.clear();
            commonPrefix = 0;
        }
    } else {
        llama_kv_cache_clear(g_ctx);
        g_cached_prompt_tokens.clear();
    }

    llama_batch promptBatch = llama_batch_get_one(tokens.data() + commonPrefix, n_tokens - commonPrefix);
    if (llama_decode(g_ctx, promptBatch) != 0 || g_cancel.load(std::memory_order_relaxed)) {
        llama_kv_cache_clear(g_ctx);
        g_cached_prompt_tokens.clear();
        return nullptr;
    }
    g_cached_prompt_tokens = tokens;

    const float *logits = llama_get_logits_ith(g_ctx, -1);
    if (!logits) {
        return nullptr;
    }

    const int32_t n_vocab = llama_vocab_n_tokens(g_vocab);
    const int32_t k = std::max(1, std::min(static_cast<int32_t>(maxCandidates), 4));

    // Select top-K first tokens from the prompt logits
    std::vector<std::pair<float, llama_token>> topFirst;
    topFirst.reserve(static_cast<size_t>(k + 1));
    for (int32_t id = 0; id < n_vocab; ++id) {
        float score = logits[id];
        if (static_cast<int32_t>(topFirst.size()) < k) {
            topFirst.emplace_back(score, id);
            std::sort(topFirst.begin(), topFirst.end(), [](const auto &a, const auto &b) {
                return a.first > b.first;
            });
        } else if (score > topFirst.back().first) {
            topFirst.back() = {score, id};
            std::sort(topFirst.begin(), topFirst.end(), [](const auto &a, const auto &b) {
                return a.first > b.first;
            });
        }
    }

    if (topFirst.empty()) {
        return nullptr;
    }

    // Always decode rank-0; only branch alternative candidates when nearly tied with rank-0
    const float bestFirstLogit = topFirst.front().first;
    constexpr float kBranchLogitMargin = 1.6f;

    std::string packed;
    std::vector<std::string> emitted;

    for (size_t idx = 0; idx < topFirst.size(); ++idx) {
        if (g_cancel.load(std::memory_order_relaxed)) {
            break;
        }
        if (idx > 0 && (bestFirstLogit - topFirst[idx].first) > kBranchLogitMargin) {
            break;
        }

        // Trim KV cache back to prompt end before decoding branch
        if (idx > 0 && !llama_kv_cache_seq_rm(g_ctx, 0, n_tokens, -1)) {
            llama_kv_cache_clear(g_ctx);
            g_cached_prompt_tokens.clear();
            break;
        }

        std::string cand = greedy_continue_from_token(topFirst[idx].second, safeMaxTokens);
        if (cand.empty()) {
            continue;
        }

        // Strip newlines from individual candidate before packing with '\n'
        cand.erase(std::remove(cand.begin(), cand.end(), '\n'), cand.end());
        cand.erase(std::remove(cand.begin(), cand.end(), '\r'), cand.end());

        if (!cand.empty() && std::find(emitted.begin(), emitted.end(), cand) == emitted.end()) {
            emitted.push_back(cand);
            if (!packed.empty()) {
                packed.push_back('\n');
            }
            packed.append(cand);
        }
    }

    // Leave KV cache cleanly trimmed to the prompt prefix for the next keystroke
    if (g_cancel.load(std::memory_order_relaxed) || !llama_kv_cache_seq_rm(g_ctx, 0, n_tokens, -1)) {
        llama_kv_cache_clear(g_ctx);
        g_cached_prompt_tokens.clear();
    }

    if (packed.empty()) {
        return nullptr;
    }

    jbyteArray out = env->NewByteArray(static_cast<jsize>(packed.size()));
    if (!out) return nullptr;
    env->SetByteArrayRegion(out, 0, static_cast<jsize>(packed.size()), reinterpret_cast<const jbyte *>(packed.data()));
    return out;
}
