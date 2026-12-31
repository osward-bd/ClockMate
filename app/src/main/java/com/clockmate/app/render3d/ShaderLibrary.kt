package com.clockmate.app.render3d

import android.opengl.GLES20
import android.util.Log

/**
 * Dynamic 3D point light source (warm lamps, desk glow, scooter headlight, moonlight bounce).
 */
data class PointLight3D(
    val position: Vec3,
    val color: Color3,
    val intensity: Float,
    val radius: Float
)

/**
 * Scene lighting environment shared across all PBR-lit 3D meshes in a frame.
 */
data class LightingEnvironment(
    val skyColor: Color3,
    val groundColor: Color3,
    val sunDir: Vec3,
    val sunColor: Color3,
    val sunIntensity: Float,
    val ambientIntensity: Float,
    val pointLights: List<PointLight3D> = emptyList(),
    val fogColor: Color3 = Color3(0.08f, 0.09f, 0.12f),
    val fogDensity: Float = 0f,
    val roadScrollX: Float = 0f
)

/**
 * Surface material parameters for [StudioPbrLitProgram].
 *
 * `patternMode`:
 * - `0` = smooth matte/satin
 * - `1` = warm oak/walnut wood plank grain
 * - `2` = architectural limestone wall plaster micro-texture
 * - `3` = woven fabric/rug/duvet texture
 * - `4` = wet/dry road asphalt with specular sheen (`roughness < 0.25` shimmers with rain puddles!)
 * - `5` = striped pajamas (`baseColor` + crisp light stripes)
 */
data class Material3D(
    val baseColor: Color3,
    val metallic: Float = 0f,
    val roughness: Float = 0.65f,
    val emissive: Color3 = Color3(0f, 0f, 0f),
    val alpha: Float = 1f,
    val patternMode: Int = 0,
    val patternScale: Float = 4f
)

internal object GlShaderCompiler {
    private const val TAG = "ShaderLibrary"

    fun linkProgram(name: String, vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(name, GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vs == 0) return 0
        val fs = compileShader(name, GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }

        val program = GLES20.glCreateProgram()
        if (program == 0) {
            Log.e(TAG, "[$name] glCreateProgram failed")
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            return 0
        }

        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)

        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        if (linkStatus[0] == 0) {
            val info = GLES20.glGetProgramInfoLog(program)
            Log.e(TAG, "[$name] Program link error:\n$info")
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compileShader(name: String, type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) {
            Log.e(TAG, "[$name] glCreateShader($type) failed")
            return 0
        }
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)

        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val kind = if (type == GLES20.GL_VERTEX_SHADER) "VERTEX" else "FRAGMENT"
            val info = GLES20.glGetShaderInfoLog(shader)
            Log.e(TAG, "[$name] $kind shader compile error:\n$info")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}

/**
 * Studio architectural PBR-inspired lit shader (GLSL ES 1.00):
 * - Hemisphere sky/ground ambient + environment metallic reflection
 * - Directional sun/moon soft wrap diffuse + metallic Fresnel Blinn-Phong specular
 * - Up to 4 dynamic [PointLight3D]s with smooth windowed inverse-square falloff
 * - Procedural `patternMode` surface shaders (wood grain, limestone plaster, woven fabric, wet/dry asphalt, striped pajamas)
 * - Subtle exponential-squared distance fog & alpha blending
 */
class StudioPbrLitProgram {
    private var programId: Int = GlShaderCompiler.linkProgram(
        "StudioPbrLitProgram",
        VERTEX_SHADER,
        FRAGMENT_SHADER
    )

    private val aPos = GLES20.glGetAttribLocation(programId, "aPosition")
    private val aNorm = GLES20.glGetAttribLocation(programId, "aNormal")
    private val aUv = GLES20.glGetAttribLocation(programId, "aUv")

    private val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    private val uModel = GLES20.glGetUniformLocation(programId, "uModel")
    private val uNormalMatrix = GLES20.glGetUniformLocation(programId, "uNormalMatrix")
    private val uCameraPos = GLES20.glGetUniformLocation(programId, "uCameraPos")

    private val uSkyColor = GLES20.glGetUniformLocation(programId, "uSkyColor")
    private val uGroundColor = GLES20.glGetUniformLocation(programId, "uGroundColor")
    private val uSunDir = GLES20.glGetUniformLocation(programId, "uSunDir")
    private val uSunColor = GLES20.glGetUniformLocation(programId, "uSunColor")
    private val uSunIntensity = GLES20.glGetUniformLocation(programId, "uSunIntensity")
    private val uAmbientIntensity = GLES20.glGetUniformLocation(programId, "uAmbientIntensity")
    private val uFogColor = GLES20.glGetUniformLocation(programId, "uFogColor")
    private val uFogDensity = GLES20.glGetUniformLocation(programId, "uFogDensity")
    private val uRoadScrollX = GLES20.glGetUniformLocation(programId, "uRoadScrollX")

