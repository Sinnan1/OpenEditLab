package com.yourorg.appname.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtParserTest {

    @Test
    fun parseAndFormatRoundTrip() {
        val cues = listOf(
            LyricCue(id = "1", text = "First line", startUs = 1_250_000L, endUs = 3_500_000L),
            LyricCue(
                id = "2",
                text = "Second line\nwrapped",
                startUs = 61_005_000L,
                endUs = 65_999_000L,
            ),
        )

        val srt = SrtParser.format(cues)
        val parsed = SrtParser.parse(srt)

        assertEquals(2, parsed.size)
        assertEquals("First line", parsed[0].text)
        assertEquals(1_250_000L, parsed[0].startUs)
        assertEquals(3_500_000L, parsed[0].endUs)

        assertEquals("Second line\nwrapped", parsed[1].text)
        assertEquals(61_005_000L, parsed[1].startUs)
        assertEquals(65_999_000L, parsed[1].endUs)
    }

    @Test
    fun handlesBomCrlfAndEmptyInput() {
        assertTrue(SrtParser.parse("   ").isEmpty())

        val input = "\uFEFF1\r\n00:00:00.500 --> 00:00:02.000\r\nSalam\r\n\r\n2\r\n00:00:02,000 --> 00:00:04,000\r\nNamaste\r\n"
        val parsed = SrtParser.parse(input)

        assertEquals(2, parsed.size)
        assertEquals(500_000L, parsed[0].startUs)
        assertEquals("Salam", parsed[0].text)
        assertEquals("Namaste", parsed[1].text)
    }
}
