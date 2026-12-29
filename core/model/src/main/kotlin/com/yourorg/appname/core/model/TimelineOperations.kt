package com.yourorg.appname.core.model

/** Pure, side-effect-free timeline editing operations on [Project]. */
object TimelineOperations {
    const val MIN_CLIP_DURATION_US: Long = 200_000L
    const val MIN_VOLUME: Float = 0f
    const val MAX_VOLUME: Float = 2f
    const val MIN_OVERLAY_SCALE: Float = 0.05f
    const val MAX_OVERLAY_SCALE: Float = 3.0f
    const val MIN_VIDEO_SCALE: Float = 0.25f
    const val MAX_VIDEO_SCALE: Float = 5.0f
    const val MIN_VIDEO_OFFSET_NORM: Float = -2.0f
    const val MAX_VIDEO_OFFSET_NORM: Float = 2.0f
    const val MIN_TEXT_FONT_SIZE_SP: Float = 12f
    const val MAX_TEXT_FONT_SIZE_SP: Float = 96f
    const val MIN_LYRIC_Y_NORM: Float = 0.10f
    const val MAX_LYRIC_Y_NORM: Float = 0.92f
    const val MIN_LYRIC_FONT_SIZE_SP: Float = 14f
    const val MAX_LYRIC_FONT_SIZE_SP: Float = 56f
    const val MIN_BEAT_MARKER_SPACING_US: Long = 80_000L
    const val DEFAULT_BEAT_REMOVE_TOLERANCE_US: Long = 150_000L

    fun appendClip(project: Project, clip: VideoClip): Project =
        project.copy(videoClips = project.videoClips + clip)

    fun setTransition(
        project: Project, clipId: String, style: CutStyle?, durationUs: Long, all: Boolean,
    ): Project {
        val clips = project.videoClips
        if (clips.dropLast(1).none { it.id == clipId }) return project
        return project.copy(videoClips = clips.mapIndexed { i, clip ->
            if (i == clips.lastIndex || (!all && clip.id != clipId)) return@mapIndexed clip
            val duration = minOf(durationUs, clip.trimmedDurationUs, clips[i + 1].trimmedDurationUs)
            val node = if (style == null || duration <= 0L) null else
                TransitionNode(clip.outTransition?.id ?: "cut-${clip.id}", style.name, duration)
            clip.copy(outTransition = node)
        })
    }

    fun reorderVideo(project: Project, id: String, to: Int, linked: Boolean): Project {
        val clips = project.videoClips.toMutableList()
        val from = clips.indexOfFirst { it.id == id }
        if (from < 0 || to !in clips.indices || from == to) return project
        clips.add(to, clips.removeAt(from))
        val result = project.copy(videoClips = clips)
        if (!linked) return result

        // Only move layers contained in one shot. Music spanning cuts stays on the project clock.
        var cursor = 0L
        val starts = clips.associate { clip ->
            val start = cursor
            cursor += clip.trimmedDurationUs
            clip.id to start
        }
        fun shift(start: Long, end: Long): Long {
            var left = 0L
            for (clip in project.videoClips) {
                val right = left + clip.trimmedDurationUs
                if (start >= left && end <= right) return starts.getValue(clip.id) - left
                left = right
            }
            return 0L
        }
        return result.copy(
            audioClips = project.audioClips.map {
                it.copy(timelineStartUs = it.timelineStartUs + shift(it.timelineStartUs, it.timelineEndUs))
            },
            imageOverlays = project.imageOverlays.map {
                val delta = shift(it.startUs, it.endUs)
                it.copy(startUs = it.startUs + delta, endUs = it.endUs + delta)
            },
            textOverlays = project.textOverlays.map {
                val delta = shift(it.startUs, it.endUs)
                it.copy(startUs = it.startUs + delta, endUs = it.endUs + delta)
            },
            lyricCues = project.lyricCues.map { cue ->
                val delta = shift(cue.startUs, cue.endUs)
                cue.copy(startUs = cue.startUs + delta, endUs = cue.endUs + delta,
                    words = cue.words.map { it.copy(startUs = it.startUs + delta, endUs = it.endUs + delta) })
            }.sortedBy { it.startUs },
        )
    }

    fun trimClip(
        project: Project,
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
        rippleLinkedLayers: Boolean = false,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project

        val clip = project.videoClips[clipIndex]
        val sourceDurationUs = clip.sourceDurationUs.coerceAtLeast(0L)
        if (sourceDurationUs <= MIN_CLIP_DURATION_US) {
            val clampedClip = clip.copy(trimStartUs = 0L, trimEndUs = sourceDurationUs)
            return project.replaceClipAt(clipIndex, clampedClip)
        }

        val movedStart = newTrimStartUs != clip.trimStartUs
        val movedEnd = newTrimEndUs != clip.trimEndUs

        val clampedStart: Long
        val clampedEnd: Long
        if (movedStart && !movedEnd) {
            clampedEnd = clip.trimEndUs.coerceIn(MIN_CLIP_DURATION_US, sourceDurationUs)
            clampedStart = newTrimStartUs.coerceIn(0L, clampedEnd - MIN_CLIP_DURATION_US)
        } else {
            clampedStart = newTrimStartUs.coerceIn(0L, sourceDurationUs - MIN_CLIP_DURATION_US)
            clampedEnd = newTrimEndUs.coerceIn(clampedStart + MIN_CLIP_DURATION_US, sourceDurationUs)
        }

        val updated = clip.copy(trimStartUs = clampedStart, trimEndUs = clampedEnd)
        if (updated == clip) return project

        val oldClipStartUs = clipStartPositionUs(project, clipId) ?: 0L
        val oldClipEndUs = oldClipStartUs + clip.trimmedDurationUs
        val deltaUs = updated.trimmedDurationUs - clip.trimmedDurationUs

        val afterTrim = project.replaceClipAt(clipIndex, updated)
        return if (rippleLinkedLayers && deltaUs != 0L) {
            rippleSecondaryLayers(
                project = afterTrim,
                editPointUs = oldClipEndUs,
                deltaUs = deltaUs,
                deletedEndUs = null,
            )
        } else {
            afterTrim
        }
    }

