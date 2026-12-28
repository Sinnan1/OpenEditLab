package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.TextBackgroundConfig
import com.yourorg.appname.core.model.TextCase
import com.yourorg.appname.core.model.TextOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextStyleGeometryTest {

    @Test
    fun applyTextCaseTransformsAllModes() {
        assertEquals("HeLLo woRLD", TextStyleGeometry.applyTextCase("HeLLo woRLD", TextCase.NORMAL))
        assertEquals("HELLO WORLD", TextStyleGeometry.applyTextCase("HeLLo woRLD", TextCase.UPPERCASE))
        assertEquals("hello world", TextStyleGeometry.applyTextCase("HeLLo woRLD", TextCase.LOWERCASE))
        assertEquals("Hello  World", TextStyleGeometry.applyTextCase("heLLo  woRLD", TextCase.TITLE))
    }

    @Test
    fun computeShadowOffsetConvertsPolarAnglesToScreenDownCoords() {
        val (dx0, dy0) = TextStyleGeometry.computeShadowOffset(10f, 0f)
        assertEquals(10f, dx0, 0.001f)
        assertEquals(0f, dy0, 0.001f)

        val (dx45, dy45) = TextStyleGeometry.computeShadowOffset(10f, 45f)
        assertEquals(7.071f, dx45, 0.01f)
        assertEquals(7.071f, dy45, 0.01f)

        val (dx90, dy90) = TextStyleGeometry.computeShadowOffset(10f, 90f)
        assertEquals(0f, dx90, 0.001f)
        assertEquals(10f, dy90, 0.001f)

        val (dxNeg90, dyNeg90) = TextStyleGeometry.computeShadowOffset(10f, -90f)
        assertEquals(0f, dxNeg90, 0.001f)
        assertEquals(-10f, dyNeg90, 0.001f)
    }

    @Test
    fun computeCurveArcGeometryHandlesStraightPositiveAndNegativeCurves() {
        assertNull(TextStyleGeometry.computeCurveArcGeometry(300f, 0f))
        assertNull(TextStyleGeometry.computeCurveArcGeometry(300f, 0.005f))
        assertNull(TextStyleGeometry.computeCurveArcGeometry(0f, 0.5f))

        val archDown = TextStyleGeometry.computeCurveArcGeometry(400f, 0.5f)
        assertNotNull(archDown)
        assertTrue(archDown!!.archDown)
        assertEquals(150f, archDown.sweepDegrees, 0.01f)
        assertTrue(archDown.radius > 0f)

        val archUp = TextStyleGeometry.computeCurveArcGeometry(400f, -0.5f)
        assertNotNull(archUp)
        assertFalse(archUp!!.archDown)
        assertEquals(150f, archUp.sweepDegrees, 0.01f)
        assertEquals(archDown.radius, archUp.radius, 0.01f)
    }

    @Test
    fun resolveEffectiveBackgroundMigratesLegacyBackgroundColor() {
        val disabled = TextOverlay(
            id = "t1",
            text = "None",
            startUs = 0L,
            endUs = 1_000_000L,
            backgroundColorArgb = 0x00000000L,
            background = TextBackgroundConfig(enabled = false),
        )
        assertFalse(TextStyleGeometry.resolveEffectiveBackground(disabled).enabled)

        val legacy = TextOverlay(
            id = "t2",
            text = "Legacy",
            startUs = 0L,
            endUs = 1_000_000L,
            backgroundColorArgb = 0xCC112233L,
            background = TextBackgroundConfig(enabled = false),
        )
        val migrated = TextStyleGeometry.resolveEffectiveBackground(legacy)
        assertTrue(migrated.enabled)
        assertEquals(0xCC112233L, migrated.colorArgb)
        assertEquals(0xCC / 255f, migrated.opacity, 0.01f)

        val explicit = TextOverlay(
            id = "t3",
            text = "Explicit",
            startUs = 0L,
            endUs = 1_000_000L,
            backgroundColorArgb = 0xCC112233L,
            background = TextBackgroundConfig(
                enabled = true,
                colorArgb = 0xFF445566L,
                opacity = 0.5f,
                cornerRadius = 20f,
                paddingH = 30f,
                paddingV = 15f,
            ),
        )
        assertEquals(explicit.background, TextStyleGeometry.resolveEffectiveBackground(explicit))
    }
}
