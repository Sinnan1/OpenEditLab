package com.yourorg.appname.core.shaders

import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe holder for real-time shader effect intensity updates.
 *
 * UI sliders update this holder on the main thread while the GL shader reads
 * the latest intensity on the GL thread without recompiling Media3's Composition.
 */
class LiveEffectHolder(
    initialIntensity: Float = 1f,
) {
    private val ref = AtomicReference(initialIntensity.coerceIn(0f, 1f))

    val current: Float
        get() = ref.get()

    fun update(intensity: Float) {
        ref.set(intensity.coerceIn(0f, 1f))
    }

    fun provider(): () -> Float = ref::get
}
