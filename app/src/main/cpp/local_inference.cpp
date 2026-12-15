#include <jni.h>
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <unistd.h>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

namespace {
using Clock = std::chrono::steady_clock;
struct Stop {
    Clock::time_point limit;
    JNIEnv * env;
    jobject cancellation;
    jmethodID get;
    bool requested() const {
        return Clock::now() >= limit || env->CallBooleanMethod(cancellation, get);
    }
};
// ggml can check abort from a worker thread. Access only the clock there.
bool abortDecode(void * data) { return Clock::now() >= static_cast<Stop *>(data)->limit; }

bool modelProgress(float, void * data) { return !static_cast<Stop *>(data)->requested(); }

std::string readBytes(JNIEnv * env, jbyteArray value) {
    std::string result(env->GetArrayLength(value), '\0');
    env->GetByteArrayRegion(value, 0, result.size(), reinterpret_cast<jbyte *>(result.data()));
    return result;
}

jbyteArray response(JNIEnv * env, char status, const std::string & text = {}) {
    std::string packet(1, status);
    packet += text;
    jbyteArray result = env->NewByteArray(packet.size());
    if (result) env->SetByteArrayRegion(result, 0, packet.size(), reinterpret_cast<const jbyte *>(packet.data()));
    return result;
}

long memoryKiB() {
    auto file = std::fopen("/proc/self/statm", "r");
    if (!file) return 0;
    unsigned long total = 0, resident = 0;
    const auto read = std::fscanf(file, "%lu %lu", &total, &resident);
    std::fclose(file);
    return read == 2 ? long(resident) * sysconf(_SC_PAGESIZE) / 1024 : 0;
}

const char * planGrammar = R"GRAM(root ::= "{" space "\"action\"" space ":" space action space "," space "\"source\"" space ":" space number space "," space "\"destination\"" space ":" space number space "," space "\"image\"" space ":" space string space "," space "\"video\"" space ":" space string space "," space "\"reason\"" space ":" space string space "}"
action ::= "\"image_to_video\"" | "\"manual\""
number ::= "0" | [1-9] [0-9]?
string ::= "\"" char* "\""
char ::= [^"\\\x00-\x1F] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F] [0-9a-fA-F])
space ::= [ \t\r\n]?)GRAM";
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_br_com_helena_LocalInference_generate(JNIEnv * env, jobject, jbyteArray path, jbyteArray prompt,
                                           jboolean plan, jint threads, jobject cancellation, jint profile) {
    static std::once_flag init;
    std::call_once(init, [] {
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
    });
    static std::mutex engine;
    std::lock_guard<std::mutex> exclusive(engine);
    const auto startTime = Clock::now();
    Stop stop{startTime + std::chrono::seconds(90), env, cancellation,
              env->GetMethodID(env->GetObjectClass(cancellation), "get", "()Z")};
    if (!stop.get) return nullptr;
    try {
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.progress_callback = modelProgress;
        mp.progress_callback_user_data = &stop;
        const auto file = readBytes(env, path);
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file(file.c_str(), mp), llama_model_free);
        if (!model) return response(env, stop.requested() ? 'T' : 'M');

        auto cp = llama_context_default_params();
        cp.n_ctx = profile == 0 ? 1536 : 2048;
        cp.n_batch = 128;
        cp.n_ubatch = 128;
        cp.n_threads = cp.n_threads_batch = threads;
        cp.abort_callback = abortDecode;
        cp.abort_callback_data = &stop;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
            llama_init_from_model(model.get(), cp), llama_free);
        if (!ctx) return response(env, 'M');

        auto vocab = llama_model_get_vocab(model.get());
        const auto input = readBytes(env, prompt);
        std::vector<llama_token> tokens(cp.n_ctx);
        const int count = llama_tokenize(vocab, input.data(), input.size(), tokens.data(), tokens.size(), false, true);
        if (count <= 0 || count > int(cp.n_ctx) - 384) return response(env, 'L');
        long peakKiB = memoryKiB();
        for (int start = 0; start < count; start += cp.n_batch) {
            if (stop.requested()) return response(env, 'T');
            if (llama_decode(ctx.get(), llama_batch_get_one(tokens.data() + start,
                        std::min(int(cp.n_batch), count - start)))) return response(env, stop.requested() ? 'T' : 'E');
        }
        peakKiB = std::max(peakKiB, memoryKiB());

        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        if (plan) {
            auto grammar = llama_sampler_init_grammar(vocab, planGrammar, "root");
            if (!grammar) return response(env, 'E');
            llama_sampler_chain_add(sampler.get(), grammar);
        } else {
            llama_sampler_chain_add(sampler.get(), llama_sampler_init_penalties(
                llama_vocab_n_tokens(vocab), 72, profile == 1 ? 1.10f : 1.14f, profile ? 0.0f : 0.25f, profile ? 0.0f : 0.10f));
        }
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(profile == 1 ? 50 : 20));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(profile == 1 ? 0.1f : 0.2f));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(1234));
        std::string text;
        int generated = 0;
        long firstMs = -1;
        auto elapsed = [&] { return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - startTime).count(); };
        auto finish = [&](char status) {
            const auto totalMs = elapsed();
            peakKiB = std::max(peakKiB, memoryKiB());
            const auto metrics = std::to_string(firstMs) + "," + std::to_string(totalMs) + "," +
                std::to_string(generated) + "," + std::to_string(peakKiB) + "\n";
            return response(env, status, profile ? "@" + metrics + text : text);
        };
        const int maximum = profile ? 256 : (plan ? 352 : 192);
        while (generated < maximum) {
            if (stop.requested()) return finish('T');
            auto token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) return finish('O');
            if (firstMs < 0) firstMs = elapsed();
            ++generated;
            if (generated % 16 == 0) peakKiB = std::max(peakKiB, memoryKiB());
            char piece[2048];
            const int size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
            if (size < 0) return finish('E');
            text.append(piece, size);
            if (llama_decode(ctx.get(), llama_batch_get_one(&token, 1))) return finish(stop.requested() ? 'T' : 'E');
        }
        return finish(plan ? 'O' : 'B');
    } catch (...) {
        return response(env, 'M');
    }
}
