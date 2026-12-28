package com.yourorg.appname.feature.editor

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.*
import com.yourorg.appname.core.overlays.OverlayBitmapCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal enum class StudioTab { Mask, Blend, Chroma }
private val Cyan = Color(0xff00d1ff)

@Composable
private fun Choice(label: String, active: Boolean, tab: Boolean = false, action: () -> Unit) {
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .clip(RoundedCornerShape(10.dp))
        .selectable(active, role = if (tab) Role.Tab else Role.Button, onClick = action)
        .background(if (active) Cyan.copy(alpha = .12f) else Color.Transparent)
        .padding(horizontal = if (tab) 12.dp else 10.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) Cyan else Color.White)
        if (active) Box(Modifier.align(Alignment.BottomCenter).size(24.dp, 2.dp).background(Cyan))
    }
}

@Composable
private fun Tile(label: String, active: Boolean, modifier: Modifier, action: () -> Unit,
                 preview: @Composable () -> Unit) {
    val edge = RoundedCornerShape(10.dp)
    Column(modifier.clip(edge).background(if (active) Cyan.copy(alpha = .12f) else Color(0xff202028))
        .then(if (active) Modifier.border(1.dp, Cyan, edge) else Modifier)
        .selectable(active, role = Role.RadioButton, onClick = action)
        .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        preview()
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, color = if (active) Cyan else Color.White)
    }
}

@Composable
private fun ShapeIcon(shape: MaskShape, active: Boolean) {
    val ink = if (active) Cyan else Color(0xffd5d5df)
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        when (shape) {
            MaskShape.NONE -> {
                drawCircle(ink, w*.43f, style = Stroke(1.5.dp.toPx()))
                drawLine(ink, Offset(w*.2f,w*.8f), Offset(w*.8f,w*.2f), 1.5.dp.toPx())
            }
            MaskShape.CIRCLE -> drawCircle(ink, w*.44f)
            MaskShape.RECTANGLE -> drawRect(ink, Offset(0f,w*.16f), Size(w,w*.68f))
            MaskShape.LINEAR -> {
                drawRect(ink.copy(alpha=.2f))
                drawRect(ink, size = Size(w,w*.5f))
            }
            MaskShape.MIRROR -> {
                drawRect(ink.copy(alpha=.2f))
                drawRect(ink, Offset(0f,w*.25f), Size(w,w*.5f))
            }
            MaskShape.HEART -> drawPath(Path().apply {
                moveTo(w*.5f,w*.92f)
                cubicTo(-w*.49f,w*.25f,w*.23f,-w*.19f,w*.5f,w*.26f)
                cubicTo(w*.77f,-w*.19f,w*1.49f,w*.25f,w*.5f,w*.92f)
            }, ink)
            MaskShape.STAR -> drawPath(Path().apply {
                repeat(10) { i ->
                    val r = if (i % 2 == 0) w*.5f else w*.22f
                    val a = i*Math.PI/5
                    val x = w*.5f + r*kotlin.math.sin(a).toFloat()
                    val y = w*.5f - r*kotlin.math.cos(a).toFloat()
                    if (i == 0) moveTo(x,y) else lineTo(x,y)
                }
                close()
            }, ink)
        }
    }
}

@Composable
private fun MaskChoices(fx: OverlayStyle, update: (OverlayStyle) -> Unit) {
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(Unit) {
        scroll.scrollTo(with(density) { (72.dp * (fx.mask.ordinal - 2).coerceAtLeast(0)).roundToPx() })
    }
    Row(Modifier.fillMaxWidth().scrollHints(scroll, Color(0xff101014)).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        MaskShape.entries.forEach { shape ->
            val active = shape == fx.mask
            Tile(shape.name.lowercase().replaceFirstChar { it.uppercase() }, active, Modifier.widthIn(min = 63.dp),
                { update(fx.copy(mask = shape)) }) { ShapeIcon(shape, active) }
        }
    }
}

@Composable
private fun BlendChoices(fx: OverlayStyle, update: (OverlayStyle) -> Unit) {
    val example = when (fx.blend) {
        LayerBlend.NORMAL -> "Shows the layer at its current opacity."
        LayerBlend.SCREEN -> "Lightens the image. Black becomes transparent."
        LayerBlend.MULTIPLY -> "Darkens the image. White becomes transparent."
        LayerBlend.OVERLAY -> "Adds contrast to shadows and highlights."
        LayerBlend.DIFFERENCE -> "White inverts the colors underneath."
        LayerBlend.ADD -> "Adds light for bright flares and glows."
    }
    LayerBlend.entries.chunked(3).forEach { group ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            group.forEach { mode ->
                Tile(mode.name.lowercase().replaceFirstChar { it.uppercase() }, mode == fx.blend,
                    Modifier.weight(1f), { update(fx.copy(blend = mode)) }) {
                    Canvas(Modifier.size(52.dp, 34.dp)) {
                        val r = size.height*.48f
                        val left = center - Offset(r*.5f,0f)
                        val right = center + Offset(r*.5f,0f)
                        drawCircle(Color(0xff4090ef), r, left)
                        drawCircle(Color(0xffff9060), r, right)
                        val overlap = when (mode) {
                            LayerBlend.NORMAL -> 0xffff9060
                            LayerBlend.SCREEN -> 0xffffcff5
                            LayerBlend.MULTIPLY -> 0xff40515a
                            LayerBlend.OVERLAY -> 0xff809fEB
                            LayerBlend.DIFFERENCE -> 0xffbf008f
                            LayerBlend.ADD -> 0xffffffff
                        }
                        val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(left,r)) }
                        drawContext.canvas.save()
                        drawContext.canvas.clipPath(clip)
                        drawCircle(Color(overlap),r,right)
                        drawContext.canvas.restore()
                    }
                }
            }
        }
    }
    Text(example, Modifier.padding(top = 10.dp), color = Color.LightGray, fontSize = 13.sp)
}

