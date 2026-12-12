#include <jni.h>
#include <random>
#include <string>
#include <vector>
#include "llama.h"

struct Engine { llama_model *model; llama_context *ctx; };
#define JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_resq_emergency_data_llm_LlamaNative_##name

JNI(jlong, load)(JNIEnv *env, jobject, jstring path, jint threads) {
    llama_backend_init();
    const char *p = env->GetStringUTFChars(path, nullptr);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(p, mp);
    env->ReleaseStringUTFChars(path, p);
    if (!model) return 0;
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = 1024; cp.n_batch = 64; cp.n_threads = threads; cp.n_threads_batch = threads;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) { llama_model_free(model); return 0; }
    return reinterpret_cast<jlong>(new Engine{model, ctx});
}

JNI(void, free)(JNIEnv *, jobject, jlong handle) {
    auto *e = reinterpret_cast<Engine *>(handle);
    llama_free(e->ctx); llama_model_free(e->model); delete e;
}

// Returns tokens generated, -1 on decode failure, -2 if the prompt is too long.
JNI(jint, generate)(JNIEnv *env, jobject, jlong handle, jbyteArray prompt, jint maxTokens, jobject sink) {
    auto *e = reinterpret_cast<Engine *>(handle);
    const llama_vocab *vocab = llama_model_get_vocab(e->model);
    std::string text(env->GetArrayLength(prompt), '\0');
    env->GetByteArrayRegion(prompt, 0, (jsize) text.size(), reinterpret_cast<jbyte *>(&text[0]));
    std::vector<llama_token> tokens(text.size() + 8);
    int n = llama_tokenize(vocab, text.data(), (int) text.size(), tokens.data(), (int) tokens.size(), true, true);
    if (n <= 0) return -1;
    if (n + maxTokens > (int) llama_n_ctx(e->ctx)) return -2;
    jmethodID emit = env->GetMethodID(env->GetObjectClass(sink), "onPiece", "([B)Z");
    auto send = [&](const char *data, int size) {
        jbyteArray bytes = env->NewByteArray(size);
        env->SetByteArrayRegion(bytes, 0, size, reinterpret_cast<const jbyte *>(data));
        bool more = env->CallBooleanMethod(sink, emit, bytes);
        env->DeleteLocalRef(bytes);
        return more && !env->ExceptionCheck();
    };
    llama_memory_clear(llama_get_memory(e->ctx), true);
    for (int i = 0; i < n; i += 64) {
        if (!send("", 0)) return 0;  // cancellation check between prompt batches
        if (llama_decode(e->ctx, llama_batch_get_one(&tokens[i], n - i < 64 ? n - i : 64))) return -1;
    }
    llama_sampler *s = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(s, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(s, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(s, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(s, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.18f, 0.0f, 0.0f));
    llama_sampler_chain_add(s, llama_sampler_init_temp(0.3f));
    llama_sampler_chain_add(s, llama_sampler_init_dist(std::random_device{}()));
    int count = 0;
    while (count < maxTokens) {
        llama_token token = llama_sampler_sample(s, e->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        char piece[256];
        int size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (size < 0) { count = -1; break; }
        count++;
        if (!send(piece, size)) break;
        if (llama_decode(e->ctx, llama_batch_get_one(&token, 1))) { count = -1; break; }
    }
    llama_sampler_free(s);
    return count;
}
