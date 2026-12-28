#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstring>
#include <string>

#include "whisper.h"

#define LOG_TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::atomic<bool> g_cancel_requested{false};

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

struct SegmentMarshalCache {
    jclass segment_cls = nullptr;
    jmethodID segment_ctor = nullptr;
    jclass token_cls = nullptr;
    jmethodID token_ctor = nullptr;
    jclass list_cls = nullptr;
    jmethodID list_ctor = nullptr;
    jmethodID list_add = nullptr;
    whisper_token eot_token = 0;
};

jobject build_segment_object(
        JNIEnv * env,
        struct whisper_context * ctx,
        int segment_index,
        const SegmentMarshalCache & cache) {
    const int64_t t0_us = whisper_full_get_segment_t0(ctx, segment_index) * 10000LL;
    const int64_t t1_us = whisper_full_get_segment_t1(ctx, segment_index) * 10000LL;
    const char * seg_text = whisper_full_get_segment_text(ctx, segment_index);
    const int n_tokens = whisper_full_n_tokens(ctx, segment_index);

    jobject token_list = env->NewObject(cache.list_cls, cache.list_ctor, n_tokens);
    for (int j = 0; j < n_tokens; ++j) {
        const whisper_token_data tdata = whisper_full_get_token_data(ctx, segment_index, j);
        if (tdata.id >= cache.eot_token) {
            continue;
        }
        const char * tok_text = whisper_full_get_token_text(ctx, segment_index, j);
        const int64_t tok_t0_us = tdata.t0 * 10000LL;
        const int64_t tok_t1_us = tdata.t1 * 10000LL;
        const int64_t tok_dtw_us = (tdata.t_dtw >= 0) ? (tdata.t_dtw * 10000LL) : -1LL;

        jstring jtok_text = safe_new_jstring(env, tok_text);
        jobject token_obj = env->NewObject(
                cache.token_cls,
                cache.token_ctor,
                jtok_text,
                tok_t0_us,
                tok_t1_us,
                tok_dtw_us,
                JNI_FALSE);
        env->CallBooleanMethod(token_list, cache.list_add, token_obj);
        env->DeleteLocalRef(token_obj);
        env->DeleteLocalRef(jtok_text);
    }

    jstring jseg_text = safe_new_jstring(env, seg_text);
    jobject seg_obj = env->NewObject(
            cache.segment_cls,
            cache.segment_ctor,
            t0_us,
            t1_us,
            jseg_text,
            token_list);
    env->DeleteLocalRef(jseg_text);
    env->DeleteLocalRef(token_list);
    return seg_obj;
}

