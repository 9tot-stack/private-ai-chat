// JNI bridge between Kotlin (com.privateai.chat.llm.LlamaCpp) and llama.cpp.
// One Session = one loaded model + one context. Calls for one session must come from one thread;
// only nativeStop() may be called from any thread.

#include <jni.h>

#include <atomic>
#include <cstring>
#include <string>
#include <vector>

#include "chat.h"
#include "common.h"
#include "llama.h"
#include "sampling.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "PrivateAIChat", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PrivateAIChat", __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#define LOGE(...) (fprintf(stderr, __VA_ARGS__), fprintf(stderr, "\n"))
#endif

namespace {

constexpr int ERR_PROMPT_TOO_LONG = -2;
constexpr int ERR_DECODE = -3;

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    int n_ctx = 0;
    int n_batch = 512;
    std::vector<llama_token> cached;  // tokens currently in the KV cache
    std::atomic<bool> stop{false};
    common_chat_templates_ptr templates;  // the model's own chat template, read from the GGUF file
    // sampling, set per model from Kotlin
    int top_k = 20;
    float top_p = 0.8f;
    float presence_penalty = 1.5f;
};

std::string jbytes_to_string(JNIEnv *env, jbyteArray arr) {
    const jsize len = env->GetArrayLength(arr);
    std::string out(len, '\0');
    if (len > 0) env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

bool abort_cb(void *data) { return static_cast<Session *>(data)->stop.load(); }

// Length of the longest prefix of s that ends on a complete UTF-8 character.
size_t complete_utf8_prefix(const std::string &s) {
    size_t i = s.size();
    // Walk back over at most 3 continuation bytes to find the lead byte of the last char.
    size_t back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = static_cast<unsigned char>(s[i - 1]);
        if ((c & 0xC0) != 0x80) {  // lead or ASCII byte
            size_t need = (c < 0x80) ? 1 : ((c >> 5) == 0x6) ? 2 : ((c >> 4) == 0xE) ? 3 : ((c >> 3) == 0x1E) ? 4 : 1;
            return (back + 1 >= need) ? s.size() : i - 1;
        }
        --i;
        ++back;
    }
    return s.size();
}

bool decode_range(Session *s, const std::vector<llama_token> &tokens, size_t from) {
    common_batch batch(s->ctx);
    for (size_t i = from; i < tokens.size(); i += s->n_batch) {
        const size_t end = std::min(tokens.size(), i + (size_t) s->n_batch);
        batch.clear();
        for (size_t j = i; j < end; ++j) {
            batch.add(tokens[j], (llama_pos) j, 0, j == tokens.size() - 1);
        }
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) return false;
        s->cached.insert(s->cached.end(), tokens.begin() + i, tokens.begin() + end);
    }
    return true;
}

void reset_cache(Session *s) {
    llama_memory_clear(llama_get_memory(s->ctx), true);
    s->cached.clear();
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeInit(JNIEnv *, jclass) {
    llama_backend_init();
}

JNIEXPORT jlong JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeLoad(JNIEnv *env, jclass, jstring jpath, jint n_ctx, jint n_threads) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;  // CPU only
    llama_model *model = llama_model_load_from_file(path, mp);
    env->ReleaseStringUTFChars(jpath, path);
    if (!model) {
        LOGE("failed to load model");
        return 0;
    }

    auto *s = new Session();
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = (uint32_t) s->n_batch;
    cp.n_ubatch = (uint32_t) s->n_batch;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    cp.abort_callback = abort_cb;
    cp.abort_callback_data = s;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        LOGE("failed to create context");
        llama_model_free(model);
        delete s;
        return 0;
    }
    s->model = model;
    s->ctx = ctx;
    s->n_ctx = (int) llama_n_ctx(ctx);
    try {
        s->templates = common_chat_templates_init(model, "");
    } catch (const std::exception &e) {
        LOGE("no usable chat template: %s", e.what());
    }
    LOGI("model loaded, n_ctx=%d threads=%d", s->n_ctx, n_threads);
    return reinterpret_cast<jlong>(s);
}

/**
 * Runs one generation. The prompt is UTF-8 bytes in Qwen ChatML format.
 * callback.onPiece(byte[]) gets complete UTF-8 text pieces and returns false to stop.
 * Returns the number of generated tokens, or a negative error code.
 */
