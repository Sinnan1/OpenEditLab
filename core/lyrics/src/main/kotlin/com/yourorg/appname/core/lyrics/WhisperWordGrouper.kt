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
 * monotonically timed [LyricWord] and [LyricCue] entries.
 */
object WhisperWordGrouper {

    fun groupSegments(segments: List<RawWhisperSegment>): List<LyricCue> {
        val cues = mutableListOf<LyricCue>()
        var cueIndex = 1

        for (segment in segments) {
            val cueStartUs = segment.startUs.coerceAtLeast(0L)
            val cueEndUs = segment.endUs.coerceAtLeast(cueStartUs)
            val words = mergeTokensIntoWords(segment.tokens, cueStartUs, cueEndUs)

            val cueText = if (words.isNotEmpty()) {
                words.joinToString(" ") { it.text }.trim()
            } else {
                segment.text.trim()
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

            // Skip Whisper bracketed metadata tags like [_BEG_], [MUSIC], etc.
            val trimmed = raw.trim()
            if (isSpecialMarkerText(trimmed)) continue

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

    private fun isSpecialMarkerText(trimmed: String): Boolean =
        trimmed.startsWith("[_") && trimmed.endsWith("]")
}