    private val uPointPos = IntArray(MAX_POINT_LIGHTS) { i ->
        GLES20.glGetUniformLocation(programId, "uPointPos[$i]")
    }
    private val uPointColor = IntArray(MAX_POINT_LIGHTS) { i ->
        GLES20.glGetUniformLocation(programId, "uPointColor[$i]")
    }
    private val uPointIntensity = IntArray(MAX_POINT_LIGHTS) { i ->
        GLES20.glGetUniformLocation(programId, "uPointIntensity[$i]")
    }
    private val uPointRadius = IntArray(MAX_POINT_LIGHTS) { i ->
        GLES20.glGetUniformLocation(programId, "uPointRadius[$i]")
    }

    private val uBaseColor = GLES20.glGetUniformLocation(programId, "uBaseColor")
    private val uMetallic = GLES20.glGetUniformLocation(programId, "uMetallic")
    private val uRoughness = GLES20.glGetUniformLocation(programId, "uRoughness")
    private val uEmissive = GLES20.glGetUniformLocation(programId, "uEmissive")
    private val uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
    private val uPatternMode = GLES20.glGetUniformLocation(programId, "uPatternMode")
    private val uPatternScale = GLES20.glGetUniformLocation(programId, "uPatternScale")

    /**
     * Last `viewProj` matrix supplied to [bind], exposed for helper draw routines that also need
     * to bind [UnlitGlowProgram] within the same frame.
     */
    var boundViewProj: FloatArray = Mat4Util.identity()
        private set

    fun bind(viewProj: FloatArray, cameraPos: Vec3, env: LightingEnvironment) {
        if (programId == 0) return
        boundViewProj = viewProj.copyOf()
        GLES20.glUseProgram(programId)

        GLES20.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES20.glUniform3f(uCameraPos, cameraPos.x, cameraPos.y, cameraPos.z)

        GLES20.glUniform3f(uSkyColor, env.skyColor.r, env.skyColor.g, env.skyColor.b)
        GLES20.glUniform3f(uGroundColor, env.groundColor.r, env.groundColor.g, env.groundColor.b)

        val sun = env.sunDir.normalized().let { if (it.lengthSquared() < 0.5f) Vec3(0.4f, 0.8f, 0.4f).normalized() else it }
        GLES20.glUniform3f(uSunDir, sun.x, sun.y, sun.z)
        GLES20.glUniform3f(uSunColor, env.sunColor.r, env.sunColor.g, env.sunColor.b)
        GLES20.glUniform1f(uSunIntensity, env.sunIntensity)
        GLES20.glUniform1f(uAmbientIntensity, env.ambientIntensity)

        GLES20.glUniform3f(uFogColor, env.fogColor.r, env.fogColor.g, env.fogColor.b)
        GLES20.glUniform1f(uFogDensity, env.fogDensity.coerceAtLeast(0f))
        GLES20.glUniform1f(uRoadScrollX, env.roadScrollX)

        for (i in 0 until MAX_POINT_LIGHTS) {
            val light = env.pointLights.getOrNull(i)
            if (light != null && light.intensity > 0f && light.radius > 0.001f) {
                GLES20.glUniform3f(uPointPos[i], light.position.x, light.position.y, light.position.z)
                GLES20.glUniform3f(uPointColor[i], light.color.r, light.color.g, light.color.b)
                GLES20.glUniform1f(uPointIntensity[i], light.intensity)
                GLES20.glUniform1f(uPointRadius[i], light.radius)
            } else {
                GLES20.glUniform3f(uPointPos[i], 0f, 0f, 0f)
                GLES20.glUniform3f(uPointColor[i], 0f, 0f, 0f)
                GLES20.glUniform1f(uPointIntensity[i], 0f)
                GLES20.glUniform1f(uPointRadius[i], 1f)
            }
        }
    }