JNIEXPORT jint JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeGenerate(JNIEnv *env, jclass, jlong handle, jbyteArray jprompt,
                                                   jint max_tokens, jfloat temperature, jobject callback) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return ERR_DECODE;
    s->stop.store(false);

    const std::string prompt = jbytes_to_string(env, jprompt);

    std::vector<llama_token> tokens = common_tokenize(s->ctx, prompt, /*add_special*/ true, /*parse_special*/ true);
    if ((int) tokens.size() + max_tokens > s->n_ctx) {
        LOGE("prompt too long: %d tokens", (int) tokens.size());
        return ERR_PROMPT_TOO_LONG;
    }

    // Reuse the KV cache for the part of the prompt that did not change (the chat so far).
    size_t keep = 0;
    while (keep < s->cached.size() && keep < tokens.size() && s->cached[keep] == tokens[keep]) ++keep;
    if (keep == tokens.size()) --keep;  // always evaluate at least one token to get logits
    if (!llama_memory_seq_rm(llama_get_memory(s->ctx), 0, (llama_pos) keep, -1)) {
        reset_cache(s);
        keep = 0;
    } else {
        s->cached.resize(keep);
    }
    if (!decode_range(s, tokens, keep)) {
        reset_cache(s);
        return s->stop.load() ? 0 : ERR_DECODE;
    }

    jclass cb_class = env->GetObjectClass(callback);
    jmethodID on_piece = env->GetMethodID(cb_class, "onPiece", "([B)Z");

    common_params_sampling sp;
    sp.temp = temperature;
    // Qwen3 recommended settings for non-thinking mode.
    sp.top_k = s->top_k;
    sp.top_p = s->top_p;
    sp.min_p = 0.0f;
    sp.penalty_present = temperature > 0 ? s->presence_penalty : 0.0f;
    common_sampler *smpl = common_sampler_init(s->model, sp);
    const llama_vocab *vocab = llama_model_get_vocab(s->model);

    std::string pending;
    int generated = 0;
    common_batch batch(s->ctx);
    while (generated < max_tokens && !s->stop.load()) {
        const llama_token id = common_sampler_sample(smpl, s->ctx, -1);
        common_sampler_accept(smpl, id, true);
        if (llama_vocab_is_eog(vocab, id)) break;

        pending += common_token_to_piece(s->ctx, id, /*special*/ false);
        const size_t ready = complete_utf8_prefix(pending);
        if (ready > 0) {
            jbyteArray bytes = env->NewByteArray((jsize) ready);
            env->SetByteArrayRegion(bytes, 0, (jsize) ready, reinterpret_cast<const jbyte *>(pending.data()));
            const jboolean go_on = env->CallBooleanMethod(callback, on_piece, bytes);
            env->DeleteLocalRef(bytes);
            pending.erase(0, ready);
            if (env->ExceptionCheck() || !go_on) break;
        }

        batch.clear();
        batch.add(id, (llama_pos) s->cached.size(), 0, true);
        if (llama_process(s->ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
            reset_cache(s);
            break;
        }
        s->cached.push_back(id);
        ++generated;
    }
    common_sampler_free(smpl);
    return generated;
}

JNIEXPORT void JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeSetSampling(JNIEnv *, jclass, jlong handle, jint top_k, jfloat top_p,
                                                       jfloat presence_penalty) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return;
    s->top_k = top_k;
    s->top_p = top_p;
    s->presence_penalty = presence_penalty;
}

/**
 * Formats a conversation with the model's own chat template (Qwen, Gemma, ...), thinking off.
 * roles: "system" / "user" / "assistant". Texts are UTF-8 bytes. Returns UTF-8 bytes, or null.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeFormat(JNIEnv *env, jclass, jlong handle, jobjectArray roles,
                                                 jobjectArray texts) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s || !s->templates) return nullptr;
    common_chat_templates_inputs inputs;
    const jsize n = env->GetArrayLength(roles);
    for (jsize i = 0; i < n; ++i) {
        auto jrole = (jbyteArray) env->GetObjectArrayElement(roles, i);
        auto jtext = (jbyteArray) env->GetObjectArrayElement(texts, i);
        common_chat_msg msg;
        msg.role = jbytes_to_string(env, jrole);
        msg.content = jbytes_to_string(env, jtext);
        inputs.messages.push_back(msg);
        env->DeleteLocalRef(jrole);
        env->DeleteLocalRef(jtext);
    }
    inputs.add_generation_prompt = true;
    inputs.enable_thinking = false;
    std::string prompt;
    for (bool jinja : {true, false}) {
        inputs.use_jinja = jinja;
        try {
            prompt = common_chat_templates_apply(s->templates.get(), inputs).prompt.str();
            if (!prompt.empty()) break;
        } catch (const std::exception &e) {
            LOGE("chat template failed (jinja=%d): %s", (int) jinja, e.what());
        }
    }
    if (prompt.empty()) return nullptr;
    jbyteArray out = env->NewByteArray((jsize) prompt.size());
    env->SetByteArrayRegion(out, 0, (jsize) prompt.size(), reinterpret_cast<const jbyte *>(prompt.data()));
    return out;
}

JNIEXPORT void JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeStop(JNIEnv *, jclass, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s) s->stop.store(true);
}

JNIEXPORT void JNICALL
Java_com_privateai_chat_llm_LlamaCpp_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return;
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}

}  // extern "C"
