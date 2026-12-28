package com.yourorg.appname.core.shaders

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi

/**
 * Built-in catalog of 10 fast, single-pass OpenGL ES 3.0 starter video effects.
 */
@OptIn(UnstableApi::class)
object BuiltInEffectRegistry : EffectRegistry {

    private val specs: List<ShaderEffectSpec> = listOf(
        ShaderEffectSpec(
            id = "bw_film",
            displayName = "B&W Film",
            category = "Film",
            defaultIntensity = 0.85f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

void main() {
    vec4 src = texture(uTexSampler, vTexSamplingCoord);
    float luma = dot(src.rgb, vec3(0.2126, 0.7152, 0.0722));
    // High-contrast monochrome film curve + subtle animated grain
    float contrast = clamp((luma - 0.5) * 1.35 + 0.5, 0.0, 1.0);
    float grain = (hash(vTexSamplingCoord * 512.0 + fract(uTimeSec * 12.0) * 17.0) - 0.5) * 0.08;
    vec3 bw = vec3(clamp(contrast + grain, 0.0, 1.0));
    fragColor = vec4(mix(src.rgb, bw, uIntensity), src.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "vintage_vhs",
            displayName = "VHS",
            category = "Retro",
            defaultIntensity = 0.75f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    vec4 orig = texture(uTexSampler, vTexSamplingCoord);
    float jitter = sin(vTexSamplingCoord.y * 90.0 + uTimeSec * 18.0) * 0.0025 * uIntensity;
    vec2 uv = clamp(vec2(vTexSamplingCoord.x + jitter, vTexSamplingCoord.y), 0.0, 1.0);
    vec2 chroma = vec2(0.003 * uIntensity, 0.0);
    float r = texture(uTexSampler, clamp(uv + chroma, 0.0, 1.0)).r;
    float g = texture(uTexSampler, uv).g;
    float b = texture(uTexSampler, clamp(uv - chroma, 0.0, 1.0)).b;
    vec3 col = vec3(r, g, b);
    // Subtle CRT scanlines + warm fade
    float scan = 0.92 + 0.08 * sin(vTexSamplingCoord.y * 480.0);
    col *= scan;
    col = col * 0.92 + vec3(0.06, 0.04, 0.02);
    fragColor = vec4(clamp(mix(orig.rgb, col, uIntensity), 0.0, 1.0), orig.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "chromatic_aberration",
            displayName = "RGB Split",
            category = "Glitch",
            defaultIntensity = 0.6f,
            isTimeBased = false,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    vec4 orig = texture(uTexSampler, vTexSamplingCoord);
    vec2 dir = vTexSamplingCoord - 0.5;
    vec2 offset = dir * 0.022 * uIntensity + vec2(0.004 * uIntensity, 0.0);
    float r = texture(uTexSampler, clamp(vTexSamplingCoord + offset, 0.0, 1.0)).r;
    float g = orig.g;
    float b = texture(uTexSampler, clamp(vTexSamplingCoord - offset, 0.0, 1.0)).b;
    vec3 split = vec3(r, g, b);
    fragColor = vec4(mix(orig.rgb, split, uIntensity), orig.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "glitch",
            displayName = "Glitch",
            category = "Glitch",
            defaultIntensity = 0.7f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

float rand(float n) {
    return fract(sin(n * 91.3458) * 47453.5453);
}

void main() {
    vec4 orig = texture(uTexSampler, vTexSamplingCoord);
    float slice = floor(vTexSamplingCoord.y * 18.0);
    float tBucket = floor(uTimeSec * 12.0);
    float rVal = rand(slice + tBucket * 13.7);
    float trigger = step(0.72, rVal);
    float shift = (rand(slice * 3.1 + tBucket) - 0.5) * 0.09 * trigger * uIntensity;
    vec2 uv = clamp(vec2(vTexSamplingCoord.x + shift, vTexSamplingCoord.y), 0.0, 1.0);
    float rgbOff = 0.012 * trigger * uIntensity;
    vec3 glitched = vec3(
        texture(uTexSampler, clamp(uv + vec2(rgbOff, 0.0), 0.0, 1.0)).r,
        texture(uTexSampler, uv).g,
        texture(uTexSampler, clamp(uv - vec2(rgbOff, 0.0), 0.0, 1.0)).b
    );
    fragColor = vec4(mix(orig.rgb, glitched, uIntensity), orig.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "gaussian_blur",
            displayName = "Soft Blur",
            category = "Blur",
            defaultIntensity = 0.65f,
            isTimeBased = false,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    vec4 orig = texture(uTexSampler, vTexSamplingCoord);
    vec2 step = uTexelSize * (1.0 + uIntensity * 7.0);
    vec3 sum = orig.rgb * 0.227027;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2( step.x, 0.0), 0.0, 1.0)).rgb * 0.121622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2(-step.x, 0.0), 0.0, 1.0)).rgb * 0.121622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2(0.0,  step.y), 0.0, 1.0)).rgb * 0.121622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2(0.0, -step.y), 0.0, 1.0)).rgb * 0.121622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2( step.x,  step.y), 0.0, 1.0)).rgb * 0.071622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2(-step.x,  step.y), 0.0, 1.0)).rgb * 0.071622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2( step.x, -step.y), 0.0, 1.0)).rgb * 0.071622;
    sum += texture(uTexSampler, clamp(vTexSamplingCoord + vec2(-step.x, -step.y), 0.0, 1.0)).rgb * 0.071622;
    fragColor = vec4(mix(orig.rgb, sum, uIntensity), orig.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "camera_shake",
            displayName = "Shake",
            category = "Motion",
            defaultIntensity = 0.6f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    float env = 0.5 + 0.5 * sin(uTimeSec * 4.5);
    float dx = sin(uTimeSec * 37.0) * 0.015 * env * uIntensity;
    float dy = cos(uTimeSec * 29.0) * 0.012 * env * uIntensity;
    // Slight inward zoom so shaken edges stay cleanly inside frame
    float zoom = 1.0 + 0.05 * uIntensity;
    vec2 uv = (vTexSamplingCoord - 0.5) / zoom + 0.5 + vec2(dx, dy);
    fragColor = texture(uTexSampler, clamp(uv, 0.0, 1.0));
}
""",
        ),
        ShaderEffectSpec(
            id = "film_grain",
            displayName = "Grain",
            category = "Film",
            defaultIntensity = 0.6f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec4 src = texture(uTexSampler, vTexSamplingCoord);
    float n = hash(vTexSamplingCoord * 640.0 + fract(uTimeSec * 24.0) * 97.1) - 0.5;
    vec3 grained = clamp(src.rgb + vec3(n * 0.22 * uIntensity), 0.0, 1.0);
    fragColor = vec4(grained, src.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "halation_glow",
            displayName = "Glow",
            category = "Light",
            defaultIntensity = 0.7f,
            isTimeBased = false,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

vec3 brightPass(vec3 c) {
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    return c * smoothstep(0.55, 1.0, luma);
}

void main() {
    vec4 src = texture(uTexSampler, vTexSamplingCoord);
    vec2 s = uTexelSize * 6.0;
    vec3 bloom = brightPass(src.rgb) * 0.25;
    bloom += brightPass(texture(uTexSampler, clamp(vTexSamplingCoord + vec2( s.x, 0.0), 0.0, 1.0)).rgb) * 0.1875;
    bloom += brightPass(texture(uTexSampler, clamp(vTexSamplingCoord + vec2(-s.x, 0.0), 0.0, 1.0)).rgb) * 0.1875;
    bloom += brightPass(texture(uTexSampler, clamp(vTexSamplingCoord + vec2(0.0,  s.y), 0.0, 1.0)).rgb) * 0.1875;
    bloom += brightPass(texture(uTexSampler, clamp(vTexSamplingCoord + vec2(0.0, -s.y), 0.0, 1.0)).rgb) * 0.1875;
    vec3 tinted = bloom * vec3(1.12, 0.94, 0.85);
    fragColor = vec4(clamp(src.rgb + tinted * uIntensity * 0.95, 0.0, 1.0), src.a);
}
""",
        ),
        ShaderEffectSpec(
            id = "zoom_pulse",
            displayName = "Zoom Pulse",
            category = "Motion",
            defaultIntensity = 0.65f,
            isTimeBased = true,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    float wave = 0.5 + 0.5 * sin(uTimeSec * 3.14159265 * 1.5);
    float scale = 1.0 + wave * 0.18 * uIntensity;
    vec2 uv = (vTexSamplingCoord - 0.5) / scale + 0.5;
    fragColor = texture(uTexSampler, clamp(uv, 0.0, 1.0));
}
""",
        ),
        ShaderEffectSpec(
            id = "vignette_noir",
            displayName = "Cinematic",
            category = "Color",
            defaultIntensity = 0.8f,
            isTimeBased = false,
            fragmentShaderSource = """#version 300 es
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uIntensity;
uniform float uTimeSec;
uniform vec2 uTexelSize;
in vec2 vTexSamplingCoord;
out vec4 fragColor;