    fun trimVideoClip(
        project: Project,
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
        rippleLinkedLayers: Boolean = false,
    ): Project = trimClip(project, clipId, newTrimStartUs, newTrimEndUs, rippleLinkedLayers)

    fun splitClipAtTimelinePosition(
        project: Project,
        timelinePositionUs: Long,
        newClipId: String,
    ): Project {
        var cursorUs = 0L
        for (index in project.videoClips.indices) {
            val clip = project.videoClips[index]
            val clipDurationUs = clip.trimmedDurationUs
            val clipEndUs = cursorUs + clipDurationUs

            if (timelinePositionUs in cursorUs until clipEndUs) {
                val offsetInClipUs = timelinePositionUs - cursorUs
                val remainingUs = clipDurationUs - offsetInClipUs
                if (offsetInClipUs < MIN_CLIP_DURATION_US || remainingUs < MIN_CLIP_DURATION_US) {
                    return project
                }

                val splitSourceUs = clip.trimStartUs + offsetInClipUs
                val firstHalf = clip.copy(
                    trimEndUs = splitSourceUs,
                    outTransition = null,
                )
                val secondHalf = clip.copy(
                    id = newClipId,
                    trimStartUs = splitSourceUs,
                )
                val updatedClips = buildList(project.videoClips.size + 1) {
                    addAll(project.videoClips.subList(0, index))
                    add(firstHalf)
                    add(secondHalf)
                    addAll(project.videoClips.subList(index + 1, project.videoClips.size))
                }
                return project.copy(videoClips = updatedClips)
            }
            cursorUs = clipEndUs
        }
        return project
    }

    fun deleteClip(
        project: Project,
        clipId: String,
        rippleLinkedLayers: Boolean = false,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val targetClip = project.videoClips[clipIndex]
        val deletedStartUs = clipStartPositionUs(project, clipId) ?: 0L
        val deletedDurationUs = targetClip.trimmedDurationUs
        val deletedEndUs = deletedStartUs + deletedDurationUs

        val updatedClips = project.videoClips.filterNot { it.id == clipId }
        val afterDelete = project.copy(videoClips = updatedClips)
        return if (rippleLinkedLayers && deletedDurationUs > 0L) {
            rippleSecondaryLayers(
                project = afterDelete,
                editPointUs = deletedStartUs,
                deltaUs = -deletedDurationUs,
                deletedEndUs = deletedEndUs,
            )
        } else {
            afterDelete
        }
    }

    fun deleteVideoClip(
        project: Project,
        clipId: String,
        rippleLinkedLayers: Boolean = false,
    ): Project = deleteClip(project, clipId, rippleLinkedLayers)

    /**
     * Shifts downstream secondary layers (`imageOverlays`, `textOverlays`, `lyricCues` incl. nested
     * `LyricWord` timings, and `audioClips.timelineStartUs`) to stay locked to main video edits.
     *
     * When [deletedEndUs] is provided (clip deletion), layers whose start falls inside
     * `[editPointUs, deletedEndUs)` are clamped safely to [editPointUs] preserving duration.
     */
    fun rippleSecondaryLayers(
        project: Project,
        editPointUs: Long,
        deltaUs: Long,
        deletedEndUs: Long? = null,
    ): Project {
        if (deltaUs == 0L) return project
        val safeEditPointUs = editPointUs.coerceAtLeast(0L)
        val downstreamThresholdUs = deletedEndUs ?: safeEditPointUs

        fun shiftStart(originalStartUs: Long): Long = when {
            originalStartUs >= downstreamThresholdUs -> (originalStartUs + deltaUs).coerceAtLeast(0L)
            deletedEndUs != null && originalStartUs in safeEditPointUs until deletedEndUs -> safeEditPointUs
            else -> originalStartUs
        }

        val updatedImages = project.imageOverlays.map { overlay ->
            val nextStart = shiftStart(overlay.startUs)
            if (nextStart == overlay.startUs) {
                overlay
            } else {
                overlay.copy(startUs = nextStart, endUs = nextStart + overlay.durationUs)
            }
        }

        val updatedTexts = project.textOverlays.map { overlay ->
            val nextStart = shiftStart(overlay.startUs)
            if (nextStart == overlay.startUs) {
                overlay
            } else {
                overlay.copy(startUs = nextStart, endUs = nextStart + overlay.durationUs)
            }
        }

        val updatedLyrics = project.lyricCues.map { cue ->
            val nextStart = shiftStart(cue.startUs)
            val appliedDelta = nextStart - cue.startUs
            if (appliedDelta == 0L) {
                cue
            } else {
                val durationUs = (cue.endUs - cue.startUs).coerceAtLeast(0L)
                cue.copy(
                    startUs = nextStart,
                    endUs = nextStart + durationUs,
                    words = cue.words.map { word ->
                        val wDur = (word.endUs - word.startUs).coerceAtLeast(0L)
                        val wStart = (word.startUs + appliedDelta).coerceAtLeast(0L)
                        word.copy(startUs = wStart, endUs = wStart + wDur)
                    },
                )
            }
        }

        val updatedAudio = project.audioClips.map { audio ->
            val nextTimelineStart = shiftStart(audio.timelineStartUs)
            if (nextTimelineStart == audio.timelineStartUs) {
                audio
            } else {
                // Keep sourceDurationUs, trimStartUs, trimEndUs & source-relative beatMarkersUs intact.
                audio.copy(timelineStartUs = nextTimelineStart)
            }
        }

        return project.copy(
            imageOverlays = updatedImages,
            textOverlays = updatedTexts,
            lyricCues = updatedLyrics,
            audioClips = updatedAudio,
        )
    }

