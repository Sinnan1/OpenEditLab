package com.yourorg.appname.core.overlays

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.yourorg.appname.core.model.ImageOverlay
import com.yourorg.appname.core.model.LyricCue
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextOverlay
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Thread-safe holder for live in-progress image overlay transform edits (drag, pinch, rotate, opacity)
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
 * Thread-safe holder for live in-progress [TextOverlay] edits (drag, pinch, rotate, style sliders)
 * so preview gestures update GPU frames smoothly without rebuilding the Media3 `Composition`.
 */
class LiveTextTransformHolder {
    private val overrideRef = AtomicReference<TextOverlay?>(null)

    fun setOverride(overlay: TextOverlay?) {
        overrideRef.set(overlay)
    }

    fun getOverride(): TextOverlay? = overrideRef.get()

    fun applyTo(overlays: List<TextOverlay>): List<TextOverlay> {
        val override = overrideRef.get() ?: return overlays
        val index = overlays.indexOfFirst { it.id == override.id }
        if (index == -1) return overlays
        return overlays.toMutableList().apply { this[index] = override }
    }
}

/**
 * Shared GPU-composited [BitmapOverlay] rendering active layers back-to-front onto
 * a reusable full-canvas bitmap matching the composition output resolution:
 * 1. [ImageOverlay] layers
 * 2. Styled [TextOverlay] layers (with entrance animations & custom fonts)
 * 3. Burned-in kinetic [LyricCue] captions (topmost)
 *
 * Uses deterministic frame signatures to skip redundant Canvas redraws and GPU texture uploads.
 */
