package com.clockmate.app.render3d

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 3D floating-point vector for positions, directions, normals, and scale factors.
 * Pure Kotlin implementation so JVM unit tests run identically to Android runtime.
 */
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)

    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)

    operator fun times(s: Float): Vec3 = Vec3(x * s, y * s, z * s)

    operator fun div(s: Float): Vec3 {
        if (abs(s) < 1e-8f) return ZERO
        val inv = 1f / s
        return Vec3(x * inv, y * inv, z * inv)
    }

    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z

    fun length(): Float = sqrt(lengthSquared().toDouble()).toFloat()

    fun normalized(): Vec3 {
        val len = length()
        if (len < 1e-7f) return ZERO
        val inv = 1f / len
        return Vec3(x * inv, y * inv, z * inv)
    }

    fun lerp(to: Vec3, t: Float): Vec3 = Vec3(
        x + (to.x - x) * t,
        y + (to.y - y) * t,
        z + (to.z - z) * t
    )

    fun distanceTo(o: Vec3): Float = (this - o).length()

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        val UP = Vec3(0f, 1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
    }
}

/**
 * Linear RGB color triple (typically 0..1, HDR values > 1 allowed for emissive/lights).
 */
data class Color3(
    val r: Float,
    val g: Float,
    val b: Float
) {
    fun lerp(to: Color3, t: Float): Color3 = Color3(
        r + (to.r - r) * t,
        g + (to.g - g) * t,
        b + (to.b - b) * t
    )

    fun scaled(s: Float): Color3 = Color3(r * s, g * s, b * s)

    companion object {
        val BLACK = Color3(0f, 0f, 0f)
        val WHITE = Color3(1f, 1f, 1f)

        /**
         * Creates a [Color3] from an `0xRRGGBB` or `0xAARRGGBB` integer hex value.
         */
        fun fromHex(hex: Int): Color3 {
            val r = ((hex ushr 16) and 0xFF) / 255f
            val g = ((hex ushr 8) and 0xFF) / 255f
            val b = (hex and 0xFF) / 255f
            return Color3(r, g, b)
        }
    }
}

/**
 * Unit quaternion representing 3D orientations in right-handed OpenGL coordinates.
 */