    fun updateClipAdjustments(
        project: Project,
        clipId: String,
        adjustments: AdjustmentParams,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val updated = project.videoClips[clipIndex].copy(adjustments = adjustments)
        return project.replaceClipAt(clipIndex, updated)
    }

    fun updateVideoClipVolume(
        project: Project,
        clipId: String,
        volume: Float,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val clampedVolume = volume.coerceIn(MIN_VOLUME, MAX_VOLUME)
        val clip = project.videoClips[clipIndex]
        if (clip.volume == clampedVolume) return project
        return project.replaceClipAt(clipIndex, clip.copy(volume = clampedVolume))
    }

    fun updateVideoClipTransform(
        project: Project,
        clipId: String,
        transform: VideoTransform,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val clip = project.videoClips[clipIndex]
        val clamped = clampVideoTransform(transform)
        if (clip.transform == clamped) return project
        return project.replaceClipAt(clipIndex, clip.copy(transform = clamped))
    }

    fun resetVideoClipTransform(
        project: Project,
        clipId: String,
    ): Project = updateVideoClipTransform(project, clipId, VideoTransform())

    fun clampVideoTransform(transform: VideoTransform): VideoTransform = VideoTransform(
        scale = transform.scale.coerceIn(MIN_VIDEO_SCALE, MAX_VIDEO_SCALE),
        offsetXNorm = transform.offsetXNorm.coerceIn(MIN_VIDEO_OFFSET_NORM, MAX_VIDEO_OFFSET_NORM),
        offsetYNorm = transform.offsetYNorm.coerceIn(MIN_VIDEO_OFFSET_NORM, MAX_VIDEO_OFFSET_NORM),
        rotationDegrees = normalizeRotationDegrees(transform.rotationDegrees),
    )

    fun normalizeRotationDegrees(degrees: Float): Float {
        var r = degrees % 360f
        if (r > 180f) r -= 360f
        if (r <= -180f) r += 360f
        return r
    }

    /**
     * Returns the exact uniform scale (`>= 1f`) needed so a `LAYOUT_SCALE_TO_FIT` clip
     * fills 100% of the output canvas with zero black bars (e.g. `16:9` in `9:16` -> `~3.16x`).
     */
    fun computeFillScale(
        clipWidth: Int,
        clipHeight: Int,
        canvasWidth: Int,
        canvasHeight: Int,
    ): Float {
        if (clipWidth <= 0 || clipHeight <= 0 || canvasWidth <= 0 || canvasHeight <= 0) {
            return 1f
        }
        val clipAspect = clipWidth.toFloat() / clipHeight.toFloat()
        val canvasAspect = canvasWidth.toFloat() / canvasHeight.toFloat()
        val ratio = if (clipAspect > canvasAspect) {
            clipAspect / canvasAspect
        } else {
            canvasAspect / clipAspect
        }
        return ratio.coerceIn(1f, MAX_VIDEO_SCALE)
    }

    // ---- Audio layers ----

    fun addAudioClip(
        project: Project,
        clip: AudioClip,
    ): Project {
        val safeStart = clip.timelineStartUs.coerceAtLeast(0L)
        val safeSource = clip.sourceDurationUs.coerceAtLeast(0L)
        val safeTrimStart = clip.trimStartUs.coerceIn(0L, safeSource)
        val safeTrimEnd = clip.trimEndUs.coerceIn(safeTrimStart, safeSource)
        val durationUs = (safeTrimEnd - safeTrimStart).coerceAtLeast(0L)
        val lane = findLowestFreeAudioLane(
            existing = project.audioClips,
            startUs = safeStart,
            endUs = safeStart + durationUs,
            excludeClipId = clip.id,
        )
        val normalized = clip.copy(
            sourceDurationUs = safeSource,
            timelineStartUs = safeStart,
            trimStartUs = safeTrimStart,
            trimEndUs = safeTrimEnd,
            volume = clip.volume.coerceIn(MIN_VOLUME, MAX_VOLUME),
            laneIndex = lane,
        )
        return project.copy(audioClips = project.audioClips + normalized)
    }