struct CallbackContext {
    JNIEnv * env = nullptr;
    jobject callback_obj = nullptr;
    jmethodID on_progress_method = nullptr;
    jmethodID on_segment_method = nullptr;
    SegmentMarshalCache marshal;
    // Tracked explicitly because upstream passes a loop index as n_new when DTW is active.
    int last_reported_count = 0;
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

void whisper_new_segment_trampoline(
        struct whisper_context * ctx,
        struct whisper_state * /*state*/,
        int /*n_new_unreliable*/,
        void * user_data) {
    auto * cb = static_cast<CallbackContext *>(user_data);
    if (cb == nullptr || cb->env == nullptr || cb->callback_obj == nullptr || cb->on_segment_method == nullptr) {
        return;
    }
    if (g_cancel_requested.load(std::memory_order_relaxed)) {
        return;
    }
    const int total = whisper_full_n_segments(ctx);
    if (total <= cb->last_reported_count) {
        return;
    }
    for (int i = cb->last_reported_count; i < total; ++i) {
        jobject seg_obj = build_segment_object(cb->env, ctx, i, cb->marshal);
        cb->env->CallVoidMethod(cb->callback_obj, cb->on_segment_method, seg_obj);
        cb->env->DeleteLocalRef(seg_obj);
        if (cb->env->ExceptionCheck()) {
            cb->env->ExceptionClear();
            break;
        }
    }
    cb->last_reported_count = total;
}

bool whisper_abort_trampoline(void * /*user_data*/) {
    return g_cancel_requested.load(std::memory_order_relaxed);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_initContext(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring model_path,
        jboolean use_flash_attn,
        jint dtw_preset) {
    if (model_path == nullptr) {
        return 0L;
    }
    const char * path_cstr = env->GetStringUTFChars(model_path, nullptr);
    if (path_cstr == nullptr) {
        return 0L;
    }

    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;

    // In whisper.cpp, flash_attn = true silently disables dtw_token_timestamps,
    // so keep them strictly mutually exclusive.
    if (dtw_preset > 0) {
        cparams.flash_attn = false;
        cparams.dtw_token_timestamps = true;
        switch (dtw_preset) {
            case 1:
                cparams.dtw_aheads_preset = WHISPER_AHEADS_TINY;
                break;
            case 2:
                cparams.dtw_aheads_preset = WHISPER_AHEADS_BASE;
                break;
            default:
                cparams.dtw_aheads_preset = WHISPER_AHEADS_SMALL;
                break;
        }
    } else {
        cparams.flash_attn = (use_flash_attn == JNI_TRUE);
        cparams.dtw_token_timestamps = false;
    }

    LOGI("Initializing whisper.cpp context: %s (flash_attn=%d, dtw_preset=%d)",
         path_cstr,
         cparams.flash_attn ? 1 : 0,
         static_cast<int>(dtw_preset));

    struct whisper_context * ctx = whisper_init_from_file_with_params(path_cstr, cparams);
    env->ReleaseStringUTFChars(model_path, path_cstr);

    if (ctx == nullptr) {
        LOGE("whisper_init_from_file_with_params returned null");
        return 0L;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT jboolean JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_isMultilingual(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong context_ptr) {
    if (context_ptr == 0L) {
        return JNI_FALSE;
    }
    auto * ctx = reinterpret_cast<struct whisper_context *>(context_ptr);
    return whisper_is_multilingual(ctx) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jobjectArray JNICALL
Java_com_yourorg_appname_core_lyrics_WhisperNative_transcribe(
        JNIEnv * env,
        jobject /*thiz*/,
        jlong context_ptr,
        jfloatArray samples_array,
        jstring language_str,
        jint num_threads,
        jboolean music_mode,
        jboolean translate_to_english,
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

    std::string lang_copy;
    const char * lang_cstr = "auto";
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

    SegmentMarshalCache marshal;
    marshal.segment_cls = segment_cls;
    marshal.segment_ctor = env->GetMethodID(
            segment_cls, "<init>", "(JJLjava/lang/String;Ljava/util/List;)V");
    marshal.token_cls = env->FindClass("com/yourorg/appname/core/lyrics/RawWhisperToken");
    marshal.token_ctor = env->GetMethodID(
            marshal.token_cls, "<init>", "(Ljava/lang/String;JJJZ)V");
    marshal.list_cls = env->FindClass("java/util/ArrayList");
    marshal.list_ctor = env->GetMethodID(marshal.list_cls, "<init>", "(I)V");
    marshal.list_add = env->GetMethodID(marshal.list_cls, "add", "(Ljava/lang/Object;)Z");
    marshal.eot_token = whisper_token_eot(ctx);

    struct whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.print_progress = false;
    wparams.print_realtime = false;
    wparams.print_special = false;
    wparams.print_timestamps = false;
    wparams.translate = (translate_to_english == JNI_TRUE);
    // The model is cached across projects, silence-separated chunks and translation passes.
    // Reset the decoder prompt for each independent input, keeping the loaded weights.
    wparams.no_context = true;
    wparams.no_timestamps = false;
    wparams.token_timestamps = true;
    wparams.n_threads = num_threads > 0 ? num_threads : 2;
    wparams.language = lang_cstr;
    if (music_mode == JNI_TRUE) {
        // Relax silence/confidence thresholds so vocals over piano/beats aren't suppressed.
        wparams.no_speech_thold = 0.85f;
        wparams.logprob_thold = -1.5f;
    }

    CallbackContext cb_ctx;
    cb_ctx.env = env;
    cb_ctx.callback_obj = progress_callback;
    cb_ctx.marshal = marshal;
    cb_ctx.last_reported_count = 0;

    if (progress_callback != nullptr) {
        jclass cb_cls = env->GetObjectClass(progress_callback);
        cb_ctx.on_progress_method = env->GetMethodID(cb_cls, "onProgress", "(I)V");
        cb_ctx.on_segment_method = env->GetMethodID(
                cb_cls,
                "onSegment",
                "(Lcom/yourorg/appname/core/lyrics/RawWhisperSegment;)V");
        env->DeleteLocalRef(cb_cls);

        if (cb_ctx.on_progress_method != nullptr) {
            wparams.progress_callback = whisper_progress_trampoline;
            wparams.progress_callback_user_data = &cb_ctx;
        }
        if (cb_ctx.on_segment_method != nullptr) {
            wparams.new_segment_callback = whisper_new_segment_trampoline;
            wparams.new_segment_callback_user_data = &cb_ctx;
        }
    }
    wparams.abort_callback = whisper_abort_trampoline;
    wparams.abort_callback_user_data = nullptr;

    LOGI("Running whisper_full on %d samples (lang=%s, threads=%d, music_mode=%d, translate=%d)",
         static_cast<int>(n_samples),
         wparams.language,
         wparams.n_threads,
         music_mode == JNI_TRUE ? 1 : 0,
         wparams.translate ? 1 : 0);

    const int rc = whisper_full(ctx, wparams, samples_ptr, static_cast<int>(n_samples));
    env->ReleaseFloatArrayElements(samples_array, samples_ptr, JNI_ABORT);

    if (rc != 0 || g_cancel_requested.load(std::memory_order_relaxed)) {
        LOGI("whisper_full stopped (rc=%d, cancelled=%d)", rc, g_cancel_requested.load() ? 1 : 0);
        env->DeleteLocalRef(marshal.list_cls);
        env->DeleteLocalRef(marshal.token_cls);
        return env->NewObjectArray(0, segment_cls, nullptr);
    }

    const int n_segments = whisper_full_n_segments(ctx);
    jobjectArray result_array = env->NewObjectArray(n_segments, segment_cls, nullptr);
    for (int i = 0; i < n_segments; ++i) {
        jobject seg_obj = build_segment_object(env, ctx, i, marshal);
        env->SetObjectArrayElement(result_array, i, seg_obj);
        env->DeleteLocalRef(seg_obj);
    }

    env->DeleteLocalRef(marshal.list_cls);
    env->DeleteLocalRef(marshal.token_cls);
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