    fun drawMesh(mesh: GpuMesh, modelMatrix: FloatArray, material: Material3D) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)

        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        val normalMat = Mat4Util.normalMatrix3(modelMatrix)
        GLES20.glUniformMatrix3fv(uNormalMatrix, 1, false, normalMat, 0)

        GLES20.glUniform3f(uBaseColor, material.baseColor.r, material.baseColor.g, material.baseColor.b)
        GLES20.glUniform1f(uMetallic, material.metallic.coerceIn(0f, 1f))
        GLES20.glUniform1f(uRoughness, material.roughness.coerceIn(0.05f, 1f))
        GLES20.glUniform3f(uEmissive, material.emissive.r, material.emissive.g, material.emissive.b)
        GLES20.glUniform1f(uAlpha, material.alpha.coerceIn(0f, 1f))
        GLES20.glUniform1i(uPatternMode, material.patternMode)
        GLES20.glUniform1f(uPatternScale, material.patternScale.coerceAtLeast(0.1f))

        val isTransparent = material.alpha < 0.999f
        if (isTransparent) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
        }

        mesh.draw(aPos, aNorm, aUv)

        if (isTransparent) {
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val MAX_POINT_LIGHTS = 4

        private const val VERTEX_SHADER = """#version 100
attribute vec3 aPosition;
attribute vec3 aNormal;
attribute vec2 aUv;

uniform mat4 uViewProj;
uniform mat4 uModel;
uniform mat3 uNormalMatrix;

varying vec3 vWorldPos;
varying vec3 vNormal;
varying vec2 vUv;

void main() {
    vec4 worldPos = uModel * vec4(aPosition, 1.0);
    vWorldPos = worldPos.xyz;
    vec3 rawN = uNormalMatrix * aNormal;
    float rawNLen = length(rawN);
    vNormal = (rawNLen > 0.0001) ? (rawN / rawNLen) : vec3(0.0, 1.0, 0.0);
    vUv = aUv;
    gl_Position = uViewProj * worldPos;
}
"""

        private const val FRAGMENT_SHADER = """#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec3 vWorldPos;
varying vec3 vNormal;
varying vec2 vUv;

uniform vec3 uCameraPos;
uniform vec3 uSkyColor;
uniform vec3 uGroundColor;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform float uSunIntensity;
uniform float uAmbientIntensity;
uniform vec3 uFogColor;
uniform float uFogDensity;
uniform float uRoadScrollX;

uniform vec3 uPointPos[4];
uniform vec3 uPointColor[4];
uniform float uPointIntensity[4];
uniform float uPointRadius[4];

uniform vec3 uBaseColor;
uniform float uMetallic;
uniform float uRoughness;
uniform vec3 uEmissive;
uniform float uAlpha;
uniform int uPatternMode;
uniform float uPatternScale;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

void applySurfacePattern(
    inout vec3 albedo,
    inout float roughness,
    vec3 worldPos,
    vec3 normal,
    vec2 uv,
    int mode,
    float scale
) {
    if (mode == 1) {
        // Warm oak/walnut wood plank grain
        vec2 wp = (abs(normal.y) > 0.65) ? worldPos.xz : vec2(worldPos.x + worldPos.z, worldPos.y);
        vec2 p = wp * scale;
        float plankIdx = floor(p.y * 2.5);
        float plankEdge = abs(fract(p.y * 2.5) - 0.5);
        float seam = smoothstep(0.46, 0.50, plankEdge);
        float ring = sin((p.y * 14.0 + valueNoise(vec2(p.x * 1.4, p.y * 4.0)) * 3.8));
        float grain = ring * 0.5 + 0.5;
        float plankTone = 0.90 + 0.18 * hash21(vec2(plankIdx, 7.13));
        albedo *= plankTone * (0.88 + 0.18 * grain) * (1.0 - 0.24 * seam);
        roughness = clamp(roughness + 0.06 * seam - 0.04 * grain, 0.12, 0.95);
    } else if (mode == 2) {
        // Architectural limestone wall plaster micro-texture
        vec2 p = (abs(normal.y) > 0.65) ? worldPos.xz : vec2(worldPos.x + worldPos.z, worldPos.y);
        float n1 = valueNoise(p * scale * 2.5);
        float n2 = valueNoise(p * scale * 9.0 + vec2(3.7, 1.9));
        float plaster = (n1 * 0.65 + n2 * 0.35) - 0.5;
        albedo *= (1.0 + plaster * 0.11);
        roughness = clamp(roughness + plaster * 0.08, 0.25, 0.98);
    } else if (mode == 3) {
        // Woven fabric / rug / duvet texture
        vec2 p = uv * scale * 12.0;
        float warp = sin(p.x * 3.14159) * 0.5 + 0.5;
        float weft = sin(p.y * 3.14159) * 0.5 + 0.5;
        float weave = mix(warp, weft, 0.5);
        float micro = valueNoise(p * 0.35) - 0.5;
        albedo *= (0.92 + 0.11 * weave + 0.05 * micro);
        roughness = clamp(roughness + 0.06 * (1.0 - weave), 0.35, 0.98);
    } else if (mode == 4) {
        // Wet / dry road asphalt with specular sheen (scrolls seamlessly with uRoadScrollX)
        vec2 p = vec2(worldPos.x + uRoadScrollX, worldPos.z) * scale;
        float grit = valueNoise(p * 9.0) * 0.6 + valueNoise(p * 23.0) * 0.4;
        albedo *= (0.86 + 0.24 * grit);
        if (roughness < 0.25) {
            // Wet rain puddles make low-roughness asphalt reflections shimmer
            float puddle = smoothstep(0.42, 0.68, valueNoise(p * 0.85 + vec2(1.3, 4.7)));
            roughness = mix(roughness + 0.10 * grit, 0.06, puddle);
            albedo *= mix(0.84, 0.68, puddle);
        } else {
            roughness = clamp(roughness + (grit - 0.5) * 0.12, 0.25, 0.98);
        }
    } else if (mode == 5) {
        // Striped pajamas (baseColor + crisp light cream stripes)
        float stripeCoord = (uv.x * scale * 5.0) + (uv.y * 0.15);
        float stripe = smoothstep(0.42, 0.58, sin(stripeCoord * 6.28318) * 0.5 + 0.5);
        vec3 cream = mix(albedo, vec3(0.95, 0.93, 0.89), 0.72);
        albedo = mix(albedo, cream, stripe * 0.85);
    }
}

vec3 computeLightContribution(
    vec3 N,
    vec3 V,
    vec3 L,
    vec3 lightColor,
    float lightIntensity,
    vec3 albedo,
    float metallic,
    float roughness,
    vec3 F0,
    float shininess
) {
    float NdotL = dot(N, L);
    // Soft wrap diffuse for warm architectural studio look
    float wrapDiffuse = max(0.0, (NdotL + 0.22) / 1.22);
    vec3 diffuse = albedo * (1.0 - metallic * 0.82) * wrapDiffuse;

    vec3 halfVec = L + V;
    float hLen = length(halfVec);
    vec3 H = (hLen > 0.0001) ? (halfVec / hLen) : N;
    float NdotH = clamp(dot(N, H), 0.0, 1.0);
    float VdotH = clamp(dot(V, H), 0.0, 1.0);

    // NaN-safe Schlick Fresnel using explicit products
    float omV = clamp(1.0 - VdotH, 0.0, 1.0);
    float omV2 = omV * omV;
    float fresnelTerm = omV2 * omV2 * omV;
    vec3 F = F0 + (vec3(1.0) - F0) * fresnelTerm;

    float specPower = (NdotH > 0.0001) ? pow(NdotH, shininess) : 0.0;
    float specNorm = (shininess + 8.0) / 25.1327;
    float specGate = smoothstep(-0.08, 0.18, NdotL);
    vec3 specular = F * specPower * specNorm * specGate * mix(0.42, 1.35, metallic) * (1.15 - 0.65 * roughness);

    return (diffuse + specular) * lightColor * lightIntensity;
}

void main() {
    float nLen = length(vNormal);
    vec3 N = (nLen > 0.0001) ? (vNormal / nLen) : vec3(0.0, 1.0, 0.0);
    vec3 rawV = uCameraPos - vWorldPos;
    float vLen = length(rawV);
    vec3 V = (vLen > 0.0001) ? (rawV / vLen) : vec3(0.0, 0.0, 1.0);

    vec3 albedo = uBaseColor;
    float roughness = uRoughness;
    applySurfacePattern(albedo, roughness, vWorldPos, N, vUv, uPatternMode, uPatternScale);

    vec3 F0 = mix(vec3(0.04), albedo, uMetallic);
    float gloss = 1.0 - roughness;
    float shininess = mix(10.0, 180.0, gloss * gloss);

    // Hemisphere ambient + subtle metallic sky-bounce reflection
    float hemiMix = N.y * 0.5 + 0.5;
    vec3 hemiLight = mix(uGroundColor, uSkyColor, hemiMix);
    vec3 R = reflect(-V, N);
    vec3 envSpecColor = mix(uGroundColor, uSkyColor, clamp(R.y * 0.5 + 0.5, 0.0, 1.0));
    float NdotV = clamp(dot(N, V), 0.0, 1.0);
    float omNV = clamp(1.0 - NdotV, 0.0, 1.0);
    float omNV2 = omNV * omNV;
    vec3 envFresnel = F0 + (max(vec3(1.0 - roughness), F0) - F0) * (omNV2 * omNV2);

    vec3 color = hemiLight * albedo * (1.0 - uMetallic * 0.65) * uAmbientIntensity;
    color += envSpecColor * envFresnel * (0.28 + 0.72 * uMetallic) * (1.0 - roughness * 0.65) * uAmbientIntensity;

    // Directional sun / moon
    if (uSunIntensity > 0.001) {
        float sunLen = length(uSunDir);
        vec3 sunL = (sunLen > 0.0001) ? (uSunDir / sunLen) : vec3(0.0, 1.0, 0.0);
        color += computeLightContribution(
            N, V, sunL, uSunColor, uSunIntensity, albedo, uMetallic, roughness, F0, shininess
        );
    }

    // 4 dynamic point lights with smooth windowed inverse-square falloff
    for (int i = 0; i < 4; i++) {
        float pInt = uPointIntensity[i];
        if (pInt > 0.001) {
            vec3 toLight = uPointPos[i] - vWorldPos;
            float dist = length(toLight);
            float rad = max(uPointRadius[i], 0.05);
            if (dist < rad) {
                vec3 pL = toLight / max(dist, 0.0001);
                float win = clamp(1.0 - (dist / rad), 0.0, 1.0);
                float atten = (win * win) / (1.0 + 0.35 * dist * dist);
                color += computeLightContribution(
                    N, V, pL, uPointColor[i], pInt * atten, albedo, uMetallic, roughness, F0, shininess
                );
            }
        }
    }

    // Emissive glow (LED headlights, lamps, 7-segment bars)
    color += uEmissive;

    // Subtle distance fog
    if (uFogDensity > 0.0001) {
        float camDist = length(uCameraPos - vWorldPos);
        float fogTerm = camDist * uFogDensity;
        float fogFactor = clamp(1.0 - exp(-fogTerm * fogTerm), 0.0, 0.88);
        color = mix(color, uFogColor, fogFactor);
    }

    // Gentle filmic highlight roll-off to preserve crisp metallic luster without harsh clipping
    color = color / (vec3(1.0) + color * 0.22);

    gl_FragColor = vec4(color, uAlpha);
}
"""
    }
}

