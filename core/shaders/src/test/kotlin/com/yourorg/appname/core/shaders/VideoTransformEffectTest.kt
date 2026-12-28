package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.yourorg.appname.core.model.VideoTransform
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class VideoTransformEffectTest {

    @Test
    fun isNoOpHonorsSkipWhenIdentityFlag() {
        val holder = LiveVideoTransformHolder(VideoTransform())

        val exportEffect = VideoTransformEffect(holder.provider(), skipWhenIdentity = true)
        val previewEffect = VideoTransformEffect(holder.provider(), skipWhenIdentity = false)

        assertTrue(exportEffect.isNoOp(720, 1280))
        assertFalse(previewEffect.isNoOp(720, 1280))

        holder.update(VideoTransform(scale = 1.5f))
        assertFalse(exportEffect.isNoOp(720, 1280))
        assertFalse(previewEffect.isNoOp(720, 1280))

        holder.reset()
        assertTrue(exportEffect.isNoOp(720, 1280))

        holder.update(VideoTransform(rotationDegrees = 10f))
        assertFalse(exportEffect.isNoOp(720, 1280))
    }

    @Test
    fun fragmentShaderDeclaresAllRequiredUniforms() {
        val frag = VideoTransformEffect.FRAGMENT_SHADER
        assertTrue(frag.startsWith("#version 300 es"))
        assertTrue(frag.contains("uTexSampler"))
        assertTrue(frag.contains("uScale"))
        assertTrue(frag.contains("uOffset"))
        assertTrue(frag.contains("uRotationRad"))
        assertTrue(frag.contains("uAspect"))
    }
}
