package com.yourorg.appname.core.shaders

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.yourorg.appname.core.model.CutWindow

/** One shader for the entire sequence. No second decoder or overlapping audio. */
@OptIn(UnstableApi::class)
class CutEffect(private val cuts: List<CutWindow>) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        ShaderEffectProgram(useHdr, FRAGMENT, { 1f }) { program, time ->
            var low = 0
            var high = cuts.size
            while (low < high) {
                val mid = (low + high) ushr 1
                val cut = cuts[mid]
                if (cut.centerUs + cut.halfUs <= time) low = mid + 1 else high = mid
            }
            val cut = cuts.getOrNull(low)
            val amount = cut?.strength(time) ?: 0f
            program.setFloatUniform("uAmount", amount)
            program.setFloatUniform("uMode", cut?.style?.shaderId?.toFloat() ?: 0f)
            program.setFloatUniform("uSide", if (cut != null && time < cut.centerUs) 1f else -1f)
        }

    private companion object {
        const val FRAGMENT = """#version 300 es
precision highp float;
uniform sampler2D uTexSampler;
uniform float uAmount, uMode, uSide;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 result;
vec4 sampleAt(vec2 uv) {
    return texture(uTexSampler, 1.0 - abs(mod(uv, 2.0) - 1.0));
}
void main() {
    vec2 uv = vTexSamplingCoord;
    float a = uAmount;
    if (a <= 0.0) { result = texture(uTexSampler, uv); return; }
    vec2 p = uv - 0.5;
    int mode = int(uMode);
    if (mode == 1 || mode == 8) {
        result = mix(texture(uTexSampler,uv), vec4(vec3(mode == 1 ? 1.0 : 0.0),1.0),a);
    } else if (mode == 2 || mode == 3) {
        // Crop around the subject on both sides. Never expose mirrored borders during a zoom.
        bool strong = (mode == 2) == (uSide > 0.0);
        result = texture(uTexSampler, 0.5 + p / (1.0 + a * (strong ? 0.88 : 0.16)));
    } else if (mode == 4) {
        vec2 q = uv + vec2(uSide * a * 0.76,0.0);
        vec2 d = vec2(a * 0.042,0.0);
        result = (sampleAt(q-d) + sampleAt(q) + sampleAt(q+d)) / 3.0;
    } else if (mode == 5) {
        vec2 b = a * 0.034 * min(1.0/uTexelSize.x,1.0/uTexelSize.y) * uTexelSize;
        vec2 x = vec2(b.x,0.0), y = vec2(0.0,b.y);
        result = (sampleAt(uv) + sampleAt(uv+x) + sampleAt(uv-x) + sampleAt(uv+y) + sampleAt(uv-y)
            + sampleAt(uv+x*0.42) + sampleAt(uv-x*0.42) + sampleAt(uv+y*0.42) + sampleAt(uv-y*0.42)) / 9.0;
    } else if (mode == 6) {
        float angle = uSide * a * 1.57;
        float c = cos(angle), s = sin(angle);
        result = sampleAt(0.5 + (mat2(c,s,-s,c)*(p/uTexelSize))*uTexelSize/(1.0+a*0.5));
    } else {
        float band = fract(sin(floor(uv.y*32.0)*17.2 + floor(a*9.0))*4375.0);
        vec2 q = uv + vec2((band-0.5)*a*0.22,0.0);
        vec2 d = vec2(a*0.025,0.0);
        result = vec4(sampleAt(q+d).r,sampleAt(q).g,sampleAt(q-d).b,1.0);
    }
}
"""
    }
}
