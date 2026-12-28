package com.yourorg.appname.core.overlays

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
import com.yourorg.appname.core.model.LyricDisplayMode
import com.yourorg.appname.core.model.LyricStyleConfig
import com.yourorg.appname.core.model.LyricStylePreset
import com.yourorg.appname.core.model.TextAlignment
import com.yourorg.appname.core.model.TextAnimation
import com.yourorg.appname.core.model.TextGlowConfig
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.model.TextShadowConfig
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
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

    private val videoFrames = VideoLayerFrames(bitmapCache)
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
    // StaticLayout keeps its paint until draw(). The stacked line has its own size and color.
    private val translationTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val strokeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val shadowTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val glowTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val curvePath = Path()
    private val curveArcRect = RectF()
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
        videoFrames.retainActive(activeImages)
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
                if (overlay.video != null) continue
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
            // A video frame can change even if transform, URI and z-index stay fixed.
            for (layer in activeImages) {
                layer.videoTimeUs(presentationTimeUs)?.let { append(layer.id).append('@').append(it).append(';') }
            }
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
            val bitmap = if (overlay.video != null) {
                videoFrames.frame(overlay, presentationTimeUs, width)
            } else resolvedBitmaps[overlay.sourceUri]
            if (bitmap == null) continue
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
        val displayText = TextStyleGeometry.applyTextCase(overlay.text, overlay.textCase)
        if (displayText.isEmpty()) return

        val p = activeText.animProgress.coerceIn(0f, 1f)
        val resolutionScale = width / REFERENCE_WIDTH_PX
        val maxWidthPx = (width * MAX_TEXT_WIDTH_FRACTION).roundToInt().coerceAtLeast(1)

        var animAlpha = 1f
        var animScale = 1f
        var animTranslateY = 0f
        when (overlay.animation) {
            TextAnimation.NONE -> Unit
            TextAnimation.FADE -> animAlpha = p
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
        val strokeWidthPx = overlay.strokeWidthPx.coerceAtLeast(0f) * resolutionScale
        val strokeColorInt = overlay.strokeColorArgb.toInt()
        val hasStroke = strokeWidthPx > 0.1f && Color.alpha(strokeColorInt) > 0 && overlay.strokeOpacity > 0.001f
        val layoutAlign = when (overlay.alignment) {
            TextAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
            TextAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
            TextAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val skewX = if (overlay.isItalic) -0.22f else 0f

        fillTextPaint.apply {
            this.typeface = typeface
            textSize = fontSizePx
            color = multiplyAlpha(overlay.colorArgb.toInt(), combinedAlpha)
            isFakeBoldText = overlay.isBold
            textSkewX = skewX
            isUnderlineText = overlay.isUnderline
            letterSpacing = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f)
            clearShadowLayer()
            maskFilter = null
        }

        val cx = overlay.xNorm * width
        val cy = overlay.yNorm * height + animTranslateY
        val totalScale = (overlay.scale.coerceIn(0.05f, 3.0f) * animScale).coerceAtLeast(0.05f)

        val isCurved = abs(overlay.curveAmount) > TextStyleGeometry.MIN_CURVE_THRESHOLD
        if (isCurved) {
            drawCurvedTextOverlay(
                targetCanvas = targetCanvas,
                displayText = displayText,
                overlay = overlay,
                cx = cx,
                cy = cy,
                totalScale = totalScale,
                combinedAlpha = combinedAlpha,
                resolutionScale = resolutionScale,
                typeface = typeface,
                fontSizePx = fontSizePx,
                strokeWidthPx = strokeWidthPx,
                hasStroke = hasStroke,
            )
            return
        }

        val fillLayout = buildStaticLayout(
            text = displayText,
            paint = fillTextPaint,
            maxWidthPx = maxWidthPx,
            alignment = layoutAlign,
            lineSpacingMult = overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f),
        )
        val totalHeight = fillLayout.height.toFloat()

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx, cy)
        if (overlay.rotationDegrees != 0f) {
            targetCanvas.rotate(overlay.rotationDegrees)
        }
        targetCanvas.scale(totalScale, totalScale)
        targetCanvas.translate(-maxWidthPx / 2f, -totalHeight / 2f)

        // 1. Background box (supports legacy backgroundColorArgb fallback cleanly)
        val bgConfig = TextStyleGeometry.resolveEffectiveBackground(overlay)
        if (bgConfig.enabled && bgConfig.opacity > 0.001f) {
            val padH = bgConfig.paddingH * resolutionScale
            val padV = bgConfig.paddingV * resolutionScale
            computeTightBounds(fillLayout, padH, padV, pillRect)
            bgPaint.color = multiplyAlpha(bgConfig.colorArgb.toInt(), bgConfig.opacity * combinedAlpha)
            val corner = bgConfig.cornerRadius * resolutionScale
            targetCanvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        }

        // 2. Drop shadow pass (blur <= 0.5f = crisp hard/3D shadow)
        drawShadowPass(
            canvas = targetCanvas,
            text = displayText,
            shadow = overlay.shadow,
            combinedAlpha = combinedAlpha,
            resolutionScale = resolutionScale,
            typeface = typeface,
            fontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            alignment = layoutAlign,
            lineSpacingMult = overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f),
            isBold = overlay.isBold,
            skewX = skewX,
            isUnderline = overlay.isUnderline,
            letterSpacingEm = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f),
            strokeWidthPx = if (hasStroke) strokeWidthPx else 0f,
        )

        // 3. Dual-pass neon glow behind text
        drawGlowPass(
            canvas = targetCanvas,
            text = displayText,
            glow = overlay.glow,
            combinedAlpha = combinedAlpha,
            resolutionScale = resolutionScale,
            typeface = typeface,
            fontSizePx = fontSizePx,
            maxWidthPx = maxWidthPx,
            alignment = layoutAlign,
            lineSpacingMult = overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f),
            isBold = overlay.isBold,
            skewX = skewX,
            isUnderline = overlay.isUnderline,
            letterSpacingEm = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f),
        )

        // 4. Stroke pass
        if (hasStroke) {
            strokeTextPaint.apply {
                this.typeface = typeface
                textSize = fontSizePx
                strokeWidth = strokeWidthPx
                color = multiplyAlpha(strokeColorInt, overlay.strokeOpacity.coerceIn(0f, 1f) * combinedAlpha)
                isFakeBoldText = overlay.isBold
                textSkewX = skewX
                isUnderlineText = overlay.isUnderline
                letterSpacing = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f)
                clearShadowLayer()
                maskFilter = null
            }
            val strokeLayout = buildStaticLayout(
                text = displayText,
                paint = strokeTextPaint,
                maxWidthPx = maxWidthPx,
                alignment = layoutAlign,
                lineSpacingMult = overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f),
            )
            strokeLayout.draw(targetCanvas)
        }

        // 5. Fill pass
        fillLayout.draw(targetCanvas)
        targetCanvas.restoreToCount(saveCount)
    }

    private fun drawCurvedTextOverlay(
        targetCanvas: Canvas,
        displayText: String,
        overlay: TextOverlay,
        cx: Float,
        cy: Float,
        totalScale: Float,
        combinedAlpha: Float,
        resolutionScale: Float,
        typeface: Typeface,
        fontSizePx: Float,
        strokeWidthPx: Float,
        hasStroke: Boolean,
    ) {
        val lines = displayText.split('\n')
        val lineHeight = fontSizePx * overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f)
        val totalHeight = lineHeight * lines.size
        val skewX = if (overlay.isItalic) -0.22f else 0f
        val letterSpace = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f)
        val strokeColorInt = overlay.strokeColorArgb.toInt()

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx, cy)
        if (overlay.rotationDegrees != 0f) {
            targetCanvas.rotate(overlay.rotationDegrees)
        }
        targetCanvas.scale(totalScale, totalScale)

        lines.forEachIndexed { idx, line ->
            if (line.isEmpty()) return@forEachIndexed
            val textWidth = fillTextPaint.measureText(line)
            val geom = TextStyleGeometry.computeCurveArcGeometry(textWidth, overlay.curveAmount)
                ?: return@forEachIndexed
            val lineCenterY = -totalHeight / 2f + lineHeight * (idx + 0.5f)
            val r = geom.radius

            curvePath.reset()
            if (geom.archDown) {
                // Rainbow: center below baseline, clockwise from top-left
                val centerY = lineCenterY + r
                curveArcRect.set(-r, centerY - r, r, centerY + r)
                curvePath.addArc(curveArcRect, -90f - geom.sweepDegrees / 2f, geom.sweepDegrees)
            } else {
                // Smile: center above baseline, counter-clockwise from bottom-left
                val centerY = lineCenterY - r
                curveArcRect.set(-r, centerY - r, r, centerY + r)
                curvePath.addArc(curveArcRect, 90f + geom.sweepDegrees / 2f, -geom.sweepDegrees)
            }

            fun configureBase(p: TextPaint) {
                p.typeface = typeface
                p.textSize = fontSizePx
                p.textAlign = Paint.Align.CENTER
                p.isFakeBoldText = overlay.isBold
                p.textSkewX = skewX
                p.isUnderlineText = overlay.isUnderline
                p.letterSpacing = letterSpace
                p.clearShadowLayer()
                p.maskFilter = null
            }

            // 1. Drop shadow
            if (overlay.shadow.enabled && overlay.shadow.opacity > 0.001f) {
                val (dx, dy) = TextStyleGeometry.computeShadowOffset(
                    overlay.shadow.distance * resolutionScale,
                    overlay.shadow.angleDegrees,
                )
                val blurPx = overlay.shadow.blurRadius * resolutionScale
                configureBase(shadowTextPaint)
                shadowTextPaint.style = if (hasStroke) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
                shadowTextPaint.strokeWidth = if (hasStroke) strokeWidthPx else 0f
                shadowTextPaint.color = multiplyAlpha(overlay.shadow.colorArgb.toInt(), overlay.shadow.opacity * combinedAlpha)
                shadowTextPaint.maskFilter = if (blurPx > 0.5f) BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL) else null
                val s = targetCanvas.save()
                targetCanvas.translate(dx, dy)
                targetCanvas.drawTextOnPath(line, curvePath, 0f, 0f, shadowTextPaint)
                targetCanvas.restoreToCount(s)
                shadowTextPaint.maskFilter = null
            }

            // 2. Dual-pass glow
            if (overlay.glow.enabled && overlay.glow.intensity > 0.001f) {
                val outerBlur = (overlay.glow.radius * resolutionScale).coerceAtLeast(1f)
                val innerBlur = (overlay.glow.radius * 0.35f * resolutionScale).coerceAtLeast(1f)
                val glowColor = overlay.glow.colorArgb.toInt()
                configureBase(glowTextPaint)
                glowTextPaint.style = Paint.Style.FILL_AND_STROKE
                glowTextPaint.strokeWidth = 2f * resolutionScale

                glowTextPaint.color = multiplyAlpha(glowColor, 0.65f * overlay.glow.intensity * combinedAlpha)
                glowTextPaint.maskFilter = BlurMaskFilter(outerBlur, BlurMaskFilter.Blur.NORMAL)
                targetCanvas.drawTextOnPath(line, curvePath, 0f, 0f, glowTextPaint)

                glowTextPaint.color = multiplyAlpha(glowColor, 0.90f * overlay.glow.intensity * combinedAlpha)
                glowTextPaint.maskFilter = BlurMaskFilter(innerBlur, BlurMaskFilter.Blur.NORMAL)
                targetCanvas.drawTextOnPath(line, curvePath, 0f, 0f, glowTextPaint)
                glowTextPaint.maskFilter = null
            }

            // 3. Stroke
            if (hasStroke) {
                configureBase(strokeTextPaint)
                strokeTextPaint.style = Paint.Style.STROKE
                strokeTextPaint.strokeWidth = strokeWidthPx
                strokeTextPaint.color = multiplyAlpha(strokeColorInt, overlay.strokeOpacity.coerceIn(0f, 1f) * combinedAlpha)
                targetCanvas.drawTextOnPath(line, curvePath, 0f, 0f, strokeTextPaint)
            }

            // 4. Fill
            configureBase(fillTextPaint)
            fillTextPaint.style = Paint.Style.FILL
            fillTextPaint.color = multiplyAlpha(overlay.colorArgb.toInt(), combinedAlpha)
            targetCanvas.drawTextOnPath(line, curvePath, 0f, 0f, fillTextPaint)
            fillTextPaint.textAlign = Paint.Align.LEFT
        }
        targetCanvas.restoreToCount(saveCount)
    }

    private fun drawShadowPass(
        canvas: Canvas,
        text: CharSequence,
        shadow: TextShadowConfig,
        combinedAlpha: Float,
        resolutionScale: Float,
        typeface: Typeface,
        fontSizePx: Float,
        maxWidthPx: Int,
        alignment: Layout.Alignment,
        lineSpacingMult: Float,
        isBold: Boolean,
        skewX: Float,
        isUnderline: Boolean,
        letterSpacingEm: Float,
        strokeWidthPx: Float,
    ) {
        if (!shadow.enabled || shadow.opacity <= 0.001f) return
        val (dx, dy) = TextStyleGeometry.computeShadowOffset(
            shadow.distance * resolutionScale,
            shadow.angleDegrees,
        )
        val blurPx = shadow.blurRadius * resolutionScale
        shadowTextPaint.apply {
            this.typeface = typeface
            textSize = fontSizePx
            style = if (strokeWidthPx > 0.1f) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
            strokeWidth = strokeWidthPx
            color = multiplyAlpha(shadow.colorArgb.toInt(), shadow.opacity.coerceIn(0f, 1f) * combinedAlpha)
            isFakeBoldText = isBold
            textSkewX = skewX
            isUnderlineText = isUnderline
            letterSpacing = letterSpacingEm
            clearShadowLayer()
            maskFilter = if (blurPx > 0.5f) {
                BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
            } else {
                null
            }
        }
        val layout = buildStaticLayout(text, shadowTextPaint, maxWidthPx, alignment, lineSpacingMult)
        val save = canvas.save()
        canvas.translate(dx, dy)
        layout.draw(canvas)
        canvas.restoreToCount(save)
        shadowTextPaint.maskFilter = null
    }

    private fun drawGlowPass(
        canvas: Canvas,
        text: CharSequence,
        glow: TextGlowConfig,
        combinedAlpha: Float,
        resolutionScale: Float,
        typeface: Typeface,
        fontSizePx: Float,
        maxWidthPx: Int,
        alignment: Layout.Alignment,
        lineSpacingMult: Float,
        isBold: Boolean,
        skewX: Float,
        isUnderline: Boolean,
        letterSpacingEm: Float,
    ) {
        if (!glow.enabled || glow.intensity <= 0.001f) return
        val glowColor = glow.colorArgb.toInt()
        val outerBlur = (glow.radius * resolutionScale).coerceAtLeast(1f)
        val innerBlur = (glow.radius * 0.35f * resolutionScale).coerceAtLeast(1f)

        glowTextPaint.apply {
            this.typeface = typeface
            textSize = fontSizePx
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = 2f * resolutionScale
            isFakeBoldText = isBold
            textSkewX = skewX
            isUnderlineText = isUnderline
            letterSpacing = letterSpacingEm
            clearShadowLayer()
        }

        // Outer wide halo
        glowTextPaint.color = multiplyAlpha(glowColor, 0.65f * glow.intensity.coerceIn(0f, 1f) * combinedAlpha)
        glowTextPaint.maskFilter = BlurMaskFilter(outerBlur, BlurMaskFilter.Blur.NORMAL)
        buildStaticLayout(text, glowTextPaint, maxWidthPx, alignment, lineSpacingMult).draw(canvas)

        // Inner hot core
        glowTextPaint.color = multiplyAlpha(glowColor, 0.90f * glow.intensity.coerceIn(0f, 1f) * combinedAlpha)
        glowTextPaint.maskFilter = BlurMaskFilter(innerBlur, BlurMaskFilter.Blur.NORMAL)
        buildStaticLayout(text, glowTextPaint, maxWidthPx, alignment, lineSpacingMult).draw(canvas)
        glowTextPaint.maskFilter = null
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
        val effectiveFontSize = if (style.preset == LyricStylePreset.BOLD_REEL) {
            baseFontSizePx * 1.12f
        } else {
            baseFontSizePx
        }
        val letterSpace = style.letterSpacingEm.coerceIn(-0.05f, 0.40f)
        val uppercase = style.preset == LyricStylePreset.BOLD_REEL
        val translatedRaw = activeLyric.cue.translatedText?.trim()?.takeIf { it.isNotEmpty() }

        // Resolve primary & optional stacked translation line based on displayMode
        val showTranslationOnly = style.displayMode == LyricDisplayMode.TRANSLATED_ONLY && translatedRaw != null
        val showStackedTranslation = style.displayMode == LyricDisplayMode.BILINGUAL_STACKED && translatedRaw != null

        val primaryPlainText: String
        val primaryStyledText: CharSequence
        val primaryStrokeSource: CharSequence
        if (showTranslationOnly) {
            primaryPlainText = if (uppercase) translatedRaw.uppercase(Locale.getDefault()) else translatedRaw
            primaryStyledText = primaryPlainText
            primaryStrokeSource = primaryPlainText
        } else {
            primaryPlainText = buildLyricPlainText(activeLyric.cue, uppercase)
            primaryStyledText = buildLyricSpannable(
                cue = activeLyric.cue,
                wordIndex = activeLyric.wordIndex,
                preset = style.preset,
                textColor = textColor,
                highlightColor = highlightColor,
            )
            primaryStrokeSource = if (style.preset == LyricStylePreset.BOLD_REEL) {
                buildBoldReelStrokeSpannable(activeLyric.cue, activeLyric.wordIndex)
            } else {
                primaryPlainText
            }
        }
        if (primaryPlainText.isBlank()) return

        fillTextPaint.apply {
            this.typeface = typeface
            textSize = effectiveFontSize
            color = textColor
            isFakeBoldText = false
            textSkewX = 0f
            isUnderlineText = false
            letterSpacing = letterSpace
            clearShadowLayer()
            maskFilter = null
        }
        val primaryLayout = buildStaticLayout(primaryStyledText, fillTextPaint, maxWidthPx)

        // Optional stacked English translation layout below the original line
        val transScale = style.translationFontScale.coerceIn(0.55f, 1.10f)
        val transFontSizePx = baseFontSizePx * transScale
        val transColor = style.translationColorArgb.toInt()
        val transGapPx = if (showStackedTranslation) 6f * resolutionScale else 0f
        val transLayout = if (showStackedTranslation) {
            translationTextPaint.apply {
                this.typeface = typeface
                textSize = transFontSizePx
                color = transColor
                isFakeBoldText = false
                textSkewX = 0f
                isUnderlineText = false
                letterSpacing = letterSpace * 0.5f
                clearShadowLayer()
                maskFilter = null
            }
            buildStaticLayout(translatedRaw, translationTextPaint, maxWidthPx, lineSpacingMult = 1.06f)
        } else {
            null
        }

        val combinedHeight = primaryLayout.height.toFloat() +
            (if (transLayout != null) transGapPx + transLayout.height.toFloat() else 0f)
        val safeMarginY = 18f * resolutionScale
        val rawCenterY = style.yNorm.coerceIn(0.10f, 0.92f) * height
        val minTopY = safeMarginY
        val maxTopY = (height - safeMarginY - combinedHeight).coerceAtLeast(minTopY)
        val topY = (rawCenterY - combinedHeight / 2f).coerceIn(minTopY, maxTopY)
        val cx = width / 2f

        val saveCount = targetCanvas.save()
        targetCanvas.translate(cx - maxWidthPx / 2f, topY)

        if (style.preset == LyricStylePreset.PILL_BOX) {
            val padH = 16f * resolutionScale
            val padV = 8f * resolutionScale
            computeTightBounds(primaryLayout, padH, padV, pillRect)
            if (transLayout != null) {
                var tMinLeft = Float.MAX_VALUE
                var tMaxRight = 0f
                for (line in 0 until transLayout.lineCount) {
                    tMinLeft = min(tMinLeft, transLayout.getLineLeft(line))
                    tMaxRight = max(tMaxRight, transLayout.getLineRight(line))
                }
                if (tMinLeft != Float.MAX_VALUE) {
                    pillRect.left = min(pillRect.left, tMinLeft - padH)
                    pillRect.right = max(pillRect.right, tMaxRight + padH)
                }
                pillRect.bottom = combinedHeight + padV
            }
            bgPaint.color = Color.argb(185, 10, 10, 14)
            val corner = 12f * resolutionScale
            targetCanvas.drawRoundRect(pillRect, corner, corner, bgPaint)
        }

        val strokeWidthPx = when (style.preset) {
            LyricStylePreset.BOLD_REEL -> max(style.strokeWidthPx, 6.5f) * resolutionScale
            LyricStylePreset.KARAOKE_HIGHLIGHT,
            LyricStylePreset.MINIMAL_CENTER,
            LyricStylePreset.PILL_BOX,
            -> style.strokeWidthPx.coerceAtLeast(0f) * resolutionScale
        }
        val hasStroke = strokeWidthPx > 0.1f && Color.alpha(style.strokeColorArgb.toInt()) > 0

        // --- Primary line passes ---
        drawShadowPass(
            canvas = targetCanvas,
            text = primaryStrokeSource,
            shadow = style.shadow,
            combinedAlpha = 1f,
            resolutionScale = resolutionScale,
            typeface = typeface,
            fontSizePx = effectiveFontSize,
            maxWidthPx = maxWidthPx,
            alignment = Layout.Alignment.ALIGN_CENTER,
            lineSpacingMult = 1.08f,
            isBold = false,
            skewX = 0f,
            isUnderline = false,
            letterSpacingEm = letterSpace,
            strokeWidthPx = strokeWidthPx,
        )
        drawGlowPass(
            canvas = targetCanvas,
            text = primaryStrokeSource,
            glow = style.glow,
            combinedAlpha = 1f,
            resolutionScale = resolutionScale,
            typeface = typeface,
            fontSizePx = effectiveFontSize,
            maxWidthPx = maxWidthPx,
            alignment = Layout.Alignment.ALIGN_CENTER,
            lineSpacingMult = 1.08f,
            isBold = false,
            skewX = 0f,
            isUnderline = false,
            letterSpacingEm = letterSpace,
        )
        if (hasStroke) {
            strokeTextPaint.apply {
                this.typeface = typeface
                textSize = effectiveFontSize
                strokeWidth = strokeWidthPx
                color = style.strokeColorArgb.toInt()
                isFakeBoldText = false
                textSkewX = 0f
                isUnderlineText = false
                letterSpacing = letterSpace
                clearShadowLayer()
                maskFilter = null
            }
            buildStaticLayout(primaryStrokeSource, strokeTextPaint, maxWidthPx).draw(targetCanvas)
        }
        primaryLayout.draw(targetCanvas)

        // --- Stacked English translation line passes ---
        if (transLayout != null && translatedRaw != null) {
            val transTop = primaryLayout.height.toFloat() + transGapPx
            val transStrokePx = (strokeWidthPx * transScale).coerceAtLeast(if (hasStroke) 2.2f * resolutionScale else 0f)
            val transSave = targetCanvas.save()
            targetCanvas.translate(0f, transTop)

            drawShadowPass(
                canvas = targetCanvas,
                text = translatedRaw,
                shadow = style.shadow,
                combinedAlpha = 0.92f,
                resolutionScale = resolutionScale,
                typeface = typeface,
                fontSizePx = transFontSizePx,
                maxWidthPx = maxWidthPx,
                alignment = Layout.Alignment.ALIGN_CENTER,
                lineSpacingMult = 1.06f,
                isBold = false,
                skewX = 0f,
                isUnderline = false,
                letterSpacingEm = letterSpace * 0.5f,
                strokeWidthPx = transStrokePx,
            )
            if (hasStroke) {
                strokeTextPaint.apply {
                    this.typeface = typeface
                    textSize = transFontSizePx
                    strokeWidth = transStrokePx
                    color = style.strokeColorArgb.toInt()
                    isFakeBoldText = false
                    textSkewX = 0f
                    isUnderlineText = false
                    letterSpacing = letterSpace * 0.5f
                    clearShadowLayer()
                    maskFilter = null
                }
                buildStaticLayout(translatedRaw, strokeTextPaint, maxWidthPx, lineSpacingMult = 1.06f)
                    .draw(targetCanvas)
            }
            transLayout.draw(targetCanvas)
            targetCanvas.restoreToCount(transSave)
        }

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
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_CENTER,
        lineSpacingMult: Float = 1.08f,
    ): StaticLayout = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, maxWidthPx)
        .setAlignment(alignment)
        .setIncludePad(false)
        .setLineSpacing(0f, lineSpacingMult)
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
        videoFrames.close()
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
