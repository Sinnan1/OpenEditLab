package com.yourorg.appname.core.model

import java.util.Locale

/**
 * Pure Kotlin SubRip (`.srt`) parser and formatter for offline lyric import/export.
 */
object SrtParser {
    private val TIME_RANGE_REGEX = Regex(
        """(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""",
    )

    fun parse(srtText: String): List<LyricCue> {
        val normalized = srtText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (normalized.isEmpty()) return emptyList()

        val blocks = normalized.split(Regex("\n\\s*\n"))
        val cues = mutableListOf<LyricCue>()
        var nextIndex = 1

        for (block in blocks) {
            val lines = block.lines().map { it.trimEnd() }
            val timingLineIndex = lines.indexOfFirst { TIME_RANGE_REGEX.containsMatchIn(it) }
            if (timingLineIndex == -1) continue

            val match = TIME_RANGE_REGEX.find(lines[timingLineIndex]) ?: continue
            val startUs = toMicroseconds(
                hours = match.groupValues[1].toLong(),
                minutes = match.groupValues[2].toLong(),
                seconds = match.groupValues[3].toLong(),
                millis = match.groupValues[4].toLong(),
            )
            val endUs = toMicroseconds(
                hours = match.groupValues[5].toLong(),
                minutes = match.groupValues[6].toLong(),
                seconds = match.groupValues[7].toLong(),
                millis = match.groupValues[8].toLong(),
            ).coerceAtLeast(startUs)

            val text = lines
                .drop(timingLineIndex + 1)
                .joinToString("\n") { it.trim() }
                .trim()
            if (text.isEmpty()) continue

            cues += LyricCue(
                id = "srt-${nextIndex++}",
                text = text,
                startUs = startUs,
                endUs = endUs,
            )
        }
        return cues
    }

    fun format(cues: List<LyricCue>): String = buildString {
        cues.forEachIndexed { index, cue ->
            if (index > 0) append("\n\n")
            append(index + 1)
            append('\n')
            append(formatTimestamp(cue.startUs))
            append(" --> ")
            append(formatTimestamp(cue.endUs.coerceAtLeast(cue.startUs)))
            append('\n')
            append(cue.text.trim())
        }
    }

    private fun toMicroseconds(
        hours: Long,
        minutes: Long,
        seconds: Long,
        millis: Long,
    ): Long = ((hours * 3600L + minutes * 60L + seconds) * 1_000L + millis) * 1_000L

    private fun formatTimestamp(timeUs: Long): String {
        val totalMs = (timeUs.coerceAtLeast(0L) / 1_000L)
        val millis = totalMs % 1_000L
        val totalSec = totalMs / 1_000L
        val seconds = totalSec % 60L
        val totalMin = totalSec / 60L
        val minutes = totalMin % 60L
        val hours = totalMin / 60L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }
}
