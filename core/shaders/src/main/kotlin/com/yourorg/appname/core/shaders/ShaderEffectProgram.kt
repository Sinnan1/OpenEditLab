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

/**
 * Reusable single-pass OpenGL ES 3.0 [GlEffect] driven by a shared vertex shader
 * and an effect-specific fragment shader.
 *
 * Standard uniforms supplied to every fragment shader:
 * - `uTexSampler` (`sampler2D`)
 * - `uIntensity` (`float`, `0f..1f`)
 * - `uTimeSec` (`float`, derived from `presentationTimeUs / 1_000_000f`)
 * - `uTexelSize` (`vec2`, `1f / width`, `1f / height`)
 */
@OptIn(UnstableApi::class)
class ShaderEffect(
    private val fragmentShaderSource: String,
    private val intensityProvider: () -> Float,
    private val skipWhenZero: Boolean = true,
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        skipWhenZero && intensityProvider() <= ZERO_THRESHOLD

    override fun toGlShaderProgram(
        context: Context,
        useHdr: Boolean,
    ): GlShaderProgram = ShaderEffectProgram(
        useHdr = useHdr,
        fragmentShaderSource = fragmentShaderSource,
        intensityProvider = intensityProvider,
    )

    companion object {
        const val ZERO_THRESHOLD = 0.001f
    }
}

@OptIn(UnstableApi::class)
internal class ShaderEffectProgram(
    useHdr: Boolean,
    fragmentShaderSource: String,
    private val intensityProvider: () -> Float,
    private val bindFrame: ((GlProgram, Long) -> Unit)? = null,
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

    private val glProgram: GlProgram
    private val hasIntensityUniform: Boolean
    private val hasTimeUniform: Boolean
    private val hasTexelSizeUniform: Boolean

    private var inputWidth: Int = 1
    private var inputHeight: Int = 1

    init {
        try {
            glProgram = GlProgram(SHARED_VERTEX_SHADER, fragmentShaderSource)
            glProgram.setBufferAttribute(
                "aFramePosition",
                QUAD_VERTICES,
                /* valuesPerVertex= */ 4,
            )
            hasIntensityUniform = glProgram.getUniformLocation("uIntensity") != -1
            hasTimeUniform = glProgram.getUniformLocation("uTimeSec") != -1
            hasTexelSizeUniform = glProgram.getUniformLocation("uTexelSize") != -1
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        this.inputWidth = inputWidth.coerceAtLeast(1)
        this.inputHeight = inputHeight.coerceAtLeast(1)
        return Size(this.inputWidth, this.inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val intensity = intensityProvider().coerceIn(0f, 1f)
        val timeSec = presentationTimeUs / 1_000_000f
        try {
            glProgram.use()
            bindFrame?.invoke(glProgram, presentationTimeUs)
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            if (hasIntensityUniform) {
                glProgram.setFloatUniform("uIntensity", intensity)
            }
            if (hasTimeUniform) {
                glProgram.setFloatUniform("uTimeSec", timeSec)
            }
            if (hasTexelSizeUniform) {
                glProgram.setFloatsUniform(
                    "uTexelSize",
                    floatArrayOf(1f / inputWidth.toFloat(), 1f / inputHeight.toFloat()),
                )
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

        const val SHARED_VERTEX_SHADER = """#version 300 es
in vec4 aFramePosition;
out vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""
    }
}