data class Quat(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f
) {
    operator fun times(o: Quat): Quat = Quat(
        x = w * o.x + x * o.w + y * o.z - z * o.y,
        y = w * o.y - x * o.z + y * o.w + z * o.x,
        z = w * o.z + x * o.y - y * o.x + z * o.w,
        w = w * o.w - x * o.x - y * o.y - z * o.z
    )

    fun normalized(): Quat {
        val lenSq = x * x + y * y + z * z + w * w
        if (lenSq < 1e-12f || !lenSq.isFinite()) return IDENTITY
        val inv = (1.0 / sqrt(lenSq.toDouble())).toFloat()
        return Quat(x * inv, y * inv, z * inv, w * inv)
    }

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    fun rotateVec(v: Vec3): Vec3 {
        val q = normalized()
        val u = Vec3(q.x, q.y, q.z)
        val t = u.cross(v) * 2f
        return v + (t * q.w) + u.cross(t)
    }

    /**
     * Converts this quaternion into a 16-float column-major OpenGL rotation matrix.
     */
    fun toMat4(): FloatArray {
        val q = normalized()
        val xx = q.x * q.x
        val yy = q.y * q.y
        val zz = q.z * q.z
        val xy = q.x * q.y
        val xz = q.x * q.z
        val yz = q.y * q.z
        val wx = q.w * q.x
        val wy = q.w * q.y
        val wz = q.w * q.z

        return floatArrayOf(
            // Column 0
            1f - 2f * (yy + zz),
            2f * (xy + wz),
            2f * (xz - wy),
            0f,
            // Column 1
            2f * (xy - wz),
            1f - 2f * (xx + zz),
            2f * (yz + wx),
            0f,
            // Column 2
            2f * (xz + wy),
            2f * (yz - wx),
            1f - 2f * (xx + yy),
            0f,
            // Column 3
            0f,
            0f,
            0f,
            1f
        )
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        /**
         * Creates a quaternion from Euler angles in degrees using right-handed intrinsic YXZ order:
         * `qYaw(+Y) * qPitch(+X) * qRoll(+Z)`.
         */
        fun fromEuler(pitchDeg: Float, yawDeg: Float, rollDeg: Float): Quat {
            val halfPitch = Math.toRadians(pitchDeg.toDouble()) * 0.5
            val halfYaw = Math.toRadians(yawDeg.toDouble()) * 0.5
            val halfRoll = Math.toRadians(rollDeg.toDouble()) * 0.5

            val sx = sin(halfPitch).toFloat()
            val cx = cos(halfPitch).toFloat()
            val sy = sin(halfYaw).toFloat()
            val cy = cos(halfYaw).toFloat()
            val sz = sin(halfRoll).toFloat()
            val cz = cos(halfRoll).toFloat()

            return Quat(
                x = cy * sx * cz + sy * cx * sz,
                y = sy * cx * cz - cy * sx * sz,
                z = cy * cx * sz - sy * sx * cz,
                w = cy * cx * cz + sy * sx * sz
            ).normalized()
        }

        /**
         * Creates a quaternion rotating [angleDeg] degrees around [axis] (right-hand rule).
         */
        fun fromAxisAngle(axis: Vec3, angleDeg: Float): Quat {
            val len = axis.length()
            if (len < 1e-7f) return IDENTITY
            val n = axis / len
            val halfRad = Math.toRadians(angleDeg.toDouble()) * 0.5
            val s = sin(halfRad).toFloat()
            val c = cos(halfRad).toFloat()
            return Quat(n.x * s, n.y * s, n.z * s, c).normalized()
        }

        /**
         * Spherical linear interpolation between [a] and [b] with shortest-path handling
         * (negating [b] when dot < 0) and safe small-angle linear fallback to guarantee zero NaNs.
         */
        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            val u = t.coerceIn(0f, 1f)
            val qa = a.normalized()
            val qb = b.normalized()

            var dot = qa.x * qb.x + qa.y * qb.y + qa.z * qb.z + qa.w * qb.w
            var bx = qb.x
            var by = qb.y
            var bz = qb.z
            var bw = qb.w

            if (dot < 0f) {
                dot = -dot
                bx = -bx
                by = -by
                bz = -bz
                bw = -bw
            }

            val clampedDot = dot.coerceIn(0f, 1f)
            if (clampedDot > 0.9995f) {
                return Quat(
                    x = qa.x + u * (bx - qa.x),
                    y = qa.y + u * (by - qa.y),
                    z = qa.z + u * (bz - qa.z),
                    w = qa.w + u * (bw - qa.w)
                ).normalized()
            }

            val theta0 = acos(clampedDot.toDouble())
            val sinTheta0 = sin(theta0)
            if (abs(sinTheta0) < 1e-7) {
                return Quat(
                    x = qa.x + u * (bx - qa.x),
                    y = qa.y + u * (by - qa.y),
                    z = qa.z + u * (bz - qa.z),
                    w = qa.w + u * (bw - qa.w)
                ).normalized()
            }

            val theta = theta0 * u.toDouble()
            val s0 = (sin(theta0 - theta) / sinTheta0).toFloat()
            val s1 = (sin(theta) / sinTheta0).toFloat()

            return Quat(
                x = s0 * qa.x + s1 * bx,
                y = s0 * qa.y + s1 * by,
                z = s0 * qa.z + s1 * bz,
                w = s0 * qa.w + s1 * bw
            ).normalized()
        }
    }
}

/**
 * Column-major 4x4 OpenGL matrix utilities & smooth interpolation helpers.
 * Pure Kotlin implementation (no dependency on android.opengl.Matrix) for deterministic JVM tests.
 */
object Mat4Util {

