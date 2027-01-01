#include "llama_engine.h"
#include "llama.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#define OMNI_LOG_TAG "OmniLlm"
#define OMNI_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, OMNI_LOG_TAG, __VA_ARGS__)
#define OMNI_LOGI(...) __android_log_print(ANDROID_LOG_INFO, OMNI_LOG_TAG, __VA_ARGS__)
#else
#define OMNI_LOGE(...) do { fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); } while (0)
#define OMNI_LOGI(...) do { } while (0)
#endif

struct OmniLlamaSession {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    int n_ctx = 0;
    std::mutex mutex;
};

static std::once_flag g_backend_once;

static void omni_log_callback(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    if (!text) return;
    if (level == GGML_LOG_LEVEL_ERROR) {
        OMNI_LOGE("%s", text);
    }
}

void omni_llama_backend_init() {
    std::call_once(g_backend_once, []() {
        llama_log_set(omni_log_callback, nullptr);
        llama_backend_init();
    });
}

static bool batch_set_tokens(llama_batch_ext * batch, const llama_token * tokens, int32_t n_tokens, llama_pos pos_0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n_tokens; ++i) {
        int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        if (idx < 0) return false;
        llama_pos pos = pos_0 + i;
        if (!llama_batch_ext_set_pos(batch, idx, &pos)) return false;
    }
    return llama_batch_ext_set_output_logits(batch, n_tokens - 1, true);
}

OmniLlamaSession * omni_llama_load(const char * model_path, int n_ctx, int n_threads, std::string * error) {
    omni_llama_backend_init();
    if (!model_path || !*model_path) {
        if (error) *error = "模型路径为空";
        return nullptr;
    }
    if (n_ctx < 512) n_ctx = 512;
    if (n_threads < 1) n_threads = 2;

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    model_params.use_extra_bufts = true;
    llama_model * model = llama_model_load_from_file(model_path, model_params);
    if (!model) {
        if (error) *error = "无法加载 GGUF 模型，请确认文件完整且格式兼容";
        return nullptr;
    }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = static_cast<uint32_t>(n_ctx);
    ctx_params.n_batch = static_cast<uint32_t>(std::min(n_ctx, 2048));
    ctx_params.n_ubatch = static_cast<uint32_t>(std::min(n_ctx, 512));
    ctx_params.n_threads = n_threads;
    ctx_params.n_threads_batch = n_threads;
    ctx_params.embeddings = false;
    ctx_params.no_perf = true;
    ctx_params.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;

    llama_context * ctx = llama_init_from_model(model, ctx_params);
    if (!ctx) {
        llama_model_free(model);
        if (error) *error = "模型上下文初始化失败（内存可能不足）";
        return nullptr;
    }

    OmniLlamaSession * session = new OmniLlamaSession();
    session->model = model;
    session->ctx = ctx;
    session->vocab = llama_model_get_vocab(model);
    session->n_ctx = n_ctx;
    OMNI_LOGI("loaded model %s n_ctx=%d threads=%d", model_path, n_ctx, n_threads);
    return session;
}

std::string omni_llama_generate(OmniLlamaSession * session,
                                const std::string & prompt,
                                int max_tokens,
                                float temperature,
                                int top_k,
                                float top_p,
                                float min_p,
                                float repeat_penalty,
                                int seed,
                                const std::string & grammar,
                                std::string * error) {
    if (!session || !session->ctx || !session->vocab) {
        if (error) *error = "本地模型尚未初始化";
        return "";
    }
    std::lock_guard<std::mutex> lock(session->mutex);
    if (max_tokens <= 0) max_tokens = 256;
    if (max_tokens > session->n_ctx - 128) max_tokens = session->n_ctx - 128;

    const llama_vocab * vocab = session->vocab;
    int32_t n_prompt = -llama_tokenize(vocab, prompt.c_str(), prompt.size(), nullptr, 0, true, true);
    if (n_prompt <= 0) {
        if (error) *error = "提示词分词失败或为空";
        return "";
    }
    if (n_prompt + max_tokens > session->n_ctx) {
        if (error) *error = "输入评论过多，超过本地模型上下文上限";
        return "";
    }
    std::vector<llama_token> prompt_tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(vocab, prompt.c_str(), prompt.size(), prompt_tokens.data(), n_prompt, true, true) < 0) {
        if (error) *error = "提示词分词失败";
        return "";
    }

    auto sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    if (repeat_penalty > 1.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_penalties(
                llama_vocab_n_tokens(vocab), 64, repeat_penalty, 0.0f, 0.0f));
    }
    if (!grammar.empty()) {
        llama_sampler * grammar_sampler = llama_sampler_init_grammar(vocab, grammar.c_str(), "root");
        if (!grammar_sampler) {
            llama_sampler_free(smpl);
            if (error) *error = "输出 JSON 语法约束初始化失败";
            return "";
        }
        llama_sampler_chain_add(smpl, grammar_sampler);
    }
    if (top_k > 0) llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k));
    if (top_p > 0.0f && top_p < 1.0f) llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
    if (min_p > 0.0f) llama_sampler_chain_add(smpl, llama_sampler_init_min_p(min_p, 1));
    if (temperature > 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    }
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(static_cast<uint32_t>(seed)));

    llama_memory_clear(llama_get_memory(session->ctx), true);
    llama_batch_ext * batch = llama_batch_ext_init(session->ctx);
    if (!batch) {
        llama_sampler_free(smpl);
        if (error) *error = "模型批次初始化失败";
        return "";
    }

    if (!batch_set_tokens(batch, prompt_tokens.data(), n_prompt, 0)
        || llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
        llama_batch_ext_free(batch);
        llama_sampler_free(smpl);
        if (error) *error = "本地模型处理提示词失败";
        return "";
    }

    std::string out;
    out.reserve(static_cast<size_t>(max_tokens) * 3);
    llama_pos n_pos = n_prompt;
    for (int i = 0; i < max_tokens; ++i) {
        llama_token token = llama_sampler_sample(smpl, session->ctx, -1);
        if (token == LLAMA_TOKEN_NULL) break;
        if (llama_vocab_is_eog(vocab, token)) break;
        char buf[256];
        int n = llama_token_to_piece(vocab, token, buf, sizeof(buf), 0, true);
        if (n < 0) {
            std::vector<char> big(static_cast<size_t>(-n) + 8);
            n = llama_token_to_piece(vocab, token, big.data(), static_cast<int32_t>(big.size()), 0, true);
            if (n > 0) out.append(big.data(), static_cast<size_t>(n));
        } else if (n > 0) {
            out.append(buf, static_cast<size_t>(n));
        }
        if (i + 1 >= max_tokens) break;
        if (n_pos >= session->n_ctx) break;
        if (!batch_set_tokens(batch, &token, 1, n_pos)
            || llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            break;
        }
        n_pos += 1;
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    return out;
}

void omni_llama_free(OmniLlamaSession * session) {
    if (!session) return;
    std::lock_guard<std::mutex> lock(session->mutex);
    if (session->ctx) {
        llama_free(session->ctx);
        session->ctx = nullptr;
    }
    if (session->model) {
        llama_model_free(session->model);
        session->model = nullptr;
    }
    delete session;
}
