package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class BuiltInEffectRegistryTest {

    @Test
    fun specsHaveUniqueIdsAndValidGles30Shaders() {
        val specs = BuiltInEffectRegistry.listSpecs()
        assertEquals(10, specs.size)

        val uniqueIds = specs.map { it.id }.toSet()
        assertEquals(specs.size, uniqueIds.size)

        for (spec in specs) {
            assertTrue("Blank displayName for ${spec.id}", spec.displayName.isNotBlank())
            assertTrue("Blank category for ${spec.id}", spec.category.isNotBlank())
            assertTrue("defaultIntensity out of range for ${spec.id}", spec.defaultIntensity in 0f..1f)

            val src = spec.fragmentShaderSource
            assertTrue("Missing #version 300 es in ${spec.id}", src.contains("#version 300 es"))
            assertTrue("Missing uTexSampler in ${spec.id}", src.contains("uTexSampler"))
            assertTrue("Missing uIntensity in ${spec.id}", src.contains("uIntensity"))
            assertTrue("Missing uTimeSec in ${spec.id}", src.contains("uTimeSec"))
            assertTrue("Missing uTexelSize in ${spec.id}", src.contains("uTexelSize"))
        }

        assertNotNull(BuiltInEffectRegistry.findSpec("bw_film"))
        assertNull(BuiltInEffectRegistry.findSpec("non_existent_effect"))
    }

    @Test
    fun shaderEffectIsNoOpRespectsSkipWhenZero() {
        val holder = LiveEffectHolder(initialIntensity = 0f)
        val exportEffect = BuiltInEffectRegistry.createEffect(
            effectId = "bw_film",
            intensityProvider = holder.provider(),
            skipWhenZero = true,
        ) as ShaderEffect
        val liveEffect = BuiltInEffectRegistry.createEffect(
            effectId = "bw_film",
            intensityProvider = holder.provider(),
            skipWhenZero = false,
        ) as ShaderEffect

        // At 0%: export skips, live preview stays active
        assertTrue(exportEffect.isNoOp(1080, 1920))
        assertFalse(liveEffect.isNoOp(1080, 1920))

        // At >0%: neither skips
        holder.update(0.75f)
        assertFalse(exportEffect.isNoOp(1080, 1920))
        assertFalse(liveEffect.isNoOp(1080, 1920))

        // Clamped within 0..1
        holder.update(2.5f)
        assertEquals(1f, holder.current)
        holder.update(-0.5f)
        assertEquals(0f, holder.current)
        assertTrue(exportEffect.isNoOp(1080, 1920))
    }
}
