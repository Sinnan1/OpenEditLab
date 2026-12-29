package com.yourorg.appname.feature.editor

import android.Manifest.permission.*
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.provider.MediaStore.Video
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import android.provider.MediaStore.Images
import android.util.Size
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val Mint = Color(0xFF56E5CE)
private data class GalleryClip(val id: Long, val added: Long, val duration: String?) {
    val video get() = duration != null
    val uri = ContentUris.withAppendedId(if (video) Video.Media.EXTERNAL_CONTENT_URI else Images.Media.EXTERNAL_CONTENT_URI, id)
}

private fun Context.readMedia(video: Boolean): List<GalleryClip> = buildList {
    val collection = if (video) Video.Media.EXTERNAL_CONTENT_URI else Images.Media.EXTERNAL_CONTENT_URI
    val columns = if (video) arrayOf("_id", "date_added", "duration") else arrayOf("_id", "date_added")
    try {
        contentResolver.query(collection, columns, "_size > 0", null, "date_added DESC, _id DESC")?.use { rows ->
            while (rows.moveToNext()) {
                val seconds = if (video) rows.getLong(2) / 1000 else 0L
                add(GalleryClip(rows.getLong(0), rows.getLong(1), if (video)
                    String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60) else null))
            }
        }
    } catch (_: SecurityException) { /* Access may change while the gallery is open. */ }
}