/**
 * Renders the 3D Clock Mechanic rig behind the frosted glass into an offscreen FBO texture.
 * Outputs `(silhouetteMask = 1.0, normalizedDistFromGlass, 0.0, 1.0)` where
 * `normalizedDistFromGlass = clamp((glassZ - worldPos.z) / chamberDepth, 0.0, 1.0)`.
 */
class SilhouetteDepthProgram {
    private var programId: Int = GlShaderCompiler.linkProgram(
        "SilhouetteDepthProgram",
        VERTEX_SHADER,
        FRAGMENT_SHADER
    )

    private val aPos = GLES20.glGetAttribLocation(programId, "aPosition")
    private val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    private val uModel = GLES20.glGetUniformLocation(programId, "uModel")
    private val uGlassZ = GLES20.glGetUniformLocation(programId, "uGlassZ")
    private val uChamberDepth = GLES20.glGetUniformLocation(programId, "uChamberDepth")

    fun bind(viewProj: FloatArray, glassZ: Float, chamberDepth: Float) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)
        GLES20.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES20.glUniform1f(uGlassZ, glassZ)
        GLES20.glUniform1f(uChamberDepth, chamberDepth.coerceAtLeast(0.05f))
    }

    fun drawMesh(mesh: GpuMesh, modelMatrix: FloatArray) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        mesh.draw(aPos, -1, -1)
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """#version 100
attribute vec3 aPosition;

uniform mat4 uViewProj;
uniform mat4 uModel;

varying vec3 vWorldPos;

void main() {
    vec4 worldPos = uModel * vec4(aPosition, 1.0);
    vWorldPos = worldPos.xyz;
    gl_Position = uViewProj * worldPos;
}
"""

        private const val FRAGMENT_SHADER = """#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec3 vWorldPos;

uniform float uGlassZ;
uniform float uChamberDepth;

void main() {
    float normalizedDistFromGlass = clamp((uGlassZ - vWorldPos.z) / max(uChamberDepth, 0.001), 0.0, 1.0);
    gl_FragColor = vec4(1.0, normalizedDistFromGlass, 0.0, 1.0);
}
"""
    }
}