    fun moveAudioClip(
        project: Project,
        clipId: String,
        newTimelineStartUs: Long,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val clampedStart = newTimelineStartUs.coerceAtLeast(0L)
        val endUs = clampedStart + clip.trimmedDurationUs
        val newLane = findLowestFreeAudioLane(
            existing = project.audioClips,
            startUs = clampedStart,
            endUs = endUs,
            excludeClipId = clipId,
        )
        val updated = clip.copy(timelineStartUs = clampedStart, laneIndex = newLane)
        if (updated == clip) return project
        return project.replaceAudioClipAt(index, updated)
    }

    fun trimAudioClip(
        project: Project,
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val sourceDurationUs = clip.sourceDurationUs.coerceAtLeast(0L)
        val (clampedStart, clampedEnd) = if (sourceDurationUs <= MIN_CLIP_DURATION_US) {
            0L to sourceDurationUs
        } else {
            val movedStart = newTrimStartUs != clip.trimStartUs
            val movedEnd = newTrimEndUs != clip.trimEndUs
            if (movedStart && !movedEnd) {
                val end = clip.trimEndUs.coerceIn(MIN_CLIP_DURATION_US, sourceDurationUs)
                val earliest = (clip.trimStartUs - clip.timelineStartUs).coerceAtLeast(0L)
                newTrimStartUs.coerceIn(earliest, end - MIN_CLIP_DURATION_US) to end
            } else {
                val start = newTrimStartUs.coerceIn(0L, sourceDurationUs - MIN_CLIP_DURATION_US)
                start to newTrimEndUs.coerceIn(start + MIN_CLIP_DURATION_US, sourceDurationUs)
            }
        }
        val newStartTimelineUs = if (newTrimEndUs == clip.trimEndUs) {
            clip.timelineStartUs + (clampedStart - clip.trimStartUs)
        } else clip.timelineStartUs
        val newEndTimelineUs = newStartTimelineUs + (clampedEnd - clampedStart)
        val newLane = findLowestFreeAudioLane(
            existing = project.audioClips,
            startUs = newStartTimelineUs,
            endUs = newEndTimelineUs,
            excludeClipId = clipId,
        )
        val updated = clip.copy(
            timelineStartUs = newStartTimelineUs,
            trimStartUs = clampedStart,
            trimEndUs = clampedEnd,
            laneIndex = newLane,
        )
        if (updated == clip) return project
        return project.replaceAudioClipAt(index, updated)
    }

    /**
     * Slips the audio clip's `[trimStartUs, trimEndUs]` window inside `[0, sourceDurationUs]`
     * while preserving its `timelineStartUs` and effective playable duration so users can pick
     * which part of a long song (e.g. vocals/chorus) plays under a short video.
     */
    fun slipAudioClipSource(
        project: Project,
        clipId: String,
        newTrimStartUs: Long,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val sourceDurationUs = clip.sourceDurationUs.coerceAtLeast(0L)
        val totalVideoUs = project.totalDurationUs
        val remainingVideoUs = (totalVideoUs - clip.timelineStartUs).coerceAtLeast(0L)
        val windowDurationUs = if (totalVideoUs > 0L && remainingVideoUs > 0L) {
            minOf(clip.trimmedDurationUs, remainingVideoUs)
        } else {
            clip.trimmedDurationUs
        }.coerceIn(0L, sourceDurationUs)

        val maxStartUs = (sourceDurationUs - windowDurationUs).coerceAtLeast(0L)
        val clampedStart = newTrimStartUs.coerceIn(0L, maxStartUs)
        val clampedEnd = clampedStart + windowDurationUs
        if (clampedStart == clip.trimStartUs && clampedEnd == clip.trimEndUs) return project
        return project.replaceAudioClipAt(
            index,
            clip.copy(trimStartUs = clampedStart, trimEndUs = clampedEnd),
        )
    }

    fun updateAudioClipVolume(
        project: Project,
        clipId: String,
        volume: Float,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val clampedVolume = volume.coerceIn(MIN_VOLUME, MAX_VOLUME)
        if (clip.volume == clampedVolume) return project
        return project.replaceAudioClipAt(index, clip.copy(volume = clampedVolume))
    }

    fun deleteAudioClip(
        project: Project,
        clipId: String,
    ): Project {
        val updated = project.audioClips.filterNot { it.id == clipId }
        if (updated.size == project.audioClips.size) return project
        return project.copy(audioClips = updated)
    }

    /**
     * Replaces an audio clip's source-relative beat markers (sorted, clamped to `[0, sourceDurationUs]`,
     * and deduplicated within [MIN_BEAT_MARKER_SPACING_US]) and optional [bpm].
     */
    fun setAudioBeatMarkers(
        project: Project,
        clipId: String,
        markersUs: List<Long>,
        bpm: Float?,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val maxSourceUs = clip.sourceDurationUs.coerceAtLeast(0L)
        val normalized = normalizeBeatMarkers(markersUs, maxSourceUs)
        val safeBpm = bpm?.takeIf { it > 0f && it.isFinite() }
        if (clip.beatMarkersUs == normalized && clip.detectedBpm == safeBpm) return project
        return project.replaceAudioClipAt(
            index,
            clip.copy(beatMarkersUs = normalized, detectedBpm = safeBpm),
        )
    }