@Composable
internal fun VideoGallery(overlay: Boolean, onDismiss: () -> Unit, onBrowse: () -> Unit, onAdd: (List<Uri>) -> Unit) {
    val context = LocalContext.current
    val permissions = when {
        SDK_INT < 33 -> listOf(READ_EXTERNAL_STORAGE)
        overlay -> listOf(READ_MEDIA_VIDEO, READ_MEDIA_IMAGES)
        else -> listOf(READ_MEDIA_VIDEO)
    }
    val grid = rememberLazyGridState()
    val title = if (overlay) "Photos & videos" else "Videos"
    var refresh by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    var videos by remember { mutableStateOf<List<GalleryClip>?>(null) }
    var selected by remember { mutableStateOf(emptyList<GalleryClip>()) }
    var preview by remember { mutableStateOf<GalleryClip?>(null) }
    var access by remember { mutableStateOf(false) }
    var limited by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose { }
    }
    LaunchedEffect(refresh) {
        fun granted(name: String) = context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        val partial = SDK_INT >= 34 && granted(READ_MEDIA_VISUAL_USER_SELECTED)
        access = permissions.any(::granted) || partial
        limited = access && !permissions.all(::granted)
        val items = if (access) withContext(Dispatchers.IO) {
            if (overlay) (context.readMedia(true) + context.readMedia(false)).sortedByDescending { it.added }
            else context.readMedia(true)
        } else emptyList()
        val available = items.toHashSet()
        selected = selected.filter { it in available }
        preview = preview?.takeIf { it in available }
        videos = items
    }
    fun toggle(item: GalleryClip) {
        selected = when {
            item in selected -> selected - item
            overlay -> listOf(item)
            else -> selected + item
        }
    }
    fun back() {
        if (preview != null) preview = null else onDismiss()
    }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Mint, onPrimary = Color.Black)) {
            Column(Modifier.fillMaxSize().background(Color(0xFF121214)).safeDrawingPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val clips = videos.orEmpty()
                val pager = if (preview != null && clips.isNotEmpty()) {
                    rememberPagerState(initialPage = clips.indexOf(preview).coerceAtLeast(0)) { clips.size }
                } else null
                val current = pager?.let { clips.getOrNull(it.currentPage) }
                LaunchedEffect(pager?.settledPage) {
                    if (pager != null) {
                        preview = clips.getOrNull(pager.settledPage)
                        if (grid.layoutInfo.visibleItemsInfo.none { it.index == pager.settledPage })
                            grid.scrollToItem(pager.settledPage)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(::back) { Text(if (current == null) "Close" else "Back") }
                    Text(if (pager == null) title else "${pager.currentPage + 1} / ${clips.size}", Modifier.weight(1f),
                        color = Color.White, style = MaterialTheme.typography.titleMedium)
                    if (selected.isEmpty() && current == null) TextButton(onBrowse) { Text("Browse files") }
                }
                if ((!access || limited) && videos != null && current == null) {
                    TextButton({
                        request.launch((if (SDK_INT >= 34) permissions + READ_MEDIA_VISUAL_USER_SELECTED
                            else permissions).toTypedArray())
                    }) { Text(if (limited) "Manage access" else "Allow access") }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        pager != null -> HorizontalPager(pager, Modifier.fillMaxSize(), key = { clips[it].uri.toString() }) { index ->
                            val item = clips[index]
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                GalleryStill(item)
                                if (item.video && index == pager.settledPage && !pager.isScrollInProgress) {
                                    key(item.uri) { ClipPlayback(item) }
                                }
                            }
                        }
                        videos == null -> CircularProgressIndicator()
                        clips.isEmpty() -> Text(if (access) "No media available" else "Allow access or browse files.",
                            Modifier.padding(24.dp), color = Color.White)
                        else -> LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), state = grid,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            items(clips, key = { it.uri.toString() }) { clip ->
                                ClipTile(clip, selected.indexOf(clip) + 1, { preview = clip }, { toggle(clip) })
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (current != null && !overlay) TextButton({ toggle(current) }) {
                        Text(if (current in selected) "Deselect" else "Select")
                    } else if (selected.isNotEmpty()) TextButton({ selected = emptyList() }) { Text("Clear") }
                    Spacer(Modifier.weight(1f))
                    val chosen = if (overlay && current != null) listOf(current) else selected
                    Button({ onAdd(chosen.map { it.uri }) }, enabled = chosen.isNotEmpty() && pager?.isScrollInProgress != true) {
                        Text(if (overlay && current != null) "Add overlay" else "Add (" + chosen.size + ")")
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipTile(clip: GalleryClip, number: Int, open: () -> Unit, toggle: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val thumbnail by produceState<android.graphics.Bitmap?>(null, clip) {
        value = withContext(Dispatchers.IO) {
            try {
                if (SDK_INT >= 29) resolver.loadThumbnail(clip.uri, Size(384, 384), null)
                else if (clip.video) Video.Thumbnails.getThumbnail(resolver, clip.id, Video.Thumbnails.MINI_KIND, null)
                else Images.Thumbnails.getThumbnail(resolver, clip.id, Images.Thumbnails.MINI_KIND, null)
            } catch (_: java.io.IOException) { null }
              catch (_: SecurityException) { null }
        }
    }
    Box(Modifier.aspectRatio(1f).background(Color.DarkGray).clickable(onClickLabel = "Preview", onClick = open)) {
        thumbnail?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (number > 0) Box(Modifier.matchParentSize().border(2.dp, Mint))
        if (clip.duration != null) Text(clip.duration, Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = .6f)).padding(4.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium)
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClickLabel = if (number > 0) "Deselect" else "Select", onClick = toggle)
            .padding(11.dp).background(if (number > 0) Mint else Color.Black.copy(alpha = .45f), CircleShape)
            .border(1.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
            if (number > 0) Text(number.toString(), color = Color.Black)
        }
    }
}

@Composable
private fun GalleryStill(clip: GalleryClip) {
    val resolver = LocalContext.current.contentResolver
    var failed by remember(clip) { mutableStateOf(false) }
    val bitmap by produceState<android.graphics.Bitmap?>(null, clip) {
        value = withContext(Dispatchers.IO) {
            try {
                if (SDK_INT >= 29) resolver.loadThumbnail(clip.uri, Size(1280, 1280), null)
                else if (clip.video) Video.Thumbnails.getThumbnail(resolver, clip.id, Video.Thumbnails.MINI_KIND, null)
                else {
                    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(clip.uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                    opts.inJustDecodeBounds = false
                    opts.inSampleSize = 1
                    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1600) opts.inSampleSize *= 2
                    resolver.openInputStream(clip.uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                }
            } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null }
        }
        failed = value == null
    }
    bitmap?.let { Image(it.asImageBitmap(), "Preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    if (failed) Text("Preview unavailable", color = Color.White)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun ClipPlayback(clip: GalleryClip) {
    val context = LocalContext.current
    val player = remember(clip) { ExoPlayer.Builder(context).build() }
    var ratio by remember { mutableFloatStateOf(1f) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    val pauseState by rememberUpdatedState(paused)
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.height > 0 && size.width > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onRenderedFirstFrame() { ready = true }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { failed = true }
        }
        player.addListener(listener)
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItem(MediaItem.fromUri(clip.uri))
        player.prepare()
        onDispose { player.removeListener(listener); player.release() }
    }
    LifecycleResumeEffect(player) {
        if (!pauseState) player.play()
        onPauseOrDispose { player.pause() }
    }
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "Play or pause") {
        paused = !paused
        if (paused) player.pause() else player.play()
    }, contentAlignment = Alignment.Center) {
        if (ready) Box(Modifier.matchParentSize().background(Color.Black))
        PlayerSurface(player = player, surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            modifier = Modifier.aspectRatio(ratio))
        if (failed || paused) Text(if (failed) "Video unavailable" else "▶",
            Modifier.background(Color.Black.copy(alpha = .7f), CircleShape).padding(16.dp), color = Color.White)
        if (paused && !failed && player.duration > 0L) {
            var position by remember { mutableFloatStateOf(player.currentPosition.toFloat()) }
            Slider(value = position, onValueChange = { position = it },
                valueRange = 0f..player.duration.toFloat(),
                onValueChangeFinished = { player.seekTo(position.toLong()) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp))
        }
    }
}
