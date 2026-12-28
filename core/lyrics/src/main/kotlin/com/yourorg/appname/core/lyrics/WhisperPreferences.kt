package com.yourorg.appname.core.lyrics

import android.content.Context

/** Abstraction for persisting offline Whisper model & transcription preferences. */
interface WhisperPreferences {
    var activeModelFileName: String?
    var threadMode: TranscriptionThreadMode
    var skipSilenceGaps: Boolean
    var useAccurateDtw: Boolean
}

/** [WhisperPreferences] backed by Android [android.content.SharedPreferences]. */
class SharedPrefsWhisperPreferences(context: Context) : WhisperPreferences {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    override var activeModelFileName: String?
        get() = prefs.getString(KEY_ACTIVE_MODEL, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().putString(KEY_ACTIVE_MODEL, value).apply()
        }

    override var threadMode: TranscriptionThreadMode
        get() {
            val saved = prefs.getString(KEY_THREAD_MODE, null)
            return TranscriptionThreadMode.entries.firstOrNull { it.name == saved }
                ?: TranscriptionThreadMode.AUTO
        }
        set(value) {
            prefs.edit().putString(KEY_THREAD_MODE, value.name).apply()
        }

    override var skipSilenceGaps: Boolean
        get() = prefs.getBoolean(KEY_SKIP_SILENCE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SKIP_SILENCE, value).apply()
        }

    override var useAccurateDtw: Boolean
        get() = prefs.getBoolean(KEY_USE_DTW, false)
        set(value) {
            prefs.edit().putBoolean(KEY_USE_DTW, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "whisper_prefs"
        private const val KEY_ACTIVE_MODEL = "active_model_file_name"
        private const val KEY_THREAD_MODE = "thread_mode"
        private const val KEY_SKIP_SILENCE = "skip_silence_gaps"
        private const val KEY_USE_DTW = "use_accurate_dtw"
    }
}

/** Simple in-memory implementation for JVM unit tests. */
class InMemoryWhisperPreferences(
    override var activeModelFileName: String? = null,
    override var threadMode: TranscriptionThreadMode = TranscriptionThreadMode.AUTO,
    override var skipSilenceGaps: Boolean = true,
    override var useAccurateDtw: Boolean = false,
) : WhisperPreferences