/**
 * 2-pass separable depth-modulated Gaussian blur for Maarten Baas frosted-glass silhouettes.
 * Pass H uses `texelStep = (1/width, 0)` and Pass V uses `texelStep = (0, 1/height)`.
 * Closer geometry (`depth -> 0`) gets `blurRadius ≈ 1.5` texels (razor-crisp);
 * deeper geometry (`depth -> 1`) gets `blurRadius ≈ 16.0` texels (dreamy soft frosted diffusion).
 */
class FrostedGlassBlurProgram {
    private var programId: Int = GlShaderCompiler.linkProgram(
        "FrostedGlassBlurProgram",
        VERTEX_SHADER,
        FRAGMENT_SHADER
    )

    private val aPos = GLES20.glGetAttribLocation(programId, "aPosition")
    private val aUv = GLES20.glGetAttribLocation(programId, "aUv")

    private val uSourceTex = GLES20.glGetUniformLocation(programId, "uSourceTex")
    private val uTexelStep = GLES20.glGetUniformLocation(programId, "uTexelStep")
    private val uRadiusScale = GLES20.glGetUniformLocation(programId, "uRadiusScale")

    /**
     * Runs one separable blur pass over [quad] (expects `MeshLibrary.unitQuadXY`, size 1x1).
     */
    fun drawPass(
        quad: GpuMesh,
        sourceTexId: Int,
        texelStepX: Float,
        texelStepY: Float,
        radiusScale: Float = 1f
    ) {
        if (programId == 0 || sourceTexId == 0) return
        GLES20.glUseProgram(programId)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, sourceTexId)
        GLES20.glUniform1i(uSourceTex, 0)
        GLES20.glUniform2f(uTexelStep, texelStepX, texelStepY)
        GLES20.glUniform1f(uRadiusScale, radiusScale.coerceAtLeast(0.1f))

