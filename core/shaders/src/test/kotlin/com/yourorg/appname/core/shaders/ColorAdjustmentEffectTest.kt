package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.model.AdjustmentParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class ColorAdjustmentEffectTest {

    @Test
    fun adjustmentParamsNeutralDetection() {
        assertTrue(AdjustmentParams().isNeutral())
        assertFalse(AdjustmentParams(exposure = 0.01f).isNeutral())
        assertFalse(AdjustmentParams(contrast = -0.1f).isNeutral())
        assertFalse(AdjustmentParams(saturation = 0.2f).isNeutral())
        assertFalse(AdjustmentParams(temperature = -0.3f).isNeutral())
        assertFalse(AdjustmentParams(vignette = 0.4f).isNeutral())
    }

    @Test
    fun isNoOpRespectsSkipWhenNeutralFlag() {
        val holder = LiveAdjustmentHolder()

        val exportEffect = ColorAdjustmentEffect(
            paramsProvider = holder.provider(),
            skipWhenNeutral = true,
        )
        val livePreviewEffect = ColorAdjustmentEffect(
            paramsProvider = holder.provider(),
            skipWhenNeutral = false,
        )

        // Neutral state: export skips shader pass, live preview keeps it active
        assertTrue(exportEffect.isNoOp(1080, 1920))
        assertFalse(livePreviewEffect.isNoOp(1080, 1920))

        // After non-neutral update: neither skips
        holder.update(AdjustmentParams(exposure = 0.5f))
        assertFalse(exportEffect.isNoOp(1080, 1920))
        assertFalse(livePreviewEffect.isNoOp(1080, 1920))

        // After reset: export skips again, live preview stays active
        holder.reset()
        assertEquals(AdjustmentParams(), holder.current)
        assertTrue(exportEffect.isNoOp(1080, 1920))
        assertFalse(livePreviewEffect.isNoOp(1080, 1920))
    }
}
