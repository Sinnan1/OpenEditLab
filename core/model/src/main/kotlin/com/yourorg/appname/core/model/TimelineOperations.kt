package com.yourorg.appname.core.model

/** Pure, side-effect-free timeline editing operations on [Project]. */
object TimelineOperations {
    const val MIN_CLIP_DURATION_US: Long = 200_000L

    fun appendClip(project: Project, clip: VideoClip): Project =
        project.copy(videoClips = project.videoClips + clip)

    fun trimClip(
        project: Project,
        clipId: String,
        newTrimStartUs: Long,
        newTrimEndUs: Long,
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
        return project.replaceClipAt(clipIndex, updated)
    }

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

    fun deleteClip(project: Project, clipId: String): Project {
        val updatedClips = project.videoClips.filterNot { it.id == clipId }
        if (updatedClips.size == project.videoClips.size) return project
        return project.copy(videoClips = updatedClips)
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

    fun clipStartPositionUs(project: Project, clipId: String): Long? {
        var cursorUs = 0L
        for (clip in project.videoClips) {
            if (clip.id == clipId) return cursorUs
            cursorUs += clip.trimmedDurationUs
        }
        return null
    }

    private fun Project.replaceClipAt(index: Int, clip: VideoClip): Project {
        val updatedClips = videoClips.toMutableList()
        updatedClips[index] = clip
        return copy(videoClips = updatedClips)
    }
}