    fun identity(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    /**
     * Multiplies two column-major 4x4 matrices: `result = a * b`.
     */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0 until 4) {
            val c4 = col * 4
            val b0 = b[c4]
            val b1 = b[c4 + 1]
            val b2 = b[c4 + 2]
            val b3 = b[c4 + 3]
            out[c4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        return out
    }

    /**
     * Builds a column-major TRS transform matrix (`T * R * S`).
     */
    fun trs(
        pos: Vec3,
        rot: Quat = Quat.IDENTITY,
        scale: Vec3 = Vec3(1f, 1f, 1f)
    ): FloatArray {
        val m = rot.toMat4()
        m[0] *= scale.x
        m[1] *= scale.x
        m[2] *= scale.x

        m[4] *= scale.y
        m[5] *= scale.y
        m[6] *= scale.y

        m[8] *= scale.z
        m[9] *= scale.z
        m[10] *= scale.z

        m[12] = pos.x
        m[13] = pos.y
        m[14] = pos.z
        m[15] = 1f
        return m
    }

    fun translate(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f
    )

    fun scale(x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        x, 0f, 0f, 0f,
        0f, y, 0f, 0f,
        0f, 0f, z, 0f,
        0f, 0f, 0f, 1f
    )

    /**
     * Transforms a 3D point `(p.x, p.y, p.z, 1)` by a column-major 4x4 matrix,
     * applying perspective division if `w != 0 && w != 1`.
     */
    fun transformPoint(m: FloatArray, p: Vec3): Vec3 {
        val x = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]
        val y = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]
        val z = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
        val w = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
        return if (abs(w) > 1e-7f && abs(w - 1f) > 1e-6f) {
            Vec3(x / w, y / w, z / w)
        } else {
            Vec3(x, y, z)
        }
    }

    /**
     * Right-handed OpenGL perspective projection matrix (clip Z in `[-1, 1]`).
     */
    fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val safeFov = fovYDeg.coerceIn(1f, 178f)
        val safeAspect = if (abs(aspect) < 1e-5f) 1f else aspect
        val safeNear = if (near <= 1e-5f) 0.01f else near
        val safeFar = if (far <= safeNear + 1e-4f) safeNear + 100f else far

        val f = (1.0 / tan(Math.toRadians(safeFov.toDouble()) * 0.5)).toFloat()
        val rangeInv = 1f / (safeNear - safeFar)

        return floatArrayOf(
            f / safeAspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (safeFar + safeNear) * rangeInv, -1f,
            0f, 0f, (2f * safeFar * safeNear) * rangeInv, 0f
        )
    }

    /**
     * Right-handed OpenGL orthographic projection matrix.
     */
    fun ortho(
        left: Float,
        right: Float,
        bottom: Float,
        top: Float,
        near: Float,
        far: Float
    ): FloatArray {
        val rl = if (abs(right - left) < 1e-6f) 1f else (right - left)
        val tb = if (abs(top - bottom) < 1e-6f) 1f else (top - bottom)
        val fn = if (abs(far - near) < 1e-6f) 1f else (far - near)

        return floatArrayOf(
            2f / rl, 0f, 0f, 0f,
            0f, 2f / tb, 0f, 0f,
            0f, 0f, -2f / fn, 0f,
            -(right + left) / rl,
            -(top + bottom) / tb,
            -(far + near) / fn,
            1f
        )
    }

    /**
     * Right-handed OpenGL view matrix looking from [eye] toward [target] with [up] hint.
     */
    fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): FloatArray {
        val rawForward = target - eye
        val f = if (rawForward.lengthSquared() < 1e-12f) Vec3.FORWARD else rawForward.normalized()

        val upNorm = if (up.lengthSquared() < 1e-12f) Vec3.UP else up.normalized()
        var s = f.cross(upNorm)
        if (s.lengthSquared() < 1e-10f) {
            // Forward is parallel to up; pick an orthogonal fallback up axis.
            val fallbackUp = if (abs(f.y) < 0.9f) Vec3.UP else Vec3(0f, 0f, 1f)
            s = f.cross(fallbackUp)
        }
        s = s.normalized()
        val u = s.cross(f).normalized()

        return floatArrayOf(
            // Column 0
            s.x, u.x, -f.x, 0f,
            // Column 1
            s.y, u.y, -f.y, 0f,
            // Column 2
            s.z, u.z, -f.z, 0f,
            // Column 3
            -s.dot(eye), -u.dot(eye), f.dot(eye), 1f
        )
    }

    /**
     * Frame-rate-independent exponential smoothing factor: `1 - exp(-stiffness * dtSec)`.
     */
    fun dampFactor(stiffness: Float, dtSec: Float): Float {
        if (stiffness <= 0f || dtSec <= 0f) return 0f
        return (1.0 - exp((-stiffness * dtSec).toDouble())).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Cubic Hermite smoothstep on `[0, 1]`: `3t^2 - 2t^3`.
     */
    fun smoothStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /**
     * Computes the 3x3 column-major normal matrix (inverse-transpose of upper-left 3x3 of [model]).
     * Falls back to identity if the upper-left 3x3 is singular.
     */
    fun normalMatrix3(model: FloatArray): FloatArray {
        val a00 = model[0]; val a01 = model[4]; val a02 = model[8]
        val a10 = model[1]; val a11 = model[5]; val a12 = model[9]
        val a20 = model[2]; val a21 = model[6]; val a22 = model[10]

        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20

        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)

        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10

        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-8f || !det.isFinite()) {
            return floatArrayOf(
                1f, 0f, 0f,
                0f, 1f, 0f,
                0f, 0f, 1f
            )
        }
        val invDet = 1f / det
        // Inverse-transpose in column-major layout has cofactor rows as columns:
        return floatArrayOf(
            c00 * invDet, c10 * invDet, c20 * invDet,
            c01 * invDet, c11 * invDet, c21 * invDet,
            c02 * invDet, c12 * invDet, c22 * invDet
        )
    }
}
