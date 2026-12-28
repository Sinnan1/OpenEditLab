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
import com.yourorg.appname.core.model.AdjustmentParams

/**
 * Single-pass OpenGL ES 3.0 color adjustment [GlEffect].
 *
 * For live preview, pass [skipWhenNeutral] = `false` with a [LiveAdjustmentHolder]
 * provider so dragging a slider from `0f` immediately updates the GPU frame without
 * rebuilding `CompositionPlayer`. For export, keep [skipWhenNeutral] = `true` so
 * neutral clips bypass the shader pass completely.
 */
@OptIn(UnstableApi::class)
class ColorAdjustmentEffect(
    private val paramsProvider: () -> AdjustmentParams,
    private val skipWhenNeutral: Boolean = true,
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        skipWhenNeutral && paramsProvider().isNeutral()

    override fun toGlShaderProgram(
        context: Context,
        useHdr: Boolean,
    ): GlShaderProgram = ColorAdjustmentShaderProgram(
        useHdr = useHdr,
        paramsProvider = paramsProvider,
    )
}

@OptIn(UnstableApi::class)
internal class ColorAdjustmentShaderProgram(
    useHdr: Boolean,
    private val paramsProvider: () -> AdjustmentParams,
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

    private val glProgram: GlProgram

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                QUAD_VERTICES,
                /* valuesPerVertex= */ 4,
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size =
        Size(inputWidth, inputHeight)

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val params = paramsProvider()
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatUniform("uExposure", params.exposure.coerceIn(-1f, 1f))
            glProgram.setFloatUniform("uContrast", params.contrast.coerceIn(-1f, 1f))
            glProgram.setFloatUniform("uSaturation", params.saturation.coerceIn(-1f, 1f))
            glProgram.setFloatUniform("uTemperature", params.temperature.coerceIn(-1f, 1f))
            glProgram.setFloatUniform("uVignette", params.vignette.coerceIn(0f, 1f))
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

        private const val VERTEX_SHADER = """#version 300 es
in vec4 aFramePosition;
out vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uExposure;
uniform float uContrast;
uniform float uSaturation;
uniform float uTemperature;
uniform float uVignette;
in vec2 vTexSamplingCoord;
out vec4 fragColor;
void main() {
    vec4 src = texture(uTexSampler, vTexSamplingCoord);
    vec3 color = src.rgb;

    // Exposure (-1..1): multiplicative stop scaling
    color *= exp2(uExposure);

    // Contrast (-1..1): midpoint 0.5 scaling
    color = (color - 0.5) * (1.0 + uContrast) + 0.5;

    // Saturation (-1..1): Rec.709 luminance lerp
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = mix(vec3(luma), color, 1.0 + uSaturation);

    // Temperature (-1..1): warm/cool R/B channel balance
    color.r += uTemperature * 0.12;
    color.b -= uTemperature * 0.12;

    // Vignette (0..1): smooth radial edge darkening
    vec2 centered = vTexSamplingCoord - 0.5;
    float dist = length(centered) * 1.41421356;
    float vig = 1.0 - smoothstep(0.35, 1.0, dist) * uVignette;
    color *= vig;

    fragColor = vec4(clamp(color, 0.0, 1.0), src.a);
}
"""
    }
}
