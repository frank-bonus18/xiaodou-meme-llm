// 推理核心：JNI 层和本地测试程序共用同一份代码，保证「测过的就是装到手机上的」
#pragma once

#include <string>
#include <vector>
#include <cstring>
#include <cstdio>
#include <functional>

#include "llama.h"

struct XiaodouModel {
    llama_model       * model = nullptr;
    llama_context     * ctx   = nullptr;
    const llama_vocab * vocab = nullptr;
};

inline void xd_flush_utf8(std::string & pending, std::string & out) {
    size_t i = 0;
    while (i < pending.size()) {
        unsigned char c = (unsigned char) pending[i];
        int need;
        if (c < 0x80) need = 1;
        else if ((c & 0xE0) == 0xC0) need = 2;
        else if ((c & 0xF0) == 0xE0) need = 3;
        else if ((c & 0xF8) == 0xF0) need = 4;
        else { i++; continue; }
        if (i + need > pending.size()) break;
        out.append(pending, i, need);
        i += need;
    }
    pending.erase(0, i);
}

inline XiaodouModel * xd_load(const char * path, int nThreads, int nCtx) {
    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.load_mode    = LLAMA_LOAD_MODE_MMAP;

    XiaodouModel * m = new XiaodouModel();
    m->model = llama_model_load_from_file(path, mp);
    if (!m->model) { delete m; return nullptr; }
    m->vocab = llama_model_get_vocab(m->model);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx           = (uint32_t) nCtx;
    cp.n_batch         = 512;
    cp.n_ubatch        = 512;
    cp.n_threads       = nThreads;
    cp.n_threads_batch = nThreads;

    m->ctx = llama_init_from_model(m->model, cp);
    if (!m->ctx) { llama_model_free(m->model); delete m; return nullptr; }
    return m;
}

inline void xd_free(XiaodouModel * m) {
    if (!m) return;
    if (m->ctx) llama_free(m->ctx);
    if (m->model) llama_model_free(m->model);
    delete m;
}

// 返回完整回复；每凑齐一个完整 UTF-8 字符回调一次
inline std::string xd_chat(XiaodouModel * m, const std::string & prompt, int maxNew,
                           float temp, float topP, int topK,
                           const std::function<void(const std::string &)> & onToken) {
    if (!m || !m->ctx) return "";

    std::vector<llama_token> tokens(prompt.size() + 64);
    int n = llama_tokenize(m->vocab, prompt.c_str(), (int) prompt.size(),
                           tokens.data(), (int) tokens.size(), false, true);
    if (n < 0) {
        tokens.resize(-n);
        n = llama_tokenize(m->vocab, prompt.c_str(), (int) prompt.size(),
                           tokens.data(), (int) tokens.size(), false, true);
    }
    if (n <= 0) return "";

    llama_memory_clear(llama_get_memory(m->ctx), true);

    const int n_batch = 512;
    for (int i = 0; i < n; i += n_batch) {
        int chunk = (i + n_batch < n) ? n_batch : (n - i);
        if (llama_decode(m->ctx, llama_batch_get_one(tokens.data() + i, chunk)) != 0) {
            fprintf(stderr, "[xd] decode prompt failed at %d\n", i);
            return "";
        }
    }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(topK));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(topP, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string pending, full, out;
    for (int i = 0; i < maxNew; i++) {
        llama_token id = llama_sampler_sample(smpl, m->ctx, -1);
        if (llama_vocab_is_eog(m->vocab, id)) break;
        llama_sampler_accept(smpl, id);

        char buf[256];
        int len = llama_token_to_piece(m->vocab, id, buf, sizeof(buf), 0, false);
        if (len > 0) {
            pending.append(buf, len);
            out.clear();
            xd_flush_utf8(pending, out);
            if (!out.empty()) {
                full += out;
                if (onToken) onToken(out);
            }
        }
        if (llama_decode(m->ctx, llama_batch_get_one(&id, 1)) != 0) break;
    }
    llama_sampler_free(smpl);
    return full;
}