        quad.draw(aPos, -1, aUv)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """#version 100
attribute vec3 aPosition;
attribute vec2 aUv;

varying vec2 vUv;

void main() {
    vUv = aUv;
    gl_Position = vec4(aPosition.xy * 2.0, 0.0, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vUv;

uniform sampler2D uSourceTex;
uniform vec2 uTexelStep;
uniform float uRadiusScale;

void main() {
    vec4 center = texture2D(uSourceTex, vUv);

    // Preserve exact near-glass depth on solid silhouette pixels (no deep-torso bleed into crisp hands);
    // probe neighborhood only on outer halo pixels so silhouettes diffuse smoothly outward.
    float depthFromGlass = center.g;
    if (center.r <= 0.25) {
        float depthSum = center.g * center.r;
        float weightSum = center.r;
        for (int p = -2; p <= 2; p++) {
            if (p != 0) {
                vec2 pUv = clamp(vUv + uTexelStep * (float(p) * 3.0 * uRadiusScale), vec2(0.001), vec2(0.999));
                vec4 ps = texture2D(uSourceTex, pUv);
                depthSum += ps.g * ps.r;
                weightSum += ps.r;
            }
        }
        depthFromGlass = (weightSum > 0.001) ? (depthSum / weightSum) : 0.65;
    }

    float blurRadius = mix(1.5, 16.0, clamp(depthFromGlass, 0.0, 1.0)) * uRadiusScale;
    vec2 stepVec = uTexelStep * (blurRadius / 6.0);

    // 13-tap Gaussian kernel (sigma ~ 2.4 taps -> smooth wide frosted diffusion)
    float maskAccum = 0.0;
    float depthAccum = 0.0;
    float depthMaskWeight = 0.0;
    float normWeight = 0.0;

    for (int i = -6; i <= 6; i++) {
        float fi = float(i);
        float w = exp(-(fi * fi) / 11.5);
        vec2 sUv = clamp(vUv + stepVec * fi, vec2(0.001), vec2(0.999));
        vec4 s = texture2D(uSourceTex, sUv);
        maskAccum += s.r * w;
        depthAccum += s.g * s.r * w;
        depthMaskWeight += s.r * w;
        normWeight += w;
    }

    float finalMask = maskAccum / max(normWeight, 0.0001);
    float finalDepth = (depthMaskWeight > 0.0001) ? (depthAccum / depthMaskWeight) : depthFromGlass;
    gl_FragColor = vec4(finalMask, finalDepth, 0.0, 1.0);
}
"""
    }
}

/**
 * Composites the luminous frosted architectural glass panel in 3D space:
 * - Subtle procedural frosted micro-grain & soft bezel vignette
 * - Animated rain droplets beading down the glass when `rainIntensity > 0`
 * - Translucent sky refraction/tint (`glassOpacity`)
 * - Depth-blurred Maarten Baas silhouette shadow behind the glass!
 */
class FrostedGlassCompositeProgram {
    private var programId: Int = GlShaderCompiler.linkProgram(
        "FrostedGlassCompositeProgram",
        VERTEX_SHADER,
        FRAGMENT_SHADER
    )

    private val aPos = GLES20.glGetAttribLocation(programId, "aPosition")
    private val aUv = GLES20.glGetAttribLocation(programId, "aUv")

    private val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    private val uModel = GLES20.glGetUniformLocation(programId, "uModel")
    private val uSilhouetteTex = GLES20.glGetUniformLocation(programId, "uSilhouetteTex")
    private val uGlassTint = GLES20.glGetUniformLocation(programId, "uGlassTint")
    private val uSilhouetteColor = GLES20.glGetUniformLocation(programId, "uSilhouetteColor")
    private val uGlassOpacity = GLES20.glGetUniformLocation(programId, "uGlassOpacity")
    private val uRainIntensity = GLES20.glGetUniformLocation(programId, "uRainIntensity")
    private val uTimeSec = GLES20.glGetUniformLocation(programId, "uTimeSec")