@Composable
private fun Level(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
                  change: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(74.dp), color = Color.White, fontSize = 13.sp)
        Slider(value, change, Modifier.weight(1f).semantics { contentDescription = label },
            valueRange = range, colors = SliderDefaults.colors(thumbColor = Cyan, activeTrackColor = Cyan))
        val number = if (range.start < 0) "${value.roundToInt()}°" else "${(100*value).roundToInt()}%"
        Text(number, Modifier.width(46.dp), color = Cyan, fontSize = 12.sp)
    }
}

@Composable
internal fun OverlayStudio(
    layer: ImageOverlay, tab: StudioTab, position: Long, cache: OverlayBitmapCache,
    select: (StudioTab) -> Unit, update: (OverlayStyle) -> Unit, done: () -> Unit,
) {
    val fx = layer.style
    CapCutToolSheet(headerContent = {
        StudioTab.entries.forEach { Choice(it.name, it == tab, tab = true) { select(it) } }
    }, onDone = done, maxBodyHeight = 262.dp) {
        val scroll = key(tab) { rememberScrollState() }
        Column(Modifier.height(252.dp).verticalScroll(scroll)) {
            when (tab) {
                StudioTab.Mask -> {
                    MaskChoices(fx, update)
                    if (fx.mask != MaskShape.NONE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Choice("Invert", fx.inverted) { update(fx.copy(inverted = !fx.inverted)) }
                            Choice("Reset", false) { update(OverlayStyle(mask = fx.mask, blend = fx.blend,
                                keyColor = fx.keyColor, intensity = fx.intensity)) }
                            Text("Drag • pinch • rotate", color = Color.LightGray, fontSize = 12.sp)
                        }
                        Level("Feather", fx.feather) { update(fx.copy(feather = it)) }
                        if (fx.mask != MaskShape.LINEAR)
                            Level("Size", fx.size, .05f..2f) { update(fx.copy(size = it)) }
                        if (fx.mask != MaskShape.CIRCLE)
                            Level("Angle", fx.angle, -180f..180f) { update(fx.copy(angle = it)) }
                    } else {
                        Text("Choose a mask", Modifier.padding(top = 20.dp), color = Color.White,
                            fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text("Swipe for more shapes. Drag the mask on the preview to position it.",
                            Modifier.padding(top = 6.dp), color = Color.LightGray, fontSize = 13.sp)
                    }
                }
                StudioTab.Blend -> BlendChoices(fx, update)
                StudioTab.Chroma -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Choice("Off", fx.keyColor == null) { update(fx.copy(keyColor = null)) }
                        Choice("Green", fx.keyColor == 0x00ff00) { update(fx.copy(keyColor = 0x00ff00)) }
                        Choice("Blue", fx.keyColor == 0x0000ff) { update(fx.copy(keyColor = 0x0000ff)) }
                        fx.keyColor?.let {
                            Box(Modifier.size(20.dp).background(Color(it or 0xff000000.toInt()), RoundedCornerShape(5.dp)))
                            Text("#%06X".format(it and 0xffffff), Modifier.padding(start = 6.dp), color = Color.White, fontSize = 12.sp)
                        }
                    }
                    Level("Intensity", fx.intensity) { update(fx.copy(intensity = it)) }
                    KeyPicker(layer, position, cache) { update(fx.copy(keyColor = it)) }
                }
            }
        }
    }
}

// Sample the unmodified source so even a fully keyed layer can be picked again.
@Composable
private fun KeyPicker(layer: ImageOverlay, position: Long, cache: OverlayBitmapCache, pick: (Int) -> Unit) {
    val context = LocalContext.current
    val latest by rememberUpdatedState(pick)
    var loading by remember(layer.id) { mutableStateOf(true) }
    // Capture once when the tab opens. Playback must not start a new decoder every frame.
    val sample by produceState<android.graphics.Bitmap?>(null, layer.id) {
        value = withContext(Dispatchers.IO) {
            val time = layer.videoTimeUs(position)
            if (layer.video == null) cache.preload(layer.sourceUri)
            else runCatching {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(context, Uri.parse(layer.sourceUri))
                    if (android.os.Build.VERSION.SDK_INT >= 27)
                        reader.getScaledFrameAtTime(time ?: 0, MediaMetadataRetriever.OPTION_CLOSEST, 512, 512)
                    else reader.getFrameAtTime(time ?: 0, MediaMetadataRetriever.OPTION_CLOSEST)
                } finally { reader.release() }
            }.getOrNull()
        }
        loading = false
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        sample?.let { bmp ->
            val ratio = bmp.width.toFloat()/bmp.height
            Image(bmp.asImageBitmap(), "Pick key color", Modifier.size(minOf(176f,112f*ratio).dp,
                minOf(112f,176f/ratio).dp).pointerInput(bmp) {
                detectTapGestures { pt ->
                    val x = (pt.x*bmp.width/size.width).toInt().coerceIn(0,bmp.width-1)
                    val y = (pt.y*bmp.height/size.height).toInt().coerceIn(0,bmp.height-1)
                    latest(bmp.getPixel(x,y) and 0xffffff)
                }
            })
            Text("Tap a color here to remove it from this layer.", color = Color.LightGray, fontSize = 13.sp)
        } ?: Text(if (loading) "Loading source…" else "Source preview unavailable. Choose Green or Blue above.",
            color = Color.LightGray, fontSize = 13.sp)
    }
}
