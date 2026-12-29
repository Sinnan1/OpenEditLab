package com.yourorg.appname.core.shaders

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.yourorg.appname.core.model.TimelineOperations
import com.yourorg.appname.core.model.VideoTransform
import kotlin.math.PI

/**
 * Single-pass OpenGL ES 3.0 aspect-correct video transform [GlEffect] supporting
 * live pinch-to-zoom (`scale`), pan (`offsetXNorm`/`offsetYNorm`), and rotation (`rotationDegrees`).
 *
 * Attach **after** per-clip `Presentation(..., LAYOUT_SCALE_TO_FIT)` so zoomed `16:9` clips
 * inside a `9:16` canvas expand across the full output frame without letterbox clipping.
 *
 * For live preview, pass [skipWhenIdentity] = `false` with a [LiveVideoTransformHolder] provider
 * so gesturing from identity immediately updates the GPU frame without rebuilding `Composition`.
 * For export, pass [skipWhenIdentity] = `true` so identity clips bypass the shader pass.
 */
@OptIn(UnstableApi::class)
class VideoTransformEffect(
    private val transformProvider: () -> VideoTransform,
    private val skipWhenIdentity: Boolean = true,
    private val sampleAt: ((Long) -> VideoTransform)? = null,
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        skipWhenIdentity && transformProvider().isIdentity

    override fun toGlShaderProgram(
        context: Context,
        useHdr: Boolean,
    ): GlShaderProgram = VideoTransformShaderProgram(
        useHdr = useHdr,
        transformProvider = transformProvider,
        sampleAt = sampleAt,
    )

    companion object {
        internal const val VERTEX_SHADER = """#version 300 es
in vec4 aFramePosition;
out vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        /**
         * Coordinate system verification:
         * - `vTexSamplingCoord` has `(0, 0)` at bottom-left, `(1, 1)` at top-right.
         * - Compose screen gestures have `+X` right and `+Y` down.
         * - Therefore dragging RIGHT (`+offsetXNorm`) shifts content right -> sample `p.x - uOffset.x`.
         * - Dragging UP (`-offsetYNorm`) shifts content up -> sample `p.y + uOffset.y`.
         * - Clockwise twist (`+rotationDegrees`) applies inverse CCW rotation in aspect-corrected space.
         */
        internal const val FRAGMENT_SHADER = """#version 300 es
precision highp float;
uniform sampler2D uTexSampler;
uniform float uScale;
uniform vec2 uOffset;
uniform float uRotationRad;
uniform float uAspect;
in vec2 vTexSamplingCoord;
out vec4 fragColor;
void main() {
    vec2 p = vTexSamplingCoord - vec2(0.5);

    // Undo screen-space translation before scaling/rotating so pan stays 1:1 with fingers
    p.x -= uOffset.x;
    p.y += uOffset.y;

    // Convert into square physical coordinates so rotation has zero skew on 9:16 / 16:9
    p.x *= uAspect;

    float c = cos(uRotationRad);
    float s = sin(uRotationRad);
    p = vec2(p.x * c - p.y * s, p.x * s + p.y * c);

    p /= max(uScale, 0.001);
    p.x /= max(uAspect, 0.001);

    vec2 uv = p + vec2(0.5);
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
        fragColor = vec4(0.0, 0.0, 0.0, 1.0);
    } else {
        fragColor = texture(uTexSampler, uv);
    }
}
"""
    }
}

@OptIn(UnstableApi::class)
internal class VideoTransformShaderProgram(
    useHdr: Boolean,
    private val transformProvider: () -> VideoTransform,
    private val sampleAt: ((Long) -> VideoTransform)? = null,
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

    private val glProgram: GlProgram
    private val offsetBuffer = FloatArray(2)
    private var outputAspect: Float = 1f

    init {
        try {
            glProgram = GlProgram(
                VideoTransformEffect.VERTEX_SHADER,
                VideoTransformEffect.FRAGMENT_SHADER,
            )
            glProgram.setBufferAttribute(
                "aFramePosition",
                QUAD_VERTICES,
                /* valuesPerVertex= */ 4,
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val safeW = inputWidth.coerceAtLeast(1)
        val safeH = inputHeight.coerceAtLeast(1)
        outputAspect = safeW.toFloat() / safeH.toFloat()
        return Size(safeW, safeH)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val clamped = TimelineOperations.clampVideoTransform(sampleAt?.invoke(presentationTimeUs) ?: transformProvider())
        val rad = (clamped.rotationDegrees.toDouble() * PI / 180.0).toFloat()
        offsetBuffer[0] = clamped.offsetXNorm
        offsetBuffer[1] = clamped.offsetYNorm

        try {
            glProgram.use()
            if (glProgram.getUniformLocation("uTexSampler") != -1) {
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            }
            if (glProgram.getUniformLocation("uScale") != -1) {
                glProgram.setFloatUniform("uScale", clamped.scale)
            }
            if (glProgram.getUniformLocation("uOffset") != -1) {
                glProgram.setFloatsUniform("uOffset", offsetBuffer)
            }
            if (glProgram.getUniformLocation("uRotationRad") != -1) {
                glProgram.setFloatUniform("uRotationRad", rad)
            }
            if (glProgram.getUniformLocation("uAspect") != -1) {
                glProgram.setFloatUniform("uAspect", outputAspect)
            }
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 1f,
            1f, -1f, 0f, 1f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 0f, 1f,
        )
    }
}