    fun drawGlass(
        quad: GpuMesh,
        viewProj: FloatArray,
        modelMatrix: FloatArray,
        silhouetteTexId: Int,
        glassTint: Color3,
        silhouetteColor: Color3 = Color3(0.08f, 0.09f, 0.11f),
        glassOpacity: Float = 0.78f,
        rainIntensity: Float = 0f,
        timeSec: Float = 0f
    ) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)

        GLES20.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, silhouetteTexId)
        GLES20.glUniform1i(uSilhouetteTex, 0)

        GLES20.glUniform3f(uGlassTint, glassTint.r, glassTint.g, glassTint.b)
        GLES20.glUniform3f(uSilhouetteColor, silhouetteColor.r, silhouetteColor.g, silhouetteColor.b)
        GLES20.glUniform1f(uGlassOpacity, glassOpacity.coerceIn(0.05f, 1f))
        GLES20.glUniform1f(uRainIntensity, rainIntensity.coerceIn(0f, 1f))
        GLES20.glUniform1f(uTimeSec, timeSec)

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)

        quad.draw(aPos, -1, aUv)

        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """#version 100
attribute vec3 aPosition;
attribute vec2 aUv;

uniform mat4 uViewProj;
uniform mat4 uModel;

varying vec2 vUv;

void main() {
    vUv = aUv;
    gl_Position = uViewProj * (uModel * vec4(aPosition, 1.0));
}
"""

        private const val FRAGMENT_SHADER = """#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vUv;

uniform sampler2D uSilhouetteTex;
uniform vec3 uGlassTint;
uniform vec3 uSilhouetteColor;
uniform float uGlassOpacity;
uniform float uRainIntensity;
uniform float uTimeSec;

float hash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

// Procedural beading rain droplets sliding down frosted glass
vec2 rainDropLayer(vec2 uv, float t, vec2 grid) {
    vec2 gv = uv * grid;
    float colId = floor(gv.x);
    float colShift = hash21(vec2(colId, 13.7));
    gv.y += t * (0.28 + 0.25 * colShift) + colShift * 6.28;
    vec2 id = floor(gv);
    vec2 f = fract(gv) - 0.5;

    float rnd = hash21(id);
    float xOff = (rnd - 0.5) * 0.52;
    float yOff = sin(t * 1.4 + rnd * 6.28) * 0.18;
    vec2 d = (f - vec2(xOff, yOff)) * vec2(1.0, 1.55);
    float dist = length(d);

    float dropMask = (1.0 - smoothstep(0.06, 0.24, dist)) * step(0.45, rnd);
    float trail = (1.0 - smoothstep(0.02, 0.11, abs(f.x - xOff))) * smoothstep(-0.45, 0.35, f.y - yOff) * step(0.55, rnd);
    return vec2(dropMask, trail * 0.45);
}

void main() {
    // Subtle frosted etched-glass micro-grain
    float grain = (hash21(floor(vUv * 260.0)) - 0.5) * 0.055;

    // Optional animated rain beading on glass
    float dropHighlight = 0.0;
    vec2 refractUv = vUv;
    if (uRainIntensity > 0.01) {
        vec2 r1 = rainDropLayer(vUv, uTimeSec, vec2(14.0, 7.0));
        vec2 r2 = rainDropLayer(vUv + vec2(0.37, 0.19), uTimeSec * 0.72, vec2(22.0, 11.0));
        float drops = clamp((r1.x + r2.x * 0.75 + r1.y + r2.y * 0.5) * uRainIntensity, 0.0, 1.0);
        refractUv += vec2(r1.x - r2.x, r1.x + r2.x) * 0.008 * uRainIntensity;
        dropHighlight = drops * 0.24;
    }

    vec4 silSample = texture2D(uSilhouetteTex, clamp(refractUv, vec2(0.002), vec2(0.998)));
    float silMask = clamp(silSample.r, 0.0, 1.0);
    float silDepth = clamp(silSample.g, 0.0, 1.0);

    // Near-glass silhouette is crisp & dark; deep chamber silhouette is lighter & diffused
    float depthOpacity = mix(0.92, 0.44, silDepth);
    float effectiveSil = clamp(silMask * depthOpacity, 0.0, 0.94);

    // Soft architectural glass gradient + subtle diagonal skylight sheen scaled for OLED night comfort
    float tintLuma = clamp(dot(uGlassTint, vec3(0.299, 0.587, 0.114)), 0.0, 1.0);
    float sheenScale = mix(0.20, 1.0, tintLuma);
    float diagSheen = smoothstep(0.15, 0.85, (vUv.x * 0.45 + vUv.y * 0.75)) * 0.12 * sheenScale;
    vec2 edgeDist = abs(vUv - vec2(0.5)) * 2.0;
    float edgeRadius = max(edgeDist.x, edgeDist.y);
    float bezelVignette = smoothstep(0.76, 1.0, edgeRadius);
    float rimHighlight = smoothstep(0.92, 0.99, edgeRadius) * 0.10 * sheenScale;

    vec3 glassColor = uGlassTint + vec3(diagSheen + grain + dropHighlight + rimHighlight);
    glassColor *= (1.0 - bezelVignette * 0.26);

    vec3 finalColor = mix(glassColor, uSilhouetteColor, effectiveSil);
    float finalAlpha = clamp(uGlassOpacity + effectiveSil * 0.42 + bezelVignette * 0.12 + dropHighlight * 0.2, 0.0, 0.98);

    gl_FragColor = vec4(finalColor, finalAlpha);
}
"""
    }
}

/**
 * Clean unlit emissive glow shader for volumetric headlight/moonlight cones, glowing 7-segment bars,
 * Focus bezel progress rim, 3D rain streaks, and twinkling stars.
 */
