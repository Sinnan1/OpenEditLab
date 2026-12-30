package com.yourorg.appname.core.overlays

import android.content.Context
import android.opengl.GLES20.*
import android.opengl.GLUtils
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.*
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.yourorg.appname.core.model.ImageOverlay
import kotlin.math.cos
import kotlin.math.sin

/** Shared by the player and transformer. The destination already includes lower layers. */
@androidx.annotation.OptIn(UnstableApi::class)
class LayerCompositeEffect(
    private val layers: () -> List<ImageOverlay>,
    private val cache: OverlayBitmapCache,
    private val onRendered: ((List<ImageOverlay>) -> Unit)? = null,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean) = object :
        BaseGlShaderProgram(useHdr, 1) {
        private val frames = VideoLayerFrames(cache)
        private val textures = IntArray(2)
        private val program = GlProgram(VERTEX, FRAGMENT)
        private var width = 0
        private var height = 0

        init {
            program.setBufferAttribute("position", floatArrayOf(-1f,-1f, 1f,-1f, -1f,1f, 1f,1f), 2)
            glGenTextures(2, textures, 0)
            for (id in textures) {
                glBindTexture(GL_TEXTURE_2D, id)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            }
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            width = inputWidth
            height = inputHeight
            return Size(width, height)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                val snapshot = layers()
                val active = OverlayLayerResolver.resolveActiveImageOverlays(snapshot, presentationTimeUs)
                frames.retainActive(active)
                program.use()
                var drawn = false
                for (layer in active) {
                    val bitmap = (if (layer.video == null) cache.getOrDecode(layer.sourceUri)
                        else frames.frame(layer, presentationTimeUs, width)) ?: continue
                    if (bitmap.isRecycled) continue
                    // Only overlapping layers require a snapshot. Never sample the bound render target.
                    if (drawn) {
                        glBindTexture(GL_TEXTURE_2D, textures[1])
                        glCopyTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, 0, 0, width, height, 0)
                    }
                    glBindTexture(GL_TEXTURE_2D, textures[0])
                    GLUtils.texImage2D(GL_TEXTURE_2D, 0, bitmap, 0)
                    val fx = layer.style
                    val w = width * layer.scale
                    val h = w * bitmap.height / bitmap.width
                    val a = Math.toRadians(layer.rotationDegrees.toDouble())
                    val m = Math.toRadians(fx.angle.toDouble())
                    val rgb = fx.keyColor ?: 0
                    program.setFloatsUniform("canvas", floatArrayOf(width.toFloat(), height.toFloat(), layer.xNorm, layer.yNorm))
                    program.setFloatsUniform("box", floatArrayOf(w,h,cos(a).toFloat(),sin(a).toFloat()))
                    program.setFloatsUniform("mask", floatArrayOf(fx.cx,fx.cy,fx.size,fx.feather))
                    program.setFloatsUniform("shape", floatArrayOf(fx.mask.ordinal.toFloat(),
                        if (fx.inverted) -1f else 1f, cos(m).toFloat(),sin(m).toFloat()))
                    program.setFloatsUniform("keying", floatArrayOf(
                        ((rgb shr 16) and 255)/255f, ((rgb shr 8) and 255)/255f, (rgb and 255)/255f,
                        if (fx.keyColor == null) -1f else fx.intensity))
                    program.setFloatUniform("mode", fx.blend.ordinal.toFloat())
                    draw(if (drawn) textures[1] else inputTexId, textures[0], layer.opacity)
                    drawn = true
                }
                if (!drawn) draw(inputTexId, inputTexId, 0f)
                onRendered?.invoke(snapshot)
            } catch (e: Exception) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        private fun draw(base: Int, source: Int, opacity: Float) {
            program.setSamplerTexIdUniform("baseTex", base, 0)
            program.setSamplerTexIdUniform("layerTex", source, 1)
            program.setFloatUniform("opacity", opacity)
            program.bindAttributesAndUniforms()
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        }

        override fun release() {
            frames.close()
            glDeleteTextures(2, textures, 0)
            program.delete()
            super.release()
        }
    }
}

private const val VERTEX = """
attribute vec2 position;
varying vec2 uv;
void main(){
    gl_Position = vec4(position,0.,1.);
    uv = .5 * (position + 1.);
}
"""

private const val FRAGMENT = """
precision highp float;
varying vec2 uv;
uniform sampler2D baseTex, layerTex;
uniform vec4 canvas, box, mask, shape, keying;
uniform float mode, opacity;

vec2 unrotate(vec2 p, vec2 cs) {
    return vec2(dot(p,cs), dot(p,vec2(-cs.y,cs.x)));
}

// Signed distances in source pixels. Shape and mode indices follow MaskShape and LayerBlend.
float coverage(vec2 st) {
    if (shape.x < .5) return 1.;
    vec2 p = unrotate((st-mask.xy)*box.xy,shape.zw);
    float unit = min(box.x,box.y)*.5;
    float r = max(.01,unit*mask.z);
    float d = length(p)-r;
    if (shape.x > 5.5) {
        float a = mod(atan(p.x,-p.y+.00001)+.628319,1.256637)-.628319;
        vec2 q = length(p)*vec2(sin(abs(a)),cos(a));
        d = dot(q-vec2(0.,r),vec2(.951057,.309017));
    } else if (shape.x > 4.5) {
        vec2 q = vec2(abs(p.x),p.y)/r;
        q.y = -1.24*q.y + .33 - .85*sqrt(q.x);
        d = (length(q)-.95)*r;
    } else if (shape.x > 3.5) d = abs(p.y)-r;
    else if (shape.x > 2.5) d = p.y;
    else if (shape.x > 1.5) {
        vec2 q = abs(p)-box.xy*.5*mask.z;
        d = max(q.x,q.y);
    }
    float edge = max(.65,unit*mask.w);
    return 1.-smoothstep(-edge,edge,d*shape.y);
}

vec3 blend(vec3 b, vec3 s) {
    if (mode < .5) return s;
    if (mode < 1.5) return b+s-b*s;
    if (mode < 2.5) return b*s;
    if (mode < 3.5) return mix(2.*b*s,1.-2.*(1.-b)*(1.-s),step(vec3(.5),b));
    if (mode < 4.5) return abs(b-s);
    return min(vec3(1.),b+s);
}

void main() {
    vec4 base = texture2D(baseTex,uv);
    gl_FragColor = base;
    if (opacity <= 0.) return;
    vec2 p = (vec2(uv.x,1.-uv.y)-canvas.zw)*canvas.xy;
    vec2 st = unrotate(p,box.zw)/box.xy+.5;
    if (any(lessThan(st,vec2(0.))) || any(greaterThan(st,vec2(1.)))) return;
    vec4 pixel = texture2D(layerTex,st);
    if (pixel.a < .001) return;
    vec3 s = clamp(pixel.rgb/pixel.a,0.,1.);
    float alpha = pixel.a*opacity*coverage(st);
    if (keying.a >= 0.) {
        vec3 diff = s-keying.rgb;
        float delta = length(diff-.7*dot(diff,vec3(.299,.587,.114)));
        alpha *= smoothstep(.01+.72*keying.a,.045+.85*keying.a,delta);
    }
    gl_FragColor = vec4(mix(base.rgb,blend(base.rgb,s),alpha),base.a+alpha*(1.-base.a));
}
"""
