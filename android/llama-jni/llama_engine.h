#pragma once
#include <string>

struct OmniLlamaSession;

OmniLlamaSession * omni_llama_load(const char * model_path, int n_ctx, int n_threads, std::string * error);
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
                                std::string * error);
void omni_llama_free(OmniLlamaSession * session);
void omni_llama_backend_init();