class UnlitGlowProgram {
    private var programId: Int = GlShaderCompiler.linkProgram(
        "UnlitGlowProgram",
        VERTEX_SHADER,
        FRAGMENT_SHADER
    )

    private val aPos = GLES20.glGetAttribLocation(programId, "aPosition")
    private val aUv = GLES20.glGetAttribLocation(programId, "aUv")

    private val uViewProj = GLES20.glGetUniformLocation(programId, "uViewProj")
    private val uModel = GLES20.glGetUniformLocation(programId, "uModel")
    private val uColor = GLES20.glGetUniformLocation(programId, "uColor")
    private val uAlpha = GLES20.glGetUniformLocation(programId, "uAlpha")
    private val uSoftEdge = GLES20.glGetUniformLocation(programId, "uSoftEdge")

    fun bind(viewProj: FloatArray) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)
        GLES20.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
    }

    fun drawMesh(
        mesh: GpuMesh,
        modelMatrix: FloatArray,
        color: Color3,
        alpha: Float = 1f,
        softEdge: Float = 0f,
        additive: Boolean = false
    ) {
        if (programId == 0) return
        GLES20.glUseProgram(programId)

        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(uColor, color.r, color.g, color.b)
        GLES20.glUniform1f(uAlpha, alpha.coerceIn(0f, 1f))
        GLES20.glUniform1f(uSoftEdge, softEdge.coerceIn(0f, 1f))

        val needsBlend = additive || alpha < 0.999f || softEdge > 0.001f
        if (needsBlend) {
            GLES20.glEnable(GLES20.GL_BLEND)
            if (additive) {
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
            } else {
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            }
            GLES20.glDepthMask(false)
        }

        mesh.draw(aPos, -1, aUv)

        if (needsBlend) {
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    fun release() {
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val VERTEX_SHADER = """#version 100
attribute vec3 aPosition;
attribute vec2 aUv;

uniform mat4 uViewProj;
uniform mat4 uModel;

varying vec2 vUv;

void main() {
    vUv = aUv;
    gl_Position = uViewProj * (uModel * vec4(aPosition, 1.0));
}
"""

        private const val FRAGMENT_SHADER = """#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

varying vec2 vUv;

uniform vec3 uColor;
uniform float uAlpha;
uniform float uSoftEdge;

void main() {
    float a = uAlpha;
    if (uSoftEdge > 0.001) {
        // Smooth volumetric beam / radial halo falloff along V (and soft edge fade)
        float vFade = smoothstep(0.0, 0.25, vUv.y) * (1.0 - smoothstep(0.15, 1.0, vUv.y));
        float radialFade = 1.0 - smoothstep(0.2, 0.5, length(vUv - vec2(0.5)));
        float edgeFade = mix(vFade, radialFade, 0.35);
        a *= mix(1.0, edgeFade, uSoftEdge);
    }
    gl_FragColor = vec4(uColor, a);
}
"""
    }
}

/**
 * Compiles, caches, and manages the lifecycle of all OpenGL ES 2.0 shader programs in ClockMate v3.0.0.
 */
class ShaderLibrary {
    private var _pbrLit: StudioPbrLitProgram? = null
    private var _silhouetteDepth: SilhouetteDepthProgram? = null
    private var _frostedBlur: FrostedGlassBlurProgram? = null
    private var _frostedComposite: FrostedGlassCompositeProgram? = null
    private var _unlitGlow: UnlitGlowProgram? = null

    val pbrLit: StudioPbrLitProgram
        get() = _pbrLit ?: StudioPbrLitProgram().also { _pbrLit = it }

    val silhouetteDepth: SilhouetteDepthProgram
        get() = _silhouetteDepth ?: SilhouetteDepthProgram().also { _silhouetteDepth = it }

    val frostedBlur: FrostedGlassBlurProgram
        get() = _frostedBlur ?: FrostedGlassBlurProgram().also { _frostedBlur = it }

    val frostedComposite: FrostedGlassCompositeProgram
        get() = _frostedComposite ?: FrostedGlassCompositeProgram().also { _frostedComposite = it }

    val unlitGlow: UnlitGlowProgram
        get() = _unlitGlow ?: UnlitGlowProgram().also { _unlitGlow = it }

    /**
     * Eagerly compiles all shader programs (optional; properties also compile lazily on GL thread).
     */
    fun warmUp() {
        pbrLit
        silhouetteDepth
        frostedBlur
        frostedComposite
        unlitGlow
    }

    /**
     * Deletes all compiled GL shader programs and resets cached instances.
     */
    fun release() {
        _pbrLit?.release()
        _silhouetteDepth?.release()
        _frostedBlur?.release()
        _frostedComposite?.release()
        _unlitGlow?.release()

        _pbrLit = null
        _silhouetteDepth = null
        _frostedBlur = null
        _frostedComposite = null
        _unlitGlow = null
    }
}
