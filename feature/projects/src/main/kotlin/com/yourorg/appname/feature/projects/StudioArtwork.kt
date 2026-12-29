package com.yourorg.appname.feature.projects

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun StudioMark() {
    Canvas(Modifier.size(28.dp)) {
        val w = size.width
        repeat(3) { i ->
            val x = w*(.23f + i*.31f)
            drawLine(listOf(Color(0xff70f5de), Color(0xff36cffc), Color(0xff879aff))[i],
                Offset(x,w*.15f), Offset(x-w*.16f,w*.85f), w*.2f, StrokeCap.Round)
        }
    }
}

@Composable
internal fun WaveArtwork() {
    Canvas(Modifier.fillMaxSize().background(Brush.horizontalGradient(
        listOf(Color(0xff77f3da),Color(0xff52dcff),Color(0xff66b6ff))))) {
        val w = size.width
        val h = size.height
        for (i in 0..34) {
            val f = i/34f
            val line = Path().apply {
                moveTo(-w*.05f,h*(.1f+f))
                cubicTo(w*.17f,h*(1.4f-f),w*.12f,h*(.5f+f),w*.33f,h*1.3f)
                moveTo(w*.56f,h*1.2f)
                cubicTo(w*.8f,h*(1.3f-f),w*.86f,h*(-.6f+f),w*1.08f,h*(.66f-f))
            }
            drawPath(line,Color.White.copy(alpha=.35f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(.75.dp.toPx()))
        }
    }
}

@Composable
internal fun EmptyArtwork() {
    Box(Modifier.size(172.dp,104.dp), contentAlignment = Alignment.Center) {
        for (i in listOf(-1, 1, 0)) {
            val shape = RoundedCornerShape(13.dp)
            Box(Modifier.offset(x = (i*29).dp, y = (if (i == 0) 0 else 6).dp)
                .rotate(i*13f).size(84.dp,76.dp).clip(shape)
                .background(Brush.linearGradient(if (i == 0) listOf(Color(0xff20445b),Color(0xff111a29))
                    else listOf(Color(0xff242f47),Color(0xff141c2d))))
                .border(1.dp,Color(0xff466078),shape), contentAlignment = Alignment.Center) {
                if (i == 0) Icon(Icons.Rounded.PlayArrow,null,Modifier.size(38.dp),tint=Color(0xff73e5ff))
            }
        }
    }
}

private val covers = android.util.LruCache<String, Bitmap>(24)
private val decoder = Dispatchers.IO.limitedParallelism(2)

@Composable
internal fun ProjectCover(uri: String?, ratio: String) {
    val context = LocalContext.current
    val frame by produceState<Bitmap?>(null,uri) {
        value = uri?.let { covers.get(it) }
        if (uri != null && value == null) {
            value = withContext(decoder) {
                runCatching {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(context, Uri.parse(uri))
                        if (android.os.Build.VERSION.SDK_INT >= 27)
                            reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,384,384)
                        else reader.getFrameAtTime(0)?.let {
                            val factor = 384f/maxOf(it.width,it.height)
                            Bitmap.createScaledBitmap(it,(it.width*factor).toInt().coerceAtLeast(1),
                                (it.height*factor).toInt().coerceAtLeast(1),true)
                        }
                    } finally { reader.release() }
                }.getOrNull()?.also { covers.put(uri,it) }
            }
        }
    }
    Box(Modifier.size(66.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xff10151f))) {
        val cover = frame
        if (cover != null) Image(cover.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Icon(Icons.Rounded.MovieCreation,null,Modifier.align(Alignment.TopCenter).padding(top=10.dp),
            tint=Color(0xff9db4cf))
        Text(ratio,color=Color.White,fontSize=10.sp,lineHeight=13.sp,modifier=Modifier
            .align(Alignment.BottomStart).padding(4.dp).background(Color(0xc0000000),RoundedCornerShape(4.dp))
            .padding(horizontal=5.dp,vertical=2.dp))
    }
}
