#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::atomic<bool> g_cancel_requested{false};

struct CallbackContext {
    JNIEnv * env = nullptr;
    jobject callback_obj = nullptr;
    jmethodID on_progress_method = nullptr;
};

void whisper_progress_trampoline(
        struct whisper_context * /*ctx*/,
        struct whisper_state * /*state*/,
        int progress,
        void * user_data) {
    auto * cb = static_cast<CallbackContext *>(user_data);
    if (cb == nullptr || cb->env == nullptr || cb->callback_obj == nullptr || cb->on_progress_method == nullptr) {
        return;
    }
    cb->env->CallVoidMethod(cb->callback_obj, cb->on_progress_method, static_cast<jint>(progress));
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionClear();
    }
}

bool whisper_abort_trampoline(void * /*user_data*/) {
    return g_cancel_requested.load(std::memory_order_relaxed);
}

// Safely constructs a Java String from arbitrary UTF-8 bytes (avoids CheckJNI aborts
// on partial multi-byte BPE tokens emitted by multilingual models like Urdu/Hindi/Arabic).
jstring safe_new_jstring(JNIEnv * env, const char * text) {
    if (text == nullptr) {
        return env->NewStringUTF("");
    }
    const size_t len = std::strlen(text);
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(len));
    if (bytes == nullptr) {
        return env->NewStringUTF("");
    }
    if (len > 0) {
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(text));
    }
    jclass string_cls = env->FindClass("java/lang/String");
    jmethodID string_ctor = env->GetMethodID(string_cls, "<init>", "([BLjava/lang/String;)V");
    jstring charset = env->NewStringUTF("UTF-8");
    jstring result = static_cast<jstring>(env->NewObject(string_cls, string_ctor, bytes, charset));
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(string_cls);
    env->DeleteLocalRef(bytes);
    return result != nullptr ? result : env->NewStringUTF("");
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_initContext(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring model_path,
        jboolean enable_dtw_small) {
    if (model_path == nullptr) {
        return 0L;
    }
    const char * path_cstr = env->GetStringUTFChars(model_path, nullptr);
    if (path_cstr == nullptr) {
        return 0L;
    }

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.dtw_token_timestamps = (enable_dtw_small == JNI_TRUE);
    if (enable_dtw_small == JNI_TRUE) {
        cparams.dtw_aheads_preset = WHISPER_AHEADS_SMALL;
    }

    LOGI("Initializing whisper.cpp context from: %s (dtw_small=%d)", path_cstr, enable_dtw_small ? 1 : 0);
    struct whisper_context * ctx = whisper_init_from_file_with_params(path_cstr, cparams);
    env->ReleaseStringUTFChars(model_path, path_cstr);

    if (ctx == nullptr) {
        LOGE("whisper_init_from_file_with_params returned null");
        return 0L;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT jobjectArray JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_transcribe(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong context_ptr,
        jfloatArray samples_array,
        jstring language_str,
        jint num_threads,
        jobject progress_callback) {
    jclass segment_cls = env->FindClass("com/yourorg/appname/core/lyrics/RawWhisperSegment");
    if (segment_cls == nullptr) {
        return nullptr;
    }
    if (context_ptr == 0L || samples_array == nullptr) {
        return env->NewObjectArray(0, segment_cls, nullptr);
    }

    auto * ctx = reinterpret_cast<struct whisper_context *>(context_ptr);
    const jsize n_samples = env->GetArrayLength(samples_array);
    if (n_samples <= 0) {
        return env->NewObjectArray(0, segment_cls, nullptr);
    }

    jfloat * samples_ptr = env->GetFloatArrayElements(samples_array, nullptr);
    if (samples_ptr == nullptr) {
        return env->NewObjectArray(0, segment_cls, nullptr);
    }

    const char * lang_cstr = nullptr;
    std::string lang_copy;
    if (language_str != nullptr) {
        const char * raw_lang = env->GetStringUTFChars(language_str, nullptr);
        if (raw_lang != nullptr) {
            lang_copy = raw_lang;
            env->ReleaseStringUTFChars(language_str, raw_lang);
            if (!lang_copy.empty()) {
                lang_cstr = lang_copy.c_str();
            }
        }
    }

    struct whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.print_progress = false;
    wparams.print_realtime = false;
    wparams.print_special = false;
    wparams.print_timestamps = false;
    wparams.translate = false;
    wparams.no_context = false;
    wparams.no_timestamps = false;
    wparams.token_timestamps = true;
    wparams.n_threads = num_threads > 0 ? num_threads : 2;
    wparams.language = (lang_cstr != nullptr) ? lang_cstr : "auto";

    CallbackContext cb_ctx;
    cb_ctx.env = env;
    cb_ctx.callback_obj = progress_callback;
    if (progress_callback != nullptr) {
        jclass cb_cls = env->GetObjectClass(progress_callback);
        cb_ctx.on_progress_method = env->GetMethodID(cb_cls, "onProgress", "(I)V");
        env->DeleteLocalRef(cb_cls);
        wparams.progress_callback = whisper_progress_trampoline;
        wparams.progress_callback_user_data = &cb_ctx;
    }
    wparams.abort_callback = whisper_abort_trampoline;
    wparams.abort_callback_user_data = nullptr;

    LOGI("Running whisper_full on %d samples (lang=%s, threads=%d)",
         static_cast<int>(n_samples),
         wparams.language,
         wparams.n_threads);

    const int rc = whisper_full(ctx, wparams, samples_ptr, static_cast<int>(n_samples));
    env->ReleaseFloatArrayElements(samples_array, samples_ptr, JNI_ABORT);

    if (rc != 0 || g_cancel_requested.load(std::memory_order_relaxed)) {
        LOGI("whisper_full stopped (rc=%d, cancelled=%d)", rc, g_cancel_requested.load() ? 1 : 0);
        return env->NewObjectArray(0, segment_cls, nullptr);
    }

    const int n_segments = whisper_full_n_segments(ctx);
    const whisper_token eot_token = whisper_token_eot(ctx);

    jmethodID segment_ctor = env->GetMethodID(
            segment_cls, "<init>", "(JJLjava/lang/String;Ljava/util/List;)V");
    jclass token_cls = env->FindClass("com/yourorg/appname/core/lyrics/RawWhisperToken");
    jmethodID token_ctor = env->GetMethodID(
            token_cls, "<init>", "(Ljava/lang/String;JJJZ)V");
    jclass list_cls = env->FindClass("java/util/ArrayList");
    jmethodID list_ctor = env->GetMethodID(list_cls, "<init>", "(I)V");
    jmethodID list_add = env->GetMethodID(list_cls, "add", "(Ljava/lang/Object;)Z");

    jobjectArray result_array = env->NewObjectArray(n_segments, segment_cls, nullptr);

    for (int i = 0; i < n_segments; ++i) {
        const int64_t t0_us = whisper_full_get_segment_t0(ctx, i) * 10000LL;
        const int64_t t1_us = whisper_full_get_segment_t1(ctx, i) * 10000LL;
        const char * seg_text = whisper_full_get_segment_text(ctx, i);
        const int n_tokens = whisper_full_n_tokens(ctx, i);

        jobject token_list = env->NewObject(list_cls, list_ctor, n_tokens);
        for (int j = 0; j < n_tokens; ++j) {
            const whisper_token_data tdata = whisper_full_get_token_data(ctx, i, j);
            const bool is_special = tdata.id >= eot_token;
            if (is_special) {
                continue;
            }
            const char * tok_text = whisper_full_get_token_text(ctx, i, j);
            const int64_t tok_t0_us = tdata.t0 * 10000LL;
            const int64_t tok_t1_us = tdata.t1 * 10000LL;
            const int64_t tok_dtw_us = (tdata.t_dtw >= 0) ? (tdata.t_dtw * 10000LL) : -1LL;

            jstring jtok_text = safe_new_jstring(env, tok_text);
            jobject token_obj = env->NewObject(
                    token_cls, token_ctor, jtok_text, tok_t0_us, tok_t1_us, tok_dtw_us, JNI_FALSE);
            env->CallBooleanMethod(token_list, list_add, token_obj);
            env->DeleteLocalRef(token_obj);
            env->DeleteLocalRef(jtok_text);
        }

        jstring jseg_text = safe_new_jstring(env, seg_text);
        jobject seg_obj = env->NewObject(segment_cls, segment_ctor, t0_us, t1_us, jseg_text, token_list);
        env->SetObjectArrayElement(result_array, i, seg_obj);
        env->DeleteLocalRef(seg_obj);
        env->DeleteLocalRef(jseg_text);
        env->DeleteLocalRef(token_list);
    }

    env->DeleteLocalRef(list_cls);
    env->DeleteLocalRef(token_cls);
    env->DeleteLocalRef(segment_cls);
    return result_array;
}

JNIEXPORT void JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_cancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(true, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_resetCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel_requested.store(false, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_freeContext(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong context_ptr) {
    if (context_ptr != 0L) {
        auto * ctx = reinterpret_cast<struct whisper_context *>(context_ptr);
        whisper_free(ctx);
        LOGI("Freed whisper.cpp context");
    }
}

} // extern "C"