void main() {
    vec4 src = texture(uTexSampler, vTexSamplingCoord);
    // Lifted matte blacks + cool shadows + crisp vignette
    vec3 lifted = src.rgb * 0.90 + vec3(0.03, 0.04, 0.07);
    float luma = dot(lifted, vec3(0.2126, 0.7152, 0.0722));
    vec3 graded = mix(vec3(luma), lifted, 0.78);
    vec2 centered = vTexSamplingCoord - 0.5;
    float dist = length(centered) * 1.41421356;
    float vig = 1.0 - smoothstep(0.32, 0.98, dist) * 0.65;
    graded *= vig;
    fragColor = vec4(clamp(mix(src.rgb, graded, uIntensity), 0.0, 1.0), src.a);
}
""",
        ),
    )

    private val specsById: Map<String, ShaderEffectSpec> = specs.associateBy { it.id }

    override fun listSpecs(): List<ShaderEffectSpec> = specs

    override fun findSpec(effectId: String): ShaderEffectSpec? = specsById[effectId]

    override fun createEffect(
        effectId: String,
        intensityProvider: () -> Float,
        skipWhenZero: Boolean,
    ): Effect? {
        val spec = specsById[effectId] ?: return null
        return ShaderEffect(
            fragmentShaderSource = spec.fragmentShaderSource,
            intensityProvider = intensityProvider,
            skipWhenZero = skipWhenZero,
        )
    }
}
