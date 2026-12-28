package com.yourorg.appname.core.overlays

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.yourorg.appname.core.model.ImageOverlay
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Thread-safe holder for live in-progress overlay transform edits (drag, pinch, rotate, opacity)
 * so preview gestures update GPU frames smoothly without rebuilding the Media3 `Composition`.
 */
class LiveOverlayTransformHolder {
    private val overrideRef = AtomicReference<ImageOverlay?>(null)

    fun setOverride(overlay: ImageOverlay?) {
        overrideRef.set(overlay)
    }

    fun getOverride(): ImageOverlay? = overrideRef.get()

    fun applyTo(overlays: List<ImageOverlay>): List<ImageOverlay> {
        val override = overrideRef.get() ?: return overlays
        val index = overlays.indexOfFirst { it.id == override.id }
        if (index == -1) return overlays
        return overlays.toMutableList().apply { this[index] = override }
    }
}

/**
 * Shared GPU-composited [BitmapOverlay] rendering active [ImageOverlay] layers onto
 * a reusable full-canvas bitmap matching the composition output resolution.
 *
 * Uses [OverlayLayerResolver.computeOverlayFrameSignature] to skip redundant Canvas redraws
 * and GPU texture uploads when consecutive frames are visually identical.
 *
 * Step 9B plugs `TextOverlay` and `LyricCue` drawing straight into [renderAdditionalLayers].
 */
@OptIn(UnstableApi::class)
open class TimelineBitmapOverlay(
    private val imageOverlaysProvider: () -> List<ImageOverlay>,
    private val bitmapCache: OverlayBitmapCache,
    private var canvasWidth: Int,
    private var canvasHeight: Int,
) : BitmapOverlay() {

    private var emptyBitmap: Bitmap? = null
    private var canvasBitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var lastSignature: String? = null
    private var lastSizeKey: Long = 0L

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destRect = RectF()

    override fun configure(videoFrameSize: Size) {
        super.configure(videoFrameSize)
        if (videoFrameSize.width > 0 && videoFrameSize.height > 0) {
            canvasWidth = videoFrameSize.width
            canvasHeight = videoFrameSize.height
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val overlays = imageOverlaysProvider()
        val activeImages = OverlayLayerResolver.resolveActiveImageOverlays(
            overlays = overlays,
            presentationTimeUs = presentationTimeUs,
        )

        if (activeImages.isEmpty() && !hasAdditionalLayersAt(presentationTimeUs)) {
            lastSignature = ""
            return obtainEmptyBitmap()
        }

        val width = canvasWidth.coerceAtLeast(1)
        val height = canvasHeight.coerceAtLeast(1)
        val sizeKey = (width.toLong() shl 32) or (height.toLong() and 0xFFFFFFFFL)
        val signature = buildString {
            append(width).append('x').append(height).append('#')
            append(OverlayLayerResolver.computeOverlayFrameSignature(activeImages))
            val extraSig = computeAdditionalLayersSignature(presentationTimeUs)
            if (extraSig.isNotEmpty()) {
                append("##").append(extraSig)
            }
        }

        val existing = canvasBitmap
        if (existing != null && !existing.isRecycled && sizeKey == lastSizeKey && signature == lastSignature) {
            return existing
        }

        val target = obtainCanvasBitmap(width, height, sizeKey)
        target.eraseColor(Color.TRANSPARENT)
        val targetCanvas = canvas ?: Canvas(target).also { canvas = it }

        for (overlay in activeImages) {
            drawImageOverlay(targetCanvas, width, height, overlay)
        }
        renderAdditionalLayers(targetCanvas, width, height, presentationTimeUs)

        lastSignature = signature
        lastSizeKey = sizeKey
        return target
    }

    /** Hook for Step 9B to check whether text/lyric layers are active at [presentationTimeUs]. */
    protected open fun hasAdditionalLayersAt(presentationTimeUs: Long): Boolean = false

    /** Hook for Step 9B to extend the frame cache signature for text/lyric layers. */
    protected open fun computeAdditionalLayersSignature(presentationTimeUs: Long): String = ""

    /** Hook for Step 9B to draw text and lyric layers on top of image overlays. */
    protected open fun renderAdditionalLayers(
        canvas: Canvas,
        width: Int,
        height: Int,
        presentationTimeUs: Long,
    ) {
        // Intentionally empty in Step 9A.
    }

    private fun drawImageOverlay(
        targetCanvas: Canvas,
        width: Int,
        height: Int,
        overlay: ImageOverlay,
    ) {
        val bitmap = bitmapCache.getOrDecode(overlay.sourceUri) ?: return
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return

        val drawWidth = width * overlay.scale.coerceIn(0.05f, 3.0f)
        val drawHeight = drawWidth * (bitmap.height.toFloat() / bitmap.width.toFloat())
        val cx = overlay.xNorm * width
        val cy = overlay.yNorm * height

        drawPaint.alpha = (overlay.opacity.coerceIn(0f, 1f) * 255f).roundToInt()
        destRect.set(-drawWidth / 2f, -drawHeight / 2f, drawWidth / 2f, drawHeight / 2f)

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx, cy)
        if (overlay.rotationDegrees != 0f) {
            targetCanvas.rotate(overlay.rotationDegrees)
        }
        targetCanvas.drawBitmap(bitmap, null, destRect, drawPaint)
        targetCanvas.restoreToCount(saveCount)
    }

    private fun obtainEmptyBitmap(): Bitmap {
        val current = emptyBitmap
        if (current != null && !current.isRecycled) return current
        return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.TRANSPARENT)
            emptyBitmap = it
        }
    }

    private fun obtainCanvasBitmap(width: Int, height: Int, sizeKey: Long): Bitmap {
        val current = canvasBitmap
        if (current != null && !current.isRecycled && lastSizeKey == sizeKey) {
            return current
        }
        if (current != null && !current.isRecycled) {
            current.recycle()
        }
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        canvasBitmap = created
        canvas = Canvas(created)
        return created
    }

    override fun release() {
        super.release()
        canvas = null
        canvasBitmap?.let { if (!it.isRecycled) it.recycle() }
        canvasBitmap = null
        emptyBitmap?.let { if (!it.isRecycled) it.recycle() }
        emptyBitmap = null
        lastSignature = null
    }
}
