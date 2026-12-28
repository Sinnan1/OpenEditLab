package com.yourorg.appname.core.engine

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages live timeline preview playback via Media3 [CompositionPlayer].
 */
@OptIn(UnstableApi::class)
class PreviewController(context: Context) {

    private val compositionPlayer = CompositionPlayer.Builder(context.applicationContext).build()
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var pollingJob: Job? = null
    private var totalDurationUs: Long = 0L
    private var hasComposition: Boolean = false
    private var isEnded: Boolean = false
    private var isReleased: Boolean = false

    val player: Player
        get() = compositionPlayer

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionUs = MutableStateFlow(0L)
    val currentPositionUs: StateFlow<Long> = _currentPositionUs.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            if (isReleased) return
            _isPlaying.value = playing
            if (playing) {
                isEnded = false
                startPolling()
            } else {
                stopPolling()
                syncCurrentPosition()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (isReleased) return
            when (playbackState) {
                Player.STATE_ENDED -> {
                    isEnded = true
                    compositionPlayer.pause()
                    _isPlaying.value = false
                    stopPolling()
                    if (totalDurationUs > 0L) {
                        _currentPositionUs.value = totalDurationUs
                    }
                }

                Player.STATE_READY -> {
                    syncCurrentPosition()
                }

                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isReleased) return
            _playbackError.value = error.localizedMessage ?: "Playback error (${error.errorCodeName})"
            _isPlaying.value = false
            stopPolling()
        }
    }

    init {
        compositionPlayer.addListener(listener)
    }

    fun setComposition(
        composition: Composition?,
        seekPositionUs: Long = 0L,
        totalDurationUs: Long = 0L,
    ) {
        if (isReleased) return
        _playbackError.value = null
        stopPolling()
        compositionPlayer.pause()
        _isPlaying.value = false
        isEnded = false

        if (composition == null) {
            hasComposition = false
            this.totalDurationUs = 0L
            _currentPositionUs.value = 0L
            compositionPlayer.stop()
            compositionPlayer.clearMediaItems()
            return
        }

        hasComposition = true
        this.totalDurationUs = totalDurationUs.coerceAtLeast(0L)
        val clampedUs = clampPositionUs(seekPositionUs)
        compositionPlayer.playWhenReady = false
        compositionPlayer.setComposition(composition, clampedUs / 1_000L)
        compositionPlayer.prepare()
        _currentPositionUs.value = clampedUs
    }

    fun togglePlayPause() {
        if (isReleased || !hasComposition) return
        if (_isPlaying.value || compositionPlayer.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        if (isReleased || !hasComposition) return
        if (isEnded || (totalDurationUs > 0L && _currentPositionUs.value >= totalDurationUs)) {
            isEnded = false
            compositionPlayer.seekTo(0L)
            _currentPositionUs.value = 0L
        }
        compositionPlayer.play()
    }

    fun pause() {
        if (isReleased) return
        compositionPlayer.pause()
        stopPolling()
    }

    fun seekToUs(positionUs: Long) {
        if (isReleased || !hasComposition) return
        val clampedUs = clampPositionUs(positionUs)
        isEnded = false
        compositionPlayer.seekTo(clampedUs / 1_000L)
        _currentPositionUs.value = clampedUs
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        stopPolling()
        compositionPlayer.removeListener(listener)
        compositionPlayer.release()
        mainScope.cancel()
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = mainScope.launch {
            while (isActive && !isReleased) {
                syncCurrentPosition()
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun syncCurrentPosition() {
        val rawUs = (compositionPlayer.currentPosition.coerceAtLeast(0L)) * 1_000L
        _currentPositionUs.value = clampPositionUs(rawUs)
    }

    private fun clampPositionUs(positionUs: Long): Long =
        if (totalDurationUs > 0L) {
            positionUs.coerceIn(0L, totalDurationUs)
        } else {
            positionUs.coerceAtLeast(0L)
        }

    companion object {
        private const val POLL_INTERVAL_MS = 33L
    }
}
