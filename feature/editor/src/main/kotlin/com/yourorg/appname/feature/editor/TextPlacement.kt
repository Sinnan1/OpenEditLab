package com.yourorg.appname.feature.editor

import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.yourorg.appname.core.model.TextAlignment
import com.yourorg.appname.core.model.TextOverlay
import com.yourorg.appname.core.overlays.FontRegistry
import com.yourorg.appname.core.overlays.TextStyleGeometry
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun snapTextAxis(raw: Float, radius: Float, held: Boolean): Float =
    if (abs(raw - .5f) <= radius * (if (held) 1.6f else 1f)) .5f else raw

internal data class TextBounds(val width: Float, val height: Float, val offset: Float)

// Use the renderer's reference width and line breaking. Position and rotation never require re-layout.
internal fun textBounds(text: TextOverlay, fonts: FontRegistry): TextBounds {
    val value = TextStyleGeometry.applyTextCase(text.text, text.textCase)
    val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = fonts.loadTypeface(text.fontId)
        textSize = text.fontSizeSp * 2f
        isFakeBoldText = text.isBold
        textSkewX = if (text.isItalic) -.22f else 0f
        letterSpacing = text.letterSpacingEm
    }
    val width = (720 * .86f).roundToInt()
    val alignment = when (text.alignment) {
        TextAlignment.LEFT -> Layout.Alignment.ALIGN_NORMAL
        TextAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        TextAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
    }
    val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, width)
        .setAlignment(alignment).setIncludePad(false).setLineSpacing(0f, text.lineSpacingMultiplier).build()
    val left = (0 until layout.lineCount).minOf { layout.getLineLeft(it) }
    val right = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }
    val bg = TextStyleGeometry.resolveEffectiveBackground(text)
    val pad = 10f + text.strokeWidthPx
    return TextBounds(
        right - left + 2 * (pad + if (bg.enabled) bg.paddingH else 0f),
        layout.height + 2 * (pad + if (bg.enabled) bg.paddingV else 0f),
        (left + right - width) / 2,
    )
}