    fun addAudioBeatMarker(
        project: Project,
        clipId: String,
        sourceTimestampUs: Long,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        val maxSourceUs = clip.sourceDurationUs.coerceAtLeast(0L)
        val candidate = sourceTimestampUs.coerceIn(0L, maxSourceUs)
        if (clip.beatMarkersUs.any { kotlin.math.abs(it - candidate) < MIN_BEAT_MARKER_SPACING_US }) {
            return project
        }
        val normalized = normalizeBeatMarkers(clip.beatMarkersUs + candidate, maxSourceUs)
        return project.replaceAudioClipAt(index, clip.copy(beatMarkersUs = normalized))
    }

    fun removeAudioBeatMarkerNear(
        project: Project,
        clipId: String,
        sourceTimestampUs: Long,
        toleranceUs: Long = DEFAULT_BEAT_REMOVE_TOLERANCE_US,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        if (clip.beatMarkersUs.isEmpty()) return project
        val nearestIdx = clip.beatMarkersUs.indices.minByOrNull { i ->
            kotlin.math.abs(clip.beatMarkersUs[i] - sourceTimestampUs)
        } ?: return project
        if (kotlin.math.abs(clip.beatMarkersUs[nearestIdx] - sourceTimestampUs) > toleranceUs) {
            return project
        }
        val remaining = clip.beatMarkersUs.toMutableList().apply { removeAt(nearestIdx) }
        return project.replaceAudioClipAt(index, clip.copy(beatMarkersUs = remaining))
    }

    fun clearAudioBeatMarkers(
        project: Project,
        clipId: String,
    ): Project {
        val index = project.audioClips.indexOfFirst { it.id == clipId }
        if (index == -1) return project
        val clip = project.audioClips[index]
        if (clip.beatMarkersUs.isEmpty() && clip.detectedBpm == null) return project
        return project.replaceAudioClipAt(
            index,
            clip.copy(beatMarkersUs = emptyList(), detectedBpm = null),
        )
    }

    private fun normalizeBeatMarkers(
        markersUs: List<Long>,
        maxSourceUs: Long,
    ): List<Long> {
        if (markersUs.isEmpty()) return emptyList()
        val sorted = markersUs
            .map { it.coerceIn(0L, maxSourceUs) }
            .sorted()
        val deduped = ArrayList<Long>(sorted.size)
        for (marker in sorted) {
            if (deduped.isEmpty() || marker - deduped.last() >= MIN_BEAT_MARKER_SPACING_US) {
                deduped.add(marker)
            }
        }
        return deduped
    }

    // ---- Image overlay layers ----

