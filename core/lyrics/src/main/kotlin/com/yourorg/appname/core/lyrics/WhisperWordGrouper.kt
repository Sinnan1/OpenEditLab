package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricWord

/** Raw token payload emitted by the native `whisper.cpp` JNI bridge. */
data class RawWhisperToken(
    val text: String,
    val t0Us: Long,
    val t1Us: Long,
    val tDtwUs: Long,
    val isSpecial: Boolean,
)

/** Raw segment payload emitted by the native `whisper.cpp` JNI bridge. */
data class RawWhisperSegment(
    val startUs: Long,
    val endUs: Long,
    val text: String,
    val tokens: List<RawWhisperToken>,
)

/**
 * Pure Kotlin converter that merges Whisper BPE sub-word tokens into clean,
 * monotonically timed [LyricWord] and [LyricCue] entries while stripping
 * non-speech hallucination markers (`[BLANK_AUDIO]`, `[MUSIC]`, `(silence)`, etc.).
 */
object WhisperWordGrouper {

    private val STANDALONE_BRACKET_MARKER = Regex("^\\[[^\\]]+\\]$")
    private val STANDALONE_PAREN_MARKER = Regex("^\\([^\\)]+\\)$")
    private val INLINE_NON_SPEECH_MARKER = Regex(
        "\\[(?:_[^\\]]+|BLANK_AUDIO|MUSIC|APPLAUSE|LAUGHTER|SILENCE|NOISE|INAUDIBLE|SINGING|HUMMING|BELL|BEEPING|GASP|SIGH|GROAN|COUGH|SNEEZE|SNORT|CHUCKLE|CHEERING|CLAPPING|FOOTSTEPS|WIND|RAIN)\\]|" +
            "\\((?:blank audio|silence|music|applause|laughter|noise|inaudible|singing|humming|cough|sigh|gasp|cheering|clapping)\\)",
        RegexOption.IGNORE_CASE,
    )

    private val KNOWN_NON_SPEECH_WORDS = setOf(
        "blank_audio",
        "blank audio",
        "music",
        "applause",
        "laughter",
        "silence",
        "noise",
        "inaudible",
        "singing",
        "humming",
        "cheering",
        "clapping",
        "cough",
        "sigh",
        "gasp",
        "groan",
        "sneeze",
        "snort",
        "chuckle",
        "bell",
        "beeping",
        "footsteps",
        "wind",
        "rain",
    )

    fun groupSegments(segments: List<RawWhisperSegment>): List<LyricCue> {
        val cues = mutableListOf<LyricCue>()
        var cueIndex = 1

        for (segment in segments) {
            val cueStartUs = segment.startUs.coerceAtLeast(0L)
            val cueEndUs = segment.endUs.coerceAtLeast(cueStartUs)
            val rawWords = mergeTokensIntoWords(segment.tokens, cueStartUs, cueEndUs)
            val words = rawWords.filterNot { isNonSpeechMarkerWord(it.text) }

            val cueText = if (rawWords.isNotEmpty()) {
                stripInlineMarkers(words.joinToString(" ") { it.text })
            } else {
                stripInlineMarkers(segment.text)
            }
            if (cueText.isEmpty()) continue

            cues += LyricCue(
                id = "whisper-${cueIndex++}",
                text = cueText,
                startUs = cueStartUs,
                endUs = cueEndUs,
                words = words,
            )
        }
        return cues
    }

    private fun mergeTokensIntoWords(
        tokens: List<RawWhisperToken>,
        cueStartUs: Long,
        cueEndUs: Long,
    ): List<LyricWord> {
        val usable = tokens.filter { token ->
            !token.isSpecial && token.text.isNotEmpty()
        }
        if (usable.isEmpty()) return emptyList()

        val result = mutableListOf<LyricWord>()
        var currentText = StringBuilder()
        var currentStartUs = cueStartUs
        var currentEndUs = cueStartUs
        var hasWord = false

        fun flushWord() {
            val text = currentText.toString().trim()
            if (text.isNotEmpty()) {
                val prevEnd = result.lastOrNull()?.endUs ?: cueStartUs
                val clampedStart = currentStartUs.coerceIn(prevEnd, cueEndUs)
                val clampedEnd = currentEndUs.coerceIn(clampedStart, cueEndUs)
                result += LyricWord(
                    text = text,
                    startUs = clampedStart,
                    endUs = clampedEnd,
                )
            }
            currentText = StringBuilder()
            hasWord = false
        }

        for (token in usable) {
            val raw = token.text
            if (raw.isBlank()) {
                if (hasWord) flushWord()
                continue
            }

            // Skip standalone Whisper metadata/non-speech tokens like [_BEG_], [MUSIC], [BLANK_AUDIO]
            val trimmed = raw.trim()
            if (isNonSpeechMarkerWord(trimmed)) continue

            val startsNewWord = !hasWord || raw.startsWith(' ') || raw.startsWith('\u2581')
            val cleanPiece = trimmed.trimStart('\u2581')

            val tokenStartUs = preferredStartUs(token, cueStartUs, cueEndUs)
            val tokenEndUs = preferredEndUs(token, tokenStartUs, cueEndUs)

            if (startsNewWord && hasWord) {
                flushWord()
            }

            if (!hasWord) {
                currentStartUs = tokenStartUs
                currentEndUs = tokenEndUs
                hasWord = true
            } else {
                currentEndUs = maxOf(currentEndUs, tokenEndUs)
            }
            currentText.append(cleanPiece)
        }

        if (hasWord) flushWord()
        return result
    }

    private fun preferredStartUs(
        token: RawWhisperToken,
        cueStartUs: Long,
        cueEndUs: Long,
    ): Long {
        val candidate = if (token.tDtwUs >= 0L) token.tDtwUs else token.t0Us
        return candidate.coerceIn(cueStartUs, cueEndUs)
    }

    private fun preferredEndUs(
        token: RawWhisperToken,
        startUs: Long,
        cueEndUs: Long,
    ): Long {
        val candidate = when {
            token.t1Us >= startUs -> token.t1Us
            token.tDtwUs >= startUs -> token.tDtwUs
            else -> startUs
        }
        return candidate.coerceIn(startUs, cueEndUs)
    }

    internal fun isNonSpeechMarkerWord(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("[_") && trimmed.endsWith("]")) return true
        if (STANDALONE_BRACKET_MARKER.matches(trimmed)) {
            val inner = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
            return inner.startsWith("_") || inner in KNOWN_NON_SPEECH_WORDS || inner.all { it.isUpperCase() || it == '_' || it == ' ' }
        }
        if (STANDALONE_PAREN_MARKER.matches(trimmed)) {
            val inner = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
            return inner in KNOWN_NON_SPEECH_WORDS
        }
        return false
    }

    internal fun stripInlineMarkers(text: String): String {
        val stripped = INLINE_NON_SPEECH_MARKER.replace(text, " ")
        return stripped.replace(Regex("\\s+"), " ").trim()
    }
}
