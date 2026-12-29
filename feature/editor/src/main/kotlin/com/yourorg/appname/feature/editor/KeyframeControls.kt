package com.yourorg.appname.feature.editor

import androidx.compose.ui.zIndex
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yourorg.appname.core.model.MotionTrack

private val KeyAccent = Color(0xff00d1ff)

@Composable
internal fun KeyframeControls(track: MotionTrack, us: Long, modifier: Modifier,
                             editCurve: (Int) -> Unit, seek: (Long) -> Unit, toggle: () -> Unit) {
    val here = track.current(us)
    val previous = track.times.lastOrNull { it < (here ?: us) }
    val next = track.times.firstOrNull { it > (here ?: us) }
    val inside = us in track.start until track.end
    Row(modifier.background(Color(0xe614141a), RoundedCornerShape(24.dp))) {
        track.segment(us)?.let { index ->
            IconButton(onClick = { editCurve(index) },
                modifier = Modifier.semantics { contentDescription = "Edit easing" }) {
                Canvas(Modifier.size(22.dp)) {
                    val curve = track.keys[index].curve
                    drawPath(Path().apply {
                        moveTo(0f,size.height)
                        for (i in 1..48) {
                            val t = i/48f
                            lineTo(t*size.width,(1-curve.map(t))*size.height)
                        }
                    }, KeyAccent, style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White,2.dp.toPx(),Offset(0f,size.height))
                    drawCircle(Color.White,2.dp.toPx(),Offset(size.width,0f))
                }
            }
        }
        IconButton(enabled = previous != null, onClick = { previous?.let(seek) }) {
            Icon(Icons.Rounded.ChevronLeft, "Previous keyframe", tint = if (previous == null) Color.Gray else Color.White)
        }
        val label = when {
            !inside -> "Go to layer"
            here != null -> "Remove keyframe"
            else -> "Add keyframe"
        }
        IconButton(onClick = { if (inside) toggle() else seek(track.start) },
            modifier = Modifier.semantics { contentDescription = label }) {
            Canvas(Modifier.size(24.dp)) {
                val w = size.width
                val path = Path().apply {
                    moveTo(w/2,0f)
                    lineTo(w,w/2)
                    lineTo(w/2,w)
                    lineTo(0f,w/2)
                    close()
                }
                if (here != null) drawPath(path,KeyAccent)
                else drawPath(path,if (inside) Color.White else Color.Gray,style = Stroke(2.dp.toPx()))
                val ink = if (here == null) Color.White else Color.Black
                drawLine(ink, Offset(.3f*w,w/2), Offset(.7f*w,w/2),2.dp.toPx())
                if (here == null) drawLine(ink, Offset(w/2,.3f*w), Offset(w/2,.7f*w),2.dp.toPx())
            }
        }
        IconButton(enabled = next != null, onClick = { next?.let(seek) }) {
            Icon(Icons.Rounded.ChevronRight, "Next keyframe", tint = if (next == null) Color.Gray else Color.White)
        }
    }
}

@Composable
internal fun BoxScope.KeyMarkers(track: MotionTrack, playhead: Long?) {
    if (track.times.isEmpty()) return
    Canvas(Modifier.matchParentSize().zIndex(5f)) {
        val active = playhead?.let(track::current)
        for (time in track.times) {
            val radius = if (time == active) 5.5.dp.toPx() else 4.dp.toPx()
            val y = size.height - radius - 3.dp.toPx()
            val x = (size.width * (time-track.start)/(track.end-track.start))
                .coerceIn(radius, maxOf(radius,size.width-radius))
            val diamond = Path().apply {
                moveTo(x,y-radius)
                lineTo(x+radius,y)
                lineTo(x,y+radius)
                lineTo(x-radius,y)
                close()
            }
            drawPath(diamond,Color.Black,style = Stroke(2.dp.toPx()))
            drawPath(diamond, if (time == active) Color(0xFFFFCF58) else KeyAccent)
        }
    }
}