    fun addImageOverlay(
        project: Project,
        overlay: ImageOverlay,
    ): Project {
        val nextZ = (project.imageOverlays.maxOfOrNull { it.zIndex } ?: -1) + 1
        val safeStart = overlay.startUs.coerceAtLeast(0L)
        val safeEnd = if (overlay.video == null) overlay.endUs.coerceAtLeast(safeStart + MIN_CLIP_DURATION_US)
        else {
            val remaining = overlay.video.durationUs - overlay.video.trimStartUs
            if (remaining <= 0 || safeStart >= project.totalDurationUs) return project
            minOf(overlay.endUs.coerceAtLeast(safeStart + 1), safeStart + remaining, project.totalDurationUs)
        }
        val normalized = overlay.copy(
            startUs = safeStart,
            endUs = safeEnd,
            xNorm = overlay.xNorm.coerceIn(0f, 1f),
            yNorm = overlay.yNorm.coerceIn(0f, 1f),
            scale = overlay.scale.coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE),
            opacity = overlay.opacity.coerceIn(0f, 1f),
            zIndex = nextZ,
        )
        return project.copy(imageOverlays = project.imageOverlays + normalized)
    }

    fun moveImageOverlay(
        project: Project,
        overlayId: String,
        newStartUs: Long,
    ): Project {
        val index = project.imageOverlays.indexOfFirst { it.id == overlayId }
        if (index == -1) return project
        val overlay = project.imageOverlays[index]
        val durationUs = overlay.durationUs
        val clampedStart = if (overlay.video == null) newStartUs.coerceAtLeast(0L)
        else newStartUs.coerceIn(0L, (project.totalDurationUs - durationUs).coerceAtLeast(0L))
        val updated = overlay.copy(startUs = clampedStart, endUs = clampedStart + durationUs)
        if (updated == overlay) return project
        return project.replaceImageOverlayAt(index, updated)
    }

    fun trimImageOverlay(
        project: Project,
        overlayId: String,
        newStartUs: Long,
        newEndUs: Long,
    ): Project {
        val index = project.imageOverlays.indexOfFirst { it.id == overlayId }
        if (index == -1) return project
        val overlay = project.imageOverlays[index]
        if (overlay.video != null) {
            val updated = trimVideoLayer(overlay, newStartUs, newEndUs, project.totalDurationUs)
            return if (updated == overlay) project else project.replaceImageOverlayAt(index, updated)
        }
        val movedStart = newStartUs != overlay.startUs
        val movedEnd = newEndUs != overlay.endUs
        val clampedStart: Long
        val clampedEnd: Long
        if (movedStart && !movedEnd) {
            clampedEnd = overlay.endUs.coerceAtLeast(MIN_CLIP_DURATION_US)
            clampedStart = newStartUs.coerceIn(0L, clampedEnd - MIN_CLIP_DURATION_US)
        } else {
            clampedStart = newStartUs.coerceAtLeast(0L)
            clampedEnd = newEndUs.coerceAtLeast(clampedStart + MIN_CLIP_DURATION_US)
        }
        val updated = overlay.copy(startUs = clampedStart, endUs = clampedEnd, keys = overlay.keys.shift(overlay.startUs - clampedStart))
        if (updated == overlay) return project
        return project.replaceImageOverlayAt(index, updated)
    }
    /** Moving preserves source time. Trimming the left handle changes the source in-point. */
    fun trimVideoLayer(layer: ImageOverlay, startUs: Long, endUs: Long, timelineUs: Long): ImageOverlay {
        val video = layer.video ?: return layer
        val origin = layer.startUs - video.trimStartUs
        val limit = minOf(timelineUs, origin + video.durationUs)
        val earliest = maxOf(0L, origin)
        if (limit <= earliest) return layer
        val minimum = minOf(MIN_CLIP_DURATION_US, limit - earliest)
        val end = endUs.coerceIn(earliest + minimum, limit)
        val start = startUs.coerceIn(earliest, end - minimum)
        return layer.copy(startUs = start, endUs = end, video = video.copy(trimStartUs = start - origin), keys = layer.keys.shift(layer.startUs - start))
    }


    fun updateImageOverlayTransform(
        project: Project,
        overlayId: String,
        xNorm: Float? = null,
        yNorm: Float? = null,
        scale: Float? = null,
        rotationDegrees: Float? = null,
        opacity: Float? = null,
    ): Project {
        val index = project.imageOverlays.indexOfFirst { it.id == overlayId }
        if (index == -1) return project
        val overlay = project.imageOverlays[index]
        val updated = overlay.copy(
            xNorm = (xNorm ?: overlay.xNorm).coerceIn(0f, 1f),
            yNorm = (yNorm ?: overlay.yNorm).coerceIn(0f, 1f),
            scale = (scale ?: overlay.scale).coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE),
            rotationDegrees = rotationDegrees ?: overlay.rotationDegrees,
            opacity = (opacity ?: overlay.opacity).coerceIn(0f, 1f),
        )
        if (updated == overlay) return project
        return project.replaceImageOverlayAt(index, updated)
    }

    fun reorderImageOverlay(
        project: Project,
        overlayId: String,
        bringForward: Boolean,
    ): Project {
        if (project.imageOverlays.size < 2) return project
        val sorted = project.imageOverlays.sortedWith(compareBy<ImageOverlay> { it.zIndex }.thenBy { it.id })
        val pos = sorted.indexOfFirst { it.id == overlayId }
        if (pos == -1) return project
        val targetPos = if (bringForward) pos + 1 else pos - 1
        if (targetPos !in sorted.indices) return project

        // Re-index deterministically 0..n-1 and swap the adjacent pair so duplicate zIndex values never stall.
        val reordered = sorted.toMutableList()
        val temp = reordered[pos]
        reordered[pos] = reordered[targetPos]
        reordered[targetPos] = temp

        val updatedById = reordered.mapIndexed { idx, item ->
            item.id to item.copy(zIndex = idx)
        }.toMap()

        val result = project.imageOverlays.map { updatedById.getValue(it.id) }
        if (result == project.imageOverlays) return project
        return project.copy(imageOverlays = result)
    }

    fun deleteImageOverlay(
        project: Project,
        overlayId: String,
    ): Project {
        val updated = project.imageOverlays.filterNot { it.id == overlayId }
        if (updated.size == project.imageOverlays.size) return project
        return project.copy(imageOverlays = updated)
    }

    // ---- Text overlay & lyric style layers ----

    fun addTextOverlay(
        project: Project,
        overlay: TextOverlay,
    ): Project {
        val nextZ = (project.textOverlays.maxOfOrNull { it.zIndex } ?: -1) + 1
        val normalized = normalizeTextOverlay(overlay).copy(zIndex = nextZ)
        return project.copy(textOverlays = project.textOverlays + normalized)
    }

    fun updateTextOverlay(
        project: Project,
        overlay: TextOverlay,
    ): Project {
        val index = project.textOverlays.indexOfFirst { it.id == overlay.id }
        if (index == -1) return project
        val existing = project.textOverlays[index]
        val normalized = normalizeTextOverlay(overlay)
        if (normalized == existing) return project
        return project.replaceTextOverlayAt(index, normalized)
    }

    fun moveTextOverlay(
        project: Project,
        overlayId: String,
        newStartUs: Long,
    ): Project {
        val index = project.textOverlays.indexOfFirst { it.id == overlayId }
        if (index == -1) return project
        val existing = project.textOverlays[index]
        val durationUs = existing.durationUs
        val clampedStart = newStartUs.coerceAtLeast(0L)
        val updated = existing.copy(startUs = clampedStart, endUs = clampedStart + durationUs)
        if (updated == existing) return project
        return project.replaceTextOverlayAt(index, updated)
    }

    fun trimTextOverlay(
        project: Project,
        overlayId: String,
        newStartUs: Long,
        newEndUs: Long,
    ): Project {
        val index = project.textOverlays.indexOfFirst { it.id == overlayId }
        if (index == -1) return project
        val existing = project.textOverlays[index]
        val movedStart = newStartUs != existing.startUs
        val movedEnd = newEndUs != existing.endUs
        val clampedStart: Long
        val clampedEnd: Long
        if (movedStart && !movedEnd) {
            clampedEnd = existing.endUs.coerceAtLeast(MIN_CLIP_DURATION_US)
            clampedStart = newStartUs.coerceIn(0L, clampedEnd - MIN_CLIP_DURATION_US)
        } else {
            clampedStart = newStartUs.coerceAtLeast(0L)
            clampedEnd = newEndUs.coerceAtLeast(clampedStart + MIN_CLIP_DURATION_US)
        }
        val updated = existing.copy(startUs = clampedStart, endUs = clampedEnd, keys = existing.keys.shift(existing.startUs - clampedStart))
        if (updated == existing) return project
        return project.replaceTextOverlayAt(index, updated)
    }

    fun deleteTextOverlay(
        project: Project,
        overlayId: String,
    ): Project {
        val updated = project.textOverlays.filterNot { it.id == overlayId }
        if (updated.size == project.textOverlays.size) return project
        return project.copy(textOverlays = updated)
    }

    fun updateLyricStyle(
        project: Project,
        style: LyricStyleConfig,
    ): Project {
        val normalized = style.copy(
            yNorm = style.yNorm.coerceIn(MIN_LYRIC_Y_NORM, MAX_LYRIC_Y_NORM),
            textSizeSp = style.textSizeSp.coerceIn(MIN_LYRIC_FONT_SIZE_SP, MAX_LYRIC_FONT_SIZE_SP),
            shadow = clampShadow(style.shadow),
            glow = clampGlow(style.glow),
            strokeWidthPx = style.strokeWidthPx.coerceIn(0f, 24f),
            letterSpacingEm = style.letterSpacingEm.coerceIn(-0.05f, 0.40f),
            translationFontScale = style.translationFontScale.coerceIn(0.55f, 1.10f),
        )
        if (normalized == project.lyricStyle) return project
        return project.copy(lyricStyle = normalized)
    }

    private fun normalizeTextOverlay(overlay: TextOverlay): TextOverlay {
        val safeStart = overlay.startUs.coerceAtLeast(0L)
        val safeEnd = overlay.endUs.coerceAtLeast(safeStart + MIN_CLIP_DURATION_US)
        return overlay.copy(
            startUs = safeStart,
            endUs = safeEnd,
            xNorm = overlay.xNorm.coerceIn(0f, 1f),
            yNorm = overlay.yNorm.coerceIn(0f, 1f),
            scale = overlay.scale.coerceIn(MIN_OVERLAY_SCALE, MAX_OVERLAY_SCALE),
            fontSizeSp = overlay.fontSizeSp.coerceIn(MIN_TEXT_FONT_SIZE_SP, MAX_TEXT_FONT_SIZE_SP),
            strokeWidthPx = overlay.strokeWidthPx.coerceIn(0f, 24f),
            strokeOpacity = overlay.strokeOpacity.coerceIn(0f, 1f),
            opacity = overlay.opacity.coerceIn(0f, 1f),
            shadow = clampShadow(overlay.shadow),
            glow = clampGlow(overlay.glow),
            background = clampBackground(overlay.background),
            letterSpacingEm = overlay.letterSpacingEm.coerceIn(-0.05f, 0.40f),
            lineSpacingMultiplier = overlay.lineSpacingMultiplier.coerceIn(0.8f, 2.2f),
            curveAmount = overlay.curveAmount.coerceIn(-1f, 1f),
        )
    }

    private fun clampShadow(s: TextShadowConfig): TextShadowConfig = s.copy(
        opacity = s.opacity.coerceIn(0f, 1f),
        blurRadius = s.blurRadius.coerceIn(0f, 40f),
        distance = s.distance.coerceIn(0f, 30f),
        angleDegrees = normalizeRotationDegrees(s.angleDegrees),
    )

    private fun clampGlow(g: TextGlowConfig): TextGlowConfig = g.copy(
        intensity = g.intensity.coerceIn(0f, 1f),
        radius = g.radius.coerceIn(2f, 50f),
    )

    private fun clampBackground(b: TextBackgroundConfig): TextBackgroundConfig = b.copy(
        opacity = b.opacity.coerceIn(0f, 1f),
        cornerRadius = b.cornerRadius.coerceIn(0f, 48f),
        paddingH = b.paddingH.coerceIn(0f, 60f),
        paddingV = b.paddingV.coerceIn(0f, 40f),
    )

    fun setClipEffect(
        project: Project,
        clipId: String,
        effectNode: EffectNode,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val clip = project.videoClips[clipIndex]
        val existingIndex = clip.effects.indexOfFirst { it.effectId == effectNode.effectId }
        val updatedEffects = if (existingIndex >= 0) {
            clip.effects.toMutableList().apply {
                val existing = this[existingIndex]
                this[existingIndex] = effectNode.copy(id = existing.id)
            }
        } else {
            clip.effects + effectNode
        }
        if (updatedEffects == clip.effects) return project
        return project.replaceClipAt(clipIndex, clip.copy(effects = updatedEffects))
    }

    fun removeClipEffect(
        project: Project,
        clipId: String,
        effectId: String,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val clip = project.videoClips[clipIndex]
        val updatedEffects = clip.effects.filterNot { it.effectId == effectId }
        if (updatedEffects.size == clip.effects.size) return project
        return project.replaceClipAt(clipIndex, clip.copy(effects = updatedEffects))
    }

    fun clearClipEffects(
        project: Project,
        clipId: String,
    ): Project {
        val clipIndex = project.videoClips.indexOfFirst { it.id == clipId }
        if (clipIndex == -1) return project
        val clip = project.videoClips[clipIndex]
        if (clip.effects.isEmpty()) return project
        return project.replaceClipAt(clipIndex, clip.copy(effects = emptyList()))
    }

    fun setLyricCues(
        project: Project,
        cues: List<LyricCue>,
    ): Project {
        if (project.lyricCues == cues) return project
        return project.copy(lyricCues = cues)
    }

    fun updateLyricCue(
        project: Project,
        cueId: String,
        newText: String,
        newStartUs: Long,
        newEndUs: Long,
    ): Project {
        val index = project.lyricCues.indexOfFirst { it.id == cueId }
        if (index == -1) return project
        val existing = project.lyricCues[index]
        val clampedStart = newStartUs.coerceAtLeast(0L)
        val clampedEnd = newEndUs.coerceAtLeast(clampedStart)
        val updated = existing.copy(
            text = newText,
            // Original word tokens would otherwise override the corrected line at render time.
            words = if (newText == existing.text) existing.words else emptyList(),
            startUs = clampedStart,
            endUs = clampedEnd,
        )
        if (updated == existing) return project
        val updatedCues = project.lyricCues.toMutableList()
        updatedCues[index] = updated
        return project.copy(lyricCues = updatedCues)
    }

    fun deleteLyricCue(
        project: Project,
        cueId: String,
    ): Project {
        val updatedCues = project.lyricCues.filterNot { it.id == cueId }
        if (updatedCues.size == project.lyricCues.size) return project
        return project.copy(lyricCues = updatedCues)
    }

    fun clearLyricCues(project: Project): Project {
        if (project.lyricCues.isEmpty()) return project
        return project.copy(lyricCues = emptyList())
    }

    fun updateLyricCueTranslation(
        project: Project,
        cueId: String,
        translatedText: String?,
    ): Project {
        val index = project.lyricCues.indexOfFirst { it.id == cueId }
        if (index == -1) return project
        val existing = project.lyricCues[index]
        val normalized = translatedText?.trim()?.takeIf { it.isNotEmpty() }
        if (existing.translatedText == normalized) return project
        val updatedCues = project.lyricCues.toMutableList()
        updatedCues[index] = existing.copy(translatedText = normalized)
        return project.copy(lyricCues = updatedCues)
    }

    fun applyLyricTranslations(
        project: Project,
        translationsByCueId: Map<String, String>,
        switchToMode: LyricDisplayMode? = null,
    ): Project {
        val updatedCues = project.lyricCues.map { cue ->
            if (!translationsByCueId.containsKey(cue.id)) {
                cue
            } else {
                val normalized = translationsByCueId[cue.id]?.trim()?.takeIf { it.isNotEmpty() }
                cue.copy(translatedText = normalized)
            }
        }
        val nextStyle = if (switchToMode != null && project.lyricStyle.displayMode != switchToMode) {
            project.lyricStyle.copy(displayMode = switchToMode)
        } else {
            project.lyricStyle
        }
        if (updatedCues == project.lyricCues && nextStyle == project.lyricStyle) return project
        return project.copy(lyricCues = updatedCues, lyricStyle = nextStyle)
    }

    fun setLyricDisplayMode(
        project: Project,
        mode: LyricDisplayMode,
    ): Project {
        if (project.lyricStyle.displayMode == mode) return project
        return project.copy(lyricStyle = project.lyricStyle.copy(displayMode = mode))
    }

    fun clipStartPositionUs(project: Project, clipId: String): Long? {
        var cursorUs = 0L
        for (clip in project.videoClips) {
            if (clip.id == clipId) return cursorUs
            cursorUs += clip.trimmedDurationUs
        }
        return null
    }

    private fun findLowestFreeAudioLane(
        existing: List<AudioClip>,
        startUs: Long,
        endUs: Long,
        excludeClipId: String,
    ): Int {
        val others = existing.filter { it.id != excludeClipId }
        var lane = 0
        while (true) {
            val overlaps = others.any { other ->
                other.laneIndex == lane && startUs < other.timelineEndUs && endUs > other.timelineStartUs
            }
            if (!overlaps) return lane
            lane++
        }
    }

    private fun Project.replaceClipAt(index: Int, clip: VideoClip): Project {
        val updatedClips = videoClips.toMutableList()
        updatedClips[index] = clip
        return copy(videoClips = updatedClips)
    }

    private fun Project.replaceAudioClipAt(index: Int, clip: AudioClip): Project {
        val updatedClips = audioClips.toMutableList()
        updatedClips[index] = clip
        return copy(audioClips = updatedClips)
    }

    private fun Project.replaceImageOverlayAt(index: Int, overlay: ImageOverlay): Project {
        val updated = imageOverlays.toMutableList()
        updated[index] = overlay
        return copy(imageOverlays = updated)
    }

    private fun Project.replaceTextOverlayAt(index: Int, overlay: TextOverlay): Project {
        val updated = textOverlays.toMutableList()
        updated[index] = overlay
        return copy(textOverlays = updated)
    }
}
