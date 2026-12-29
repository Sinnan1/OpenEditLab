package com.yourorg.appname.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourorg.appname.core.model.*
import java.util.Locale

internal data class CurveDraft(
    val selection: TimelineSelection, val track: MotionTrack, val index: Int,
    val returnUs: Long, val curve: MotionCurve = track.keys[index].curve,
) {
    val from get() = track.keys[index].timeUs + track.origin
    val to get() = track.keys[index+1].timeUs + track.origin
    val first get() = maxOf(from,track.start)
    val last get() = minOf(to,track.end-1)

    fun applyTo(project: Project): Project {
        fun changed(keys: List<MotionKey>): List<MotionKey> {
            if (keys != track.keys) return keys
            return keys.toMutableList().apply { this[index] = this[index].copy(curve = curve) }
        }
        return when (val s = selection) {
            is TimelineSelection.VideoClipSelection -> project.copy(videoClips = project.videoClips.map {
                if (it.id == s.clipId) it.copy(keys = changed(it.keys)) else it
            })
            is TimelineSelection.ImageOverlaySelection -> project.copy(imageOverlays = project.imageOverlays.map {
                if (it.id == s.overlayId) it.copy(keys = changed(it.keys)) else it
            })
            is TimelineSelection.TextOverlaySelection -> project.copy(textOverlays = project.textOverlays.map {
                if (it.id == s.overlayId) it.copy(keys = changed(it.keys)) else it
            })
            else -> project
        }
    }
}

private val Accent = Color(0xff00d1ff)
private val titles = mapOf(CurveType.LINEAR to "Linear", CurveType.EASE_IN to "Ease in",
    CurveType.EASE_OUT to "Ease out", CurveType.EASE_IN_OUT to "Ease in-out",
    CurveType.BOUNCE to "Bounce", CurveType.BEZIER to "Bézier")

@Composable
internal fun CurveEditor(draft: CurveDraft, position: Long, change: (MotionCurve) -> Unit,
                         seek: (Long) -> Unit, done: () -> Unit) {
    val curve = draft.curve
    val custom = curve.type == CurveType.BEZIER
    val progress = ((position-draft.from).toFloat()/(draft.to-draft.from)).coerceIn(0f,1f)
    val latest by rememberUpdatedState(curve)
    val update by rememberUpdatedState(change)
    CapCutToolSheet(title = "Easing · ${titles[curve.type]}", onDone = done,
        leadingAction = { TextButton(onClick = { change(MotionCurve()) }) { Text("Reset",color = Accent) } }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val scroll = rememberScrollState()
            Row(Modifier.fillMaxWidth().scrollHints(scroll,Color(0xff101014)).horizontalScroll(scroll)) {
                for ((type, title) in titles) {
                    val active = type == curve.type
                    Box(Modifier.heightIn(min = 48.dp)
                        .selectable(active, role = Role.RadioButton) { change(curve.copy(type = type)) }
                        .background(if (active) Accent.copy(alpha=.14f) else Color.Transparent, RoundedCornerShape(10.dp))
                        .padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                        Text(title, color = if (active) Accent else Color.White, fontSize = 13.sp)
                    }
                }
            }
            Text(if (custom) "Drag the two handles to shape the movement" else "Slide below to preview this interval",
                color = Color.LightGray, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Canvas(Modifier.fillMaxWidth().height(134.dp).padding(horizontal = 18.dp, vertical = 14.dp)
                .pointerInput(custom) {
                    if (!custom) return@pointerInput
                    var first = true
                    detectDragGestures(onDragStart = { p ->
                        val a = Offset(latest.x1*size.width,(1-latest.y1)*size.height)
                        val b = Offset(latest.x2*size.width,(1-latest.y2)*size.height)
                        first = (p-a).getDistance() <= (p-b).getDistance()
                    }) { event, _ ->
                        event.consume()
                        val x = (event.position.x/size.width).coerceIn(0f,1f)
                        val y = (1-event.position.y/size.height).coerceIn(0f,1f)
                        update(if (first) latest.copy(x1=x,y1=y) else latest.copy(x2=x,y2=y))
                    }
                }) {
                fun pt(x: Float,y: Float) = Offset(x*size.width,(1-y)*size.height)
                for (i in 0..4) {
                    val v = i/4f
                    drawLine(Color.DarkGray, pt(v,0f), pt(v,1f))
                    drawLine(Color.DarkGray, pt(0f,v), pt(1f,v))
                }
                drawPath(Path().apply {
                    moveTo(0f,size.height)
                    for (i in 1..128) {
                        val x = i/128f
                        val p = pt(x,curve.map(x))
                        lineTo(p.x,p.y)
                    }
                },Accent,style=Stroke(2.dp.toPx()))
                if (custom) {
                    fun handle(start: Offset, point: Offset) {
                        drawLine(Color.LightGray,start,point,1.5.dp.toPx())
                        drawCircle(Color.White,8.dp.toPx(),point)
                        drawCircle(Color.DarkGray,5.dp.toPx(),point)
                    }
                    handle(pt(0f,0f),pt(curve.x1,curve.y1))
                    handle(pt(1f,1f),pt(curve.x2,curve.y2))
                }
                drawCircle(Accent,5.dp.toPx(),pt(progress,curve.map(progress)))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                fun seconds(us: Long) = String.format(Locale.US,"%.2fs",us/1e6)
                Text(seconds(draft.first),color=Color.White,fontSize=12.sp)
                val duration = (draft.last-draft.first).coerceAtLeast(1)
                Slider(((position-draft.first).toFloat()/duration).coerceIn(0f,1f),
                    { seek(draft.first + (duration*it).toLong()) },
                    Modifier.weight(1f).semantics { contentDescription = "Preview easing" },
                    colors = SliderDefaults.colors(thumbColor=Accent,activeTrackColor=Accent))
                Text(seconds(draft.last),color=Color.White,fontSize=12.sp)
            }
        }
    }
}
