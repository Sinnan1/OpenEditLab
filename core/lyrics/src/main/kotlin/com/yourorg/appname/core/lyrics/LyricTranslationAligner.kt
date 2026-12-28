package com.yourorg.appname.core.lyrics

import com.yourorg.appname.core.model.LyricCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin timestamp aligner mapping translated English cues from a Whisper `translate = true`
 * pass onto existing original-language [LyricCue]s without touching original text or word timings.
 */
object LyricTranslationAligner {

    /** Maximum midpoint distance when falling back for slightly drifted segment boundaries. */
    const val MAX_MIDPOINT_FALLBACK_US: Long = 1_500_000L

    /** Only fresh bilingual passes may adjust boundaries. Never retime existing captions. */
    fun alignGeneratedCues(
        originalCues: List<LyricCue>,
        translatedCues: List<LyricCue>,
    ): List<LyricCue> {
        val aligned = alignTranslationsToOriginalCues(originalCues, translatedCues).toMutableList()
        for (i in 1 until aligned.size) {
            val left = aligned[i - 1]
            val right = aligned[i]
            if (left.endUs != right.startUs || right.words.isEmpty()) continue
            val english = left.translatedText ?: continue
            if (right.translatedText.isNullOrBlank() || !endsSentence(english)) continue
            val split = left.words.indexOfLast { endsSentence(it.text) } + 1
            if (split !in 1 until left.words.size) continue
            if (left.words.count { endsSentence(it.text) } != english.split(' ').count(::endsSentence)) continue

            // Whisper sometimes puts the next sentence's opening words at the end
            // of a segment. Keep their original karaoke times with the next line.
            val boundary = left.words[split].startUs
            if (boundary <= left.startUs || left.endUs - boundary !in 1L..MAX_MIDPOINT_FALLBACK_US) continue
            val first = left.words.take(split)
            val second = left.words.drop(split) + right.words
            aligned[i - 1] = left.copy(
                text = first.joinToString(" ") { it.text }, words = first, endUs = boundary,
            )
            aligned[i] = right.copy(
                text = second.joinToString(" ") { it.text }, words = second, startUs = boundary,
            )
        }
        return aligned
    }

    private fun endsSentence(text: String): Boolean =
        text.lastOrNull()?.let { it in ".!?。！？؟۔" } == true

    fun alignTranslationsToOriginalCues(
        originalCues: List<LyricCue>,
        translatedCues: List<LyricCue>,
    ): List<LyricCue> {
        if (originalCues.isEmpty()) return emptyList()
        val usableTranslations = translatedCues
            .filter { it.text.isNotBlank() }
            .sortedBy { it.startUs }
        if (usableTranslations.isEmpty()) return originalCues

        val buckets = Array<MutableList<LyricCue>>(originalCues.size) { mutableListOf() }

        for (translated in usableTranslations) {
            var bestIndex = -1
            var bestOverlapUs = 0L

            for (i in originalCues.indices) {
                val orig = originalCues[i]
                val overlapStart = max(orig.startUs, translated.startUs)
                val overlapEnd = min(orig.endUs, translated.endUs)
                val overlapUs = (overlapEnd - overlapStart).coerceAtLeast(0L)
                if (overlapUs > bestOverlapUs) {
                    bestOverlapUs = overlapUs
                    bestIndex = i
                }
            }

            if (bestIndex == -1) {
                // Boundary drift fallback: pick nearest cue midpoint within 1.5s.
                val transMidUs = midpointUs(translated)
                var bestDistUs = Long.MAX_VALUE
                for (i in originalCues.indices) {
                    val distUs = abs(midpointUs(originalCues[i]) - transMidUs)
                    if (distUs <= MAX_MIDPOINT_FALLBACK_US && distUs < bestDistUs) {
                        bestDistUs = distUs
                        bestIndex = i
                    }
                }
            }

            if (bestIndex >= 0) {
                buckets[bestIndex].add(translated)
            }
        }

        return originalCues.mapIndexed { index, orig ->
            val matched = buckets[index]
            if (matched.isEmpty()) {
                orig
            } else {
                val joined = matched
                    .sortedBy { it.startUs }
                    .joinToString(" ") { it.text.trim() }
                    .trim()
                orig.copy(translatedText = joined.ifEmpty { null })
            }
        }
    }

    private fun midpointUs(cue: LyricCue): Long = cue.startUs + ((cue.endUs - cue.startUs) / 2L)
}
