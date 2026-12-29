package com.yourorg.appname.core.engine

import android.content.Context
import android.os.SystemClock
import android.util.Log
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
 *
 * Enables `experimentalSetEnableReplayableCache(true)` so paused edits (text, font,
 * overlay transforms, color sliders, effects) can call [refreshCurrentFrame] to re-run
 * the GPU effect graph without stalling on a decoder re-seek.
 */
@OptIn(UnstableApi::class)
class PreviewController(context: Context) {

    private val compositionPlayer = CompositionPlayer.Builder(context.applicationContext)
        .experimentalSetEnableReplayableCache(true)
        .build()
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var redrawWhenReady = false
    private var settlingSinceMs = 0L
    private var slowUntilMs = 0L
    val slowSeeks: Boolean get() = SystemClock.elapsedRealtime() < slowUntilMs
    private var pollingJob: Job? = null
    private var trailingRefreshJob: Job? = null
    private var totalDurationUs: Long = 0L
    private var hasComposition: Boolean = false
    private var hasRenderedFrame: Boolean = false
    private var isEnded: Boolean = false
    private var isReleased: Boolean = false
    private var lastRefreshMs: Long = 0L

    val player: Player
        get() = compositionPlayer

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionUs = MutableStateFlow(0L)
    val currentPositionUs: StateFlow<Long> = _currentPositionUs.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private val _waiting = MutableStateFlow(false)
    val waiting = _waiting.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (isReleased) return
            _waiting.value = awaitingPlayback(player.playWhenReady, player.isPlaying,
                player.playbackState == Player.STATE_ENDED, player.playerError != null)
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            if (isReleased) return
            if (playing && compositionPlayer.playbackState == Player.STATE_ENDED) {
                forceEndedUiState()
                return
            }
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
                    forceEndedUiState()
                }

                Player.STATE_READY -> {
                    hasRenderedFrame = true
                    if (!compositionPlayer.isPlaying) {
                        _isPlaying.value = false
                    }
                    if (redrawWhenReady && !compositionPlayer.playWhenReady) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - settlingSinceMs >= 350L) slowUntilMs = now + 60_000L
                        redrawWhenReady = false
                        refreshCurrentFrameThrottled()
                    }
                    syncCurrentPosition()
                }

                else -> Unit
            }
        }

        override fun onRenderedFirstFrame() {
            if (isReleased) return
            hasRenderedFrame = true
        }

        override fun onPlayerError(error: PlaybackException) {
            if (isReleased) return
            Log.w(TAG, "CompositionPlayer error: ${error.errorCodeName} - ${error.message}", error)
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
        redrawWhenReady = false
        endScrubbing()
        _playbackError.value = null
        stopPolling()
        trailingRefreshJob?.cancel()
        trailingRefreshJob = null
        compositionPlayer.playWhenReady = false
        compositionPlayer.pause()
        _isPlaying.value = false
        isEnded = false
        hasRenderedFrame = false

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
        compositionPlayer.setComposition(composition, clampedUs / 1_000L)
        compositionPlayer.prepare()
        _currentPositionUs.value = clampedUs
    }


    fun togglePlayPause() {
        if (isReleased || !hasComposition) return
        if (_isPlaying.value || compositionPlayer.isPlaying || compositionPlayer.playWhenReady) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        if (isReleased || !hasComposition) return
        redrawWhenReady = false
        endScrubbing()
        val atOrNearEnd = isEnded ||
            compositionPlayer.playbackState == Player.STATE_ENDED ||
            (totalDurationUs > 0L && _currentPositionUs.value >= (totalDurationUs - END_OF_TIMELINE_TOLERANCE_US))
        if (atOrNearEnd) {
            isEnded = false
            compositionPlayer.seekTo(0L)
            _currentPositionUs.value = 0L
        }
        if (compositionPlayer.playbackState == Player.STATE_IDLE) compositionPlayer.prepare()
        compositionPlayer.playWhenReady = true
        compositionPlayer.play()
    }

    fun pause() {
        if (isReleased) return
        compositionPlayer.playWhenReady = false
        compositionPlayer.pause()
        _isPlaying.value = false
        stopPolling()
    }

    /** Pause before entering Media3 scrub mode so leaving it never resumes playback. */
    fun previewScrub(positionUs: Long) {
        if (isReleased || !hasComposition) return
        if (!compositionPlayer.isScrubbingModeEnabled) {
            pause()
            compositionPlayer.setScrubbingModeEnabled(true)
        }
        dispatchSeek(scrubFrameUs(positionUs, totalDurationUs))
    }

    fun endScrubbing() {
        if (!isReleased && compositionPlayer.isScrubbingModeEnabled) {
            compositionPlayer.setScrubbingModeEnabled(false)
        }
    }

    fun settleScrub(positionUs: Long) {
        if (isReleased || !hasComposition) return
        if (compositionPlayer.playWhenReady) pause()
        val frameUs = scrubFrameUs(positionUs, totalDurationUs)
        endScrubbing()
        // Media3 reports the pending position during buffering. Let an identical seek finish.
        if (needsSettledSeek(frameUs, compositionPlayer.currentPosition,
                compositionPlayer.playbackState == Player.STATE_ENDED)) {
            dispatchSeek(frameUs)
        }
        settlingSinceMs = SystemClock.elapsedRealtime()
        redrawWhenReady = compositionPlayer.playbackState == Player.STATE_BUFFERING
        if (!redrawWhenReady && compositionPlayer.playbackState == Player.STATE_READY) {
            refreshCurrentFrameThrottled()
        }
    }

    fun seekToUs(positionUs: Long) {
        if (isReleased || !hasComposition) return
        endScrubbing()
        dispatchSeek(positionUs)
    }

    private fun dispatchSeek(positionUs: Long) {
        redrawWhenReady = false
        trailingRefreshJob?.cancel()
        val clampedUs = clampPositionUs(positionUs)
        isEnded = false
        compositionPlayer.seekTo(clampedUs / 1_000L)
        _currentPositionUs.value = clampedUs
    }

    /**
     * Immediately re-renders the current paused frame through Media3's GL effect graph
     * (`OverlayEffect`, `ColorAdjustmentEffect`, `ShaderEffectProgram`) without resetting position.
     * Safe no-op while playing or before a composition is loaded.
     */
    fun refreshCurrentFrame() {
        if (isReleased || !hasComposition || _isPlaying.value || compositionPlayer.isPlaying) return
        trailingRefreshJob?.cancel()
        trailingRefreshJob = null
        lastRefreshMs = SystemClock.elapsedRealtime()
        dispatchRedraw()
    }

    /**
     * Throttled variant of [refreshCurrentFrame] for continuous drags/typing/slider scrubs
     * while paused, with a guaranteed trailing refresh so the final edit always paints.
     */
    fun refreshCurrentFrameThrottled(minIntervalMs: Long = DEFAULT_REFRESH_THROTTLE_MS) {
        if (isReleased || !hasComposition || _isPlaying.value || compositionPlayer.isPlaying) return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastRefreshMs
        if (elapsed >= minIntervalMs) {
            trailingRefreshJob?.cancel()
            trailingRefreshJob = null
            lastRefreshMs = now
            dispatchRedraw()
        } else if (trailingRefreshJob?.isActive != true) {
            val waitMs = (minIntervalMs - elapsed).coerceAtLeast(16L)
            trailingRefreshJob = mainScope.launch {
                delay(waitMs)
                if (!isReleased && hasComposition && !_isPlaying.value && !compositionPlayer.isPlaying) {
                    lastRefreshMs = SystemClock.elapsedRealtime()
                    dispatchRedraw()
                }
            }
        }
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        stopPolling()
        trailingRefreshJob?.cancel()
        trailingRefreshJob = null
        compositionPlayer.removeListener(listener)
        compositionPlayer.release()
        mainScope.cancel()
    }

    private fun dispatchRedraw() {
        if (isReleased || !hasComposition) return
        if (hasRenderedFrame) {
            val redrew = runCatching {
                compositionPlayer.experimentalRedrawLastFrame()
                true
            }.onFailure { err ->
                Log.w(TAG, "experimentalRedrawLastFrame failed, falling back to seekTo: ${err.message}")
            }.getOrDefault(false)
            if (redrew) return
        }
        val clampedMs = clampPositionUs(_currentPositionUs.value) / 1_000L
        runCatching { compositionPlayer.seekTo(clampedMs) }
    }

    private fun forceEndedUiState() {
        isEnded = true
        compositionPlayer.playWhenReady = false
        compositionPlayer.pause()
        _isPlaying.value = false
        stopPolling()
        if (totalDurationUs > 0L) {
            _currentPositionUs.value = totalDurationUs
        }
    }

    private fun startPolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = mainScope.launch {
            while (isActive && !isReleased) {
                if (compositionPlayer.playbackState == Player.STATE_ENDED) {
                    forceEndedUiState()
                    break
                }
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
        private const val TAG = "PreviewController"
        private const val POLL_INTERVAL_MS = 33L
        const val DEFAULT_REFRESH_THROTTLE_MS = 65L
        const val END_OF_TIMELINE_TOLERANCE_US = 50_000L
    }
}

// The end timestamp is exclusive. Seek inside the last playable millisecond.
internal fun scrubFrameUs(positionUs: Long, durationUs: Long): Long =
    positionUs.coerceIn(0L, (durationUs - 1L).coerceAtLeast(0L))

internal fun needsSettledSeek(targetUs: Long, playerMs: Long, ended: Boolean): Boolean =
    ended || targetUs / 1_000L != playerMs

internal fun awaitingPlayback(requested: Boolean, playing: Boolean, ended: Boolean, failed: Boolean) =
    requested && !playing && !ended && !failed
