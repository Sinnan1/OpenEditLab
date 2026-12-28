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