@OptIn(UnstableApi::class)
open class TimelineBitmapOverlay(
    private val imageOverlaysProvider: () -> List<ImageOverlay>,
    private val bitmapCache: OverlayBitmapCache,
    private var canvasWidth: Int,
    private var canvasHeight: Int,
    private val textOverlaysProvider: () -> List<TextOverlay> = { emptyList() },
    private val lyricCuesProvider: () -> List<LyricCue> = { emptyList() },
    private val lyricStyleProvider: () -> LyricStyleConfig = { LyricStyleConfig() },
    private val fontRegistry: FontRegistry? = null,
) : BitmapOverlay() {

    private var emptyBitmap: Bitmap? = null
    // Ping-pong pair guarantees each redraw yields a distinct Bitmap reference so Media3 1.11.2
    // BitmapOverlay.getTextureId() always re-uploads to OpenGL without per-frame allocations.
    private val canvasBitmaps = arrayOfNulls<Bitmap>(2)
    private val canvases = arrayOfNulls<Canvas>(2)
    private var activeBufferIndex: Int = 0
    private var lastSignature: String? = null
    private var lastSizeKey: Long = 0L
    private val loggedMissingUris = HashSet<String>()

    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val destRect = RectF()
    private val pillRect = RectF()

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
        val activeTexts = TextAndLyricResolver.resolveActiveTextOverlays(
            overlays = textOverlaysProvider(),
            presentationTimeUs = presentationTimeUs,
        )
        val activeLyric = TextAndLyricResolver.resolveActiveLyric(
            cues = lyricCuesProvider(),
            presentationTimeUs = presentationTimeUs,
        )
        val lyricStyle = lyricStyleProvider()

        val hasAny = activeImages.isNotEmpty() ||
            activeTexts.isNotEmpty() ||
            activeLyric != null ||
            hasAdditionalLayersAt(presentationTimeUs)

        if (!hasAny) {
            lastSignature = ""
            return obtainEmptyBitmap()
        }

        val width = canvasWidth.coerceAtLeast(1)
        val height = canvasHeight.coerceAtLeast(1)
        val sizeKey = (width.toLong() shl 32) or (height.toLong() and 0xFFFFFFFFL)

        // Resolve/decode active image bitmaps BEFORE computing signature so unloaded images
        // never poison lastSignature with an empty cached frame.
        val resolvedBitmaps = if (activeImages.isNotEmpty()) {
            HashMap<String, Bitmap>(activeImages.size)
        } else {
            emptyMap()
        }
        val imageTokens = if (activeImages.isNotEmpty()) {
            HashMap<String, Int>(activeImages.size)
        } else {
            emptyMap()
        }
        var hadMissingImage = false
        if (activeImages.isNotEmpty()) {
            val mutableBitmaps = resolvedBitmaps as MutableMap<String, Bitmap>
            val mutableTokens = imageTokens as MutableMap<String, Int>
            for (overlay in activeImages) {
                val uri = overlay.sourceUri
                if (mutableTokens.containsKey(uri)) continue
                val bmp = bitmapCache.getOrDecode(uri)
                if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                    mutableBitmaps[uri] = bmp
                    mutableTokens[uri] = OverlayBitmapCache.computeBitmapToken(bmp)
                    loggedMissingUris.remove(uri)
                } else {
                    mutableTokens[uri] = 0
                    hadMissingImage = true
                    if (loggedMissingUris.add(uri)) {
                        Log.w(TAG, "Overlay image could not be decoded for frame: $uri")
                    }
                }
            }
        }

        val signature = buildString {
            append(width).append('x').append(height).append('#')
            append(OverlayLayerResolver.computeOverlayFrameSignature(activeImages, imageTokens))
            val textLyricSig = TextAndLyricResolver.computeTextAndLyricSignature(
                activeTexts = activeTexts,
                activeLyric = activeLyric,
                lyricStyle = lyricStyle,
            )
            if (textLyricSig.isNotEmpty()) {
                append("##").append(textLyricSig)
            }
            val extraSig = computeAdditionalLayersSignature(presentationTimeUs)
            if (extraSig.isNotEmpty()) {
                append("###").append(extraSig)
            }
        }

        val existing = canvasBitmaps[activeBufferIndex]
        if (!hadMissingImage &&
            existing != null &&
            !existing.isRecycled &&
            sizeKey == lastSizeKey &&
            signature == lastSignature
        ) {
            return existing
        }

        // Switch to the alternate buffer so BitmapOverlay.getTextureId() sees a new Bitmap reference
        // and is guaranteed to call GlUtil.setTexture() even on devices with quirky generationId behavior.
        val nextIndex = 1 - activeBufferIndex
        val (target, targetCanvas) = obtainCanvasBuffer(nextIndex, width, height, sizeKey)
        target.eraseColor(Color.TRANSPARENT)

        for (overlay in activeImages) {
            val bitmap = resolvedBitmaps[overlay.sourceUri] ?: continue
            drawImageOverlay(targetCanvas, width, height, overlay, bitmap)
        }
        for (activeText in activeTexts) {
            drawTextOverlay(targetCanvas, width, height, activeText)
        }
        if (activeLyric != null) {
            drawLyricCue(targetCanvas, width, height, activeLyric, lyricStyle)
        }
        renderAdditionalLayers(targetCanvas, width, height, presentationTimeUs)

        activeBufferIndex = nextIndex
        lastSignature = if (hadMissingImage) null else signature
        lastSizeKey = sizeKey
        return target
    }

    /** Optional hook for future layer types. */
    protected open fun hasAdditionalLayersAt(presentationTimeUs: Long): Boolean = false

    /** Optional hook for future layer types. */
    protected open fun computeAdditionalLayersSignature(presentationTimeUs: Long): String = ""

    /** Optional hook for future layer types. */
    protected open fun renderAdditionalLayers(
        canvas: Canvas,
        width: Int,
        height: Int,
        presentationTimeUs: Long,
    ) = Unit

    private fun drawImageOverlay(
        targetCanvas: Canvas,
        width: Int,
        height: Int,
        overlay: ImageOverlay,
        bitmap: Bitmap,
    ) {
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

    private fun drawTextOverlay(
        targetCanvas: Canvas,
        width: Int,
        height: Int,
        activeText: ActiveTextOverlay,
    ) {
        val overlay = activeText.overlay
        val p = activeText.animProgress.coerceIn(0f, 1f)
        val resolutionScale = width / REFERENCE_WIDTH_PX
        val maxWidthPx = (width * MAX_TEXT_WIDTH_FRACTION).roundToInt().coerceAtLeast(1)

        var animAlpha = 1f
        var animScale = 1f
        var animTranslateY = 0f
        when (overlay.animation) {
            TextAnimation.NONE -> Unit
            TextAnimation.FADE -> {
                animAlpha = p
            }
            TextAnimation.POP -> {
                animAlpha = min(1f, p * 2.5f)
                animScale = popOvershoot(p)
            }
            TextAnimation.SLIDE_UP -> {
                animAlpha = p
                val eased = 1f - (1f - p) * (1f - p)
                animTranslateY = (1f - eased) * (36f * resolutionScale)
            }
        }

        val combinedAlpha = (overlay.opacity.coerceIn(0f, 1f) * animAlpha).coerceIn(0f, 1f)
        if (combinedAlpha <= 0.001f) return

        val typeface = resolveTypeface(overlay.fontId)
        val fontSizePx = overlay.fontSizeSp * SP_TO_REF_PX * resolutionScale
        val strokeWidthPx = overlay.strokeWidthPx * resolutionScale

        fillTextPaint.apply {
            this.typeface = typeface
            textSize = fontSizePx
            color = multiplyAlpha(overlay.colorArgb.toInt(), combinedAlpha)
            clearShadowLayer()
        }

        val layout = buildStaticLayout(overlay.text, fillTextPaint, maxWidthPx)
        val totalHeight = layout.height.toFloat()

        val cx = overlay.xNorm * width
        val cy = overlay.yNorm * height + animTranslateY
        val totalScale = (overlay.scale.coerceIn(0.05f, 3.0f) * animScale).coerceAtLeast(0.05f)

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx, cy)
        if (overlay.rotationDegrees != 0f) {
            targetCanvas.rotate(overlay.rotationDegrees)
        }
        targetCanvas.scale(totalScale, totalScale)
        targetCanvas.translate(-maxWidthPx / 2f, -totalHeight / 2f)

        // Optional background pill
        val bgColorInt = overlay.backgroundColorArgb.toInt()
        if (Color.alpha(bgColorInt) > 0) {
            val padH = 14f * resolutionScale
            val padV = 7f * resolutionScale
            computeTightBounds(layout, padH, padV, pillRect)
            bgPaint.color = multiplyAlpha(bgColorInt, combinedAlpha)
            val corner = 10f * resolutionScale
            targetCanvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        }

        // Stroke pass (crisp rounded outline)
        val strokeColorInt = overlay.strokeColorArgb.toInt()
        if (strokeWidthPx > 0.1f && Color.alpha(strokeColorInt) > 0) {
            strokeTextPaint.apply {
                this.typeface = typeface
                textSize = fontSizePx
                strokeWidth = strokeWidthPx
                color = multiplyAlpha(strokeColorInt, combinedAlpha)
                clearShadowLayer()
            }
            val strokeLayout = buildStaticLayout(overlay.text, strokeTextPaint, maxWidthPx)
            strokeLayout.draw(targetCanvas)
        }

        // Fill pass
        layout.draw(targetCanvas)
        targetCanvas.restoreToCount(saveCount)
    }

    private fun drawLyricCue(
        targetCanvas: Canvas,
        width: Int,
        height: Int,
        activeLyric: ActiveLyric,
        style: LyricStyleConfig,
    ) {
        val resolutionScale = width / REFERENCE_WIDTH_PX
        val maxWidthPx = (width * MAX_TEXT_WIDTH_FRACTION).roundToInt().coerceAtLeast(1)
        val typeface = resolveTypeface(style.fontId)
        val baseFontSizePx = style.textSizeSp * SP_TO_REF_PX * resolutionScale
        val textColor = style.textColorArgb.toInt()
        val highlightColor = style.highlightColorArgb.toInt()

        val uppercase = style.preset == LyricStylePreset.BOLD_REEL
        val plainText = buildLyricPlainText(activeLyric.cue, uppercase)
        if (plainText.isBlank()) return

        val styledText = buildLyricSpannable(
            cue = activeLyric.cue,
            wordIndex = activeLyric.wordIndex,
            preset = style.preset,
            textColor = textColor,
            highlightColor = highlightColor,
        )

        fillTextPaint.apply {
            this.typeface = typeface
            textSize = if (style.preset == LyricStylePreset.BOLD_REEL) {
                baseFontSizePx * 1.12f
            } else {
                baseFontSizePx
            }
            color = textColor
            if (style.preset == LyricStylePreset.MINIMAL_CENTER) {
                setShadowLayer(6f * resolutionScale, 0f, 2f * resolutionScale, Color.argb(190, 0, 0, 0))
            } else {
                clearShadowLayer()
            }
        }

        val fillLayout = buildStaticLayout(styledText, fillTextPaint, maxWidthPx)
        val totalHeight = fillLayout.height.toFloat()
        val cx = width / 2f
        val cy = style.yNorm.coerceIn(0.10f, 0.92f) * height

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx - maxWidthPx / 2f, cy - totalHeight / 2f)

        when (style.preset) {
            LyricStylePreset.PILL_BOX -> {
                val padH = 16f * resolutionScale
                val padV = 8f * resolutionScale
                computeTightBounds(fillLayout, padH, padV, pillRect)
                bgPaint.color = Color.argb(185, 10, 10, 14)
                val corner = 12f * resolutionScale
                targetCanvas.drawRoundRect(pillRect, corner, corner, bgPaint)
            }

            LyricStylePreset.KARAOKE_HIGHLIGHT,
            LyricStylePreset.BOLD_REEL,
            -> {
                val strokeWidthPx = if (style.preset == LyricStylePreset.BOLD_REEL) {
                    6.5f * resolutionScale
                } else {
                    4.5f * resolutionScale
                }
                strokeTextPaint.apply {
                    this.typeface = typeface
                    textSize = fillTextPaint.textSize
                    strokeWidth = strokeWidthPx
                    color = Color.BLACK
                    clearShadowLayer()
                }
                // Pass plain/size-matched text to stroke pass so ForegroundColorSpan doesn't tint outline
                val strokeSource = if (style.preset == LyricStylePreset.BOLD_REEL) {
                    buildBoldReelStrokeSpannable(activeLyric.cue, activeLyric.wordIndex)
                } else {
                    plainText
                }
                val strokeLayout = buildStaticLayout(strokeSource, strokeTextPaint, maxWidthPx)
                strokeLayout.draw(targetCanvas)
            }

            LyricStylePreset.MINIMAL_CENTER -> Unit
        }

        fillLayout.draw(targetCanvas)
        targetCanvas.restoreToCount(saveCount)
    }

    private fun buildLyricPlainText(cue: LyricCue, uppercase: Boolean): String {
        val raw = if (cue.words.isNotEmpty()) {
            cue.words.joinToString(" ") { it.text }
        } else {
            cue.text
        }
        return if (uppercase) raw.uppercase(Locale.getDefault()) else raw
    }

    private fun buildLyricSpannable(
        cue: LyricCue,
        wordIndex: Int,
        preset: LyricStylePreset,
        textColor: Int,
        highlightColor: Int,
    ): CharSequence {
        val uppercase = preset == LyricStylePreset.BOLD_REEL
        if (cue.words.isEmpty()) {
            return if (uppercase) cue.text.uppercase(Locale.getDefault()) else cue.text
        }
        val sb = SpannableStringBuilder()
        cue.words.forEachIndexed { idx, word ->
            if (idx > 0) sb.append(' ')
            val start = sb.length
            val token = if (uppercase) word.text.uppercase(Locale.getDefault()) else word.text
            sb.append(token)
            val end = sb.length
            val isActive = idx == wordIndex
            when (preset) {
                LyricStylePreset.KARAOKE_HIGHLIGHT,
                LyricStylePreset.PILL_BOX,
                -> {
                    sb.setSpan(
                        ForegroundColorSpan(if (isActive) highlightColor else textColor),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
                LyricStylePreset.BOLD_REEL -> {
                    sb.setSpan(
                        ForegroundColorSpan(if (isActive) highlightColor else textColor),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    if (isActive) {
                        sb.setSpan(
                            RelativeSizeSpan(1.12f),
                            start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                }
                LyricStylePreset.MINIMAL_CENTER -> {
                    sb.setSpan(
                        ForegroundColorSpan(textColor),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
        }
        return sb
    }

    private fun buildBoldReelStrokeSpannable(
        cue: LyricCue,
        wordIndex: Int,
    ): CharSequence {
        if (cue.words.isEmpty()) return cue.text.uppercase(Locale.getDefault())
        val sb = SpannableStringBuilder()
        cue.words.forEachIndexed { idx, word ->
            if (idx > 0) sb.append(' ')
            val start = sb.length
            sb.append(word.text.uppercase(Locale.getDefault()))
            val end = sb.length
            if (idx == wordIndex) {
                sb.setSpan(
                    RelativeSizeSpan(1.12f),
                    start,
                    end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        return sb
    }

    private fun buildStaticLayout(
        text: CharSequence,
        paint: TextPaint,
        maxWidthPx: Int,
    ): StaticLayout = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, maxWidthPx)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setIncludePad(false)
        .setLineSpacing(0f, 1.08f)
        .build()

    private fun computeTightBounds(
        layout: StaticLayout,
        padH: Float,
        padV: Float,
        out: RectF,
    ) {
        var minLeft = Float.MAX_VALUE
        var maxRight = 0f
        for (line in 0 until layout.lineCount) {
            minLeft = min(minLeft, layout.getLineLeft(line))
            maxRight = max(maxRight, layout.getLineRight(line))
        }
        if (minLeft == Float.MAX_VALUE) {
            minLeft = 0f
            maxRight = 0f
        }
        out.set(
            minLeft - padH,
            -padV,
            maxRight + padH,
            layout.height.toFloat() + padV,
        )
    }

    private fun resolveTypeface(fontId: String): Typeface =
        fontRegistry?.loadTypeface(fontId) ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

    private fun multiplyAlpha(color: Int, factor: Float): Int {
        val alpha = (Color.alpha(color) * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun popOvershoot(progress: Float): Float {
        // Quick elastic ease-out peaking at ~1.12 before settling at 1.0
        val t = progress.coerceIn(0f, 1f)
        return if (t < 0.7f) {
            val k = t / 0.7f
            0.35f + (1.12f - 0.35f) * (1f - (1f - k) * (1f - k))
        } else {
            val k = (t - 0.7f) / 0.3f
            1.12f + (1.0f - 1.12f) * k
        }
    }

    private fun obtainEmptyBitmap(): Bitmap {
        val current = emptyBitmap
        if (current != null && !current.isRecycled) return current
        return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.TRANSPARENT)
            emptyBitmap = it
        }
    }

    private fun obtainCanvasBuffer(
        index: Int,
        width: Int,
        height: Int,
        sizeKey: Long,
    ): Pair<Bitmap, Canvas> {
        if (lastSizeKey != sizeKey) {
            for (i in canvasBitmaps.indices) {
                canvases[i] = null
                canvasBitmaps[i]?.let { if (!it.isRecycled) it.recycle() }
                canvasBitmaps[i] = null
            }
        }
        val existingBitmap = canvasBitmaps[index]
        val existingCanvas = canvases[index]
        if (existingBitmap != null && !existingBitmap.isRecycled && existingCanvas != null) {
            return existingBitmap to existingCanvas
        }
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val createdCanvas = Canvas(created)
        canvasBitmaps[index] = created
        canvases[index] = createdCanvas
        return created to createdCanvas
    }

    override fun release() {
        super.release()
        for (i in canvasBitmaps.indices) {
            canvases[i] = null
            canvasBitmaps[i]?.let { if (!it.isRecycled) it.recycle() }
            canvasBitmaps[i] = null
        }
        emptyBitmap?.let { if (!it.isRecycled) it.recycle() }
        emptyBitmap = null
        lastSignature = null
        lastSizeKey = 0L
        loggedMissingUris.clear()
    }

    companion object {
        private const val TAG = "TimelineBitmapOverlay"
        private const val REFERENCE_WIDTH_PX = 720f
        private const val SP_TO_REF_PX = 2.0f
        private const val MAX_TEXT_WIDTH_FRACTION = 0.86f
    }
}
