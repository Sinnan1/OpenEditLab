package com.yourorg.appname.core.shaders

import com.yourorg.appname.core.model.AdjustmentParams
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe holder for real-time color adjustment parameters.
 *
 * UI sliders update this holder on the main thread while the GPU shader reads
 * the latest snapshot on the GL thread without recompiling Media3's Composition.
 */
class LiveAdjustmentHolder(
    initial: AdjustmentParams = AdjustmentParams(),
) {
    private val ref = AtomicReference(initial)

    val current: AdjustmentParams
        get() = ref.get()

    fun update(params: AdjustmentParams) {
        ref.set(params)
    }

    fun reset() {
        ref.set(AdjustmentParams())
    }

    fun provider(): () -> AdjustmentParams = ref::get
}
