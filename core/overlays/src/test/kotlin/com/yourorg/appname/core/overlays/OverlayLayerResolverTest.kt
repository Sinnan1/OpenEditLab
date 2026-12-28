package com.yourorg.appname.core.overlays

import com.yourorg.appname.core.model.ImageOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLayerResolverTest {

    @Test
    fun filtersByHalfOpenTimeWindowAndSortsByZIndexThenId() {
        val overlays = listOf(
            ImageOverlay(id = "top", sourceUri = "file:///t.png", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 5),
            ImageOverlay(id = "b", sourceUri = "file:///b.png", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 1),
            ImageOverlay(id = "a", sourceUri = "file:///a.png", startUs = 1_000_000L, endUs = 3_000_000L, zIndex = 1),
            ImageOverlay(id = "hidden", sourceUri = "file:///h.png", startUs = 1_000_000L, endUs = 3_000_000L, opacity = 0f, zIndex = 0),
            ImageOverlay(id = "later", sourceUri = "file:///l.png", startUs = 3_000_000L, endUs = 5_000_000L, zIndex = 0),
        )

        assertTrue(OverlayLayerResolver.resolveActiveImageOverlays(overlays, 999_999L).isEmpty())

        val atStart = OverlayLayerResolver.resolveActiveImageOverlays(overlays, 1_000_000L)
        assertEquals(listOf("a", "b", "top"), atStart.map { it.id })

        val atEndExclusive = OverlayLayerResolver.resolveActiveImageOverlays(overlays, 3_000_000L)
        assertEquals(listOf("later"), atEndExclusive.map { it.id })
    }

    @Test
    fun frameSignatureIsDeterministicAndSensitiveToTransforms() {
        val base = ImageOverlay(
            id = "o1",
            sourceUri = "file:///o1.png",
            startUs = 0L,
            endUs = 2_000_000L,
            xNorm = 0.5f,
            yNorm = 0.5f,
            scale = 0.4f,
            rotationDegrees = 0f,
            opacity = 1f,
            zIndex = 0,
        )

        assertEquals("", OverlayLayerResolver.computeOverlayFrameSignature(emptyList()))

        val sig1 = OverlayLayerResolver.computeOverlayFrameSignature(listOf(base))
        val sig2 = OverlayLayerResolver.computeOverlayFrameSignature(listOf(base.copy()))
        assertEquals(sig1, sig2)

        val sigMoved = OverlayLayerResolver.computeOverlayFrameSignature(listOf(base.copy(xNorm = 0.52f)))
        assertNotEquals(sig1, sigMoved)

        val sigRotated = OverlayLayerResolver.computeOverlayFrameSignature(listOf(base.copy(rotationDegrees = 15f)))
        assertNotEquals(sig1, sigRotated)

        val sigOpacity = OverlayLayerResolver.computeOverlayFrameSignature(listOf(base.copy(opacity = 0.6f)))
        assertNotEquals(sig1, sigOpacity)
    }

    @Test
    fun frameSignatureInvalidatesWhenImageTransitionsFromMissingToLoaded() {
        val overlay = ImageOverlay(
            id = "o1",
            sourceUri = "file:///photo.png",
            startUs = 0L,
            endUs = 3_000_000L,
        )

        val sigUnloaded = OverlayLayerResolver.computeOverlayFrameSignature(
            activeImages = listOf(overlay),
            imageBitmapTokens = mapOf(overlay.sourceUri to 0),
        )
        val sigLoaded = OverlayLayerResolver.computeOverlayFrameSignature(
            activeImages = listOf(overlay),
            imageBitmapTokens = mapOf(overlay.sourceUri to 12345),
        )
        val sigReloaded = OverlayLayerResolver.computeOverlayFrameSignature(
            activeImages = listOf(overlay),
            imageBitmapTokens = mapOf(overlay.sourceUri to 67890),
        )

        assertNotEquals(sigUnloaded, sigLoaded)
        assertNotEquals(sigLoaded, sigReloaded)
        assertEquals(
            sigLoaded,
            OverlayLayerResolver.computeOverlayFrameSignature(
                activeImages = listOf(overlay),
                imageBitmapTokens = mapOf(overlay.sourceUri to 12345),
            ),
        )
    }

    @Test
    fun inSampleSizeDownsamplesLargeImages() {
        assertEquals(1, OverlayBitmapCache.computeInSampleSize(800, 600, 1280))
        assertEquals(2, OverlayBitmapCache.computeInSampleSize(3000, 2000, 1280))
        assertEquals(4, OverlayBitmapCache.computeInSampleSize(6000, 4000, 1280))
    }
}
