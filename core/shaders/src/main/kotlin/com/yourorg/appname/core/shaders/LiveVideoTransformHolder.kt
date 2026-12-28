package com.yourorg.appname.core.shaders

import com.yourorg.appname.core.model.VideoTransform
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe holder for real-time per-clip video transform (pinch-to-zoom, pan, rotate).
 *
 * UI gestures update this holder on the main thread while the GPU shader reads the latest
 * snapshot on the GL thread without recompiling Media3's `Composition`.
 */
class LiveVideoTransformHolder(
    initial: VideoTransform = VideoTransform(),
) {
    private val ref = AtomicReference(initial)

    val current: VideoTransform
        get() = ref.get()

    fun update(transform: VideoTransform) {
        ref.set(transform)
    }

    fun get(): VideoTransform = ref.get()

    fun reset() {
        ref.set(VideoTransform())
    }

    fun provider(): () -> VideoTransform = ref::get
}
