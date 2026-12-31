package com.clockmate.app.render3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class Math3DTest {

    private fun assertVec3Equals(expected: Vec3, actual: Vec3, eps: Float = 1e-4f) {
        assertEquals("x mismatch: expected=$expected actual=$actual", expected.x, actual.x, eps)
        assertEquals("y mismatch: expected=$expected actual=$actual", expected.y, actual.y, eps)
        assertEquals("z mismatch: expected=$expected actual=$actual", expected.z, actual.z, eps)
    }

    @Test
    fun vec3_operationsAndConstants() {
        val a = Vec3(1f, 2f, 3f)
        val b = Vec3(4f, -1f, 2f)

        assertVec3Equals(Vec3(5f, 1f, 5f), a + b)
        assertVec3Equals(Vec3(-3f, 3f, 1f), a - b)
        assertVec3Equals(Vec3(2f, 4f, 6f), a * 2f)
        assertVec3Equals(Vec3(0.5f, 1f, 1.5f), a / 2f)
        assertVec3Equals(Vec3.ZERO, a / 0f)
        assertVec3Equals(Vec3(-1f, -2f, -3f), -a)

        assertEquals(8f, a.dot(b), 1e-5f)
        assertVec3Equals(Vec3(0f, 0f, 1f), Vec3.RIGHT.cross(Vec3.UP))
        assertVec3Equals(Vec3(0f, 0f, -1f), Vec3.FORWARD)
        assertEquals(5f, Vec3(3f, 4f, 0f).length(), 1e-5f)
        assertVec3Equals(Vec3(0.6f, 0.8f, 0f), Vec3(3f, 4f, 0f).normalized())
        assertVec3Equals(Vec3.ZERO, Vec3.ZERO.normalized())
        assertVec3Equals(Vec3(2.5f, 0.5f, 2.5f), a.lerp(b, 0.5f))
    }

    @Test
    fun color3_fromHexLerpAndScaled() {
        val quartzBrown = Color3.fromHex(0x5E4A3D)
        assertEquals(0x5E / 255f, quartzBrown.r, 1e-5f)
        assertEquals(0x4A / 255f, quartzBrown.g, 1e-5f)
        assertEquals(0x3D / 255f, quartzBrown.b, 1e-5f)

        val mid = Color3.BLACK.lerp(Color3.WHITE, 0.25f)
        assertEquals(0.25f, mid.r, 1e-5f)
        assertEquals(0.25f, mid.g, 1e-5f)
        assertEquals(0.25f, mid.b, 1e-5f)

        val bright = mid.scaled(2f)
        assertEquals(0.5f, bright.r, 1e-5f)
        assertEquals(0.5f, bright.g, 1e-5f)
        assertEquals(0.5f, bright.b, 1e-5f)
    }

    @Test
    fun quat_axisAngleEulerAndToMat4() {
        val rotY90 = Quat.fromAxisAngle(Vec3.UP, 90f)
        val matY90 = rotY90.toMat4()
        assertVec3Equals(Vec3(0f, 0f, -1f), Mat4Util.transformPoint(matY90, Vec3(1f, 0f, 0f)))
        assertVec3Equals(Vec3(1f, 0f, 0f), Mat4Util.transformPoint(matY90, Vec3(0f, 0f, 1f)))

        val rotX90 = Quat.fromAxisAngle(Vec3.RIGHT, 90f)
        assertVec3Equals(Vec3(0f, 0f, 1f), Mat4Util.transformPoint(rotX90.toMat4(), Vec3(0f, 1f, 0f)))

        val rotZ90 = Quat.fromAxisAngle(Vec3(0f, 0f, 1f), 90f)
        assertVec3Equals(Vec3(0f, 1f, 0f), Mat4Util.transformPoint(rotZ90.toMat4(), Vec3(1f, 0f, 0f)))

        // Euler intrinsic YXZ matches qYaw * qPitch * qRoll
        val euler = Quat.fromEuler(pitchDeg = 30f, yawDeg = 45f, rollDeg = -20f)
        val composed = Quat.fromAxisAngle(Vec3.UP, 45f) *
            Quat.fromAxisAngle(Vec3.RIGHT, 30f) *
            Quat.fromAxisAngle(Vec3(0f, 0f, 1f), -20f)
        val testV = Vec3(0.4f, -0.7f, 1.2f)
        assertVec3Equals(composed.rotateVec(testV), euler.rotateVec(testV), 1e-4f)
    }

    @Test
    fun quat_slerpShortestPathIdentityAndSmallAngles() {
        // Identity slerp -> zero NaN, stays identity
        val idMid = Quat.slerp(Quat.IDENTITY, Quat.IDENTITY, 0.5f)
        assertTrue(idMid.x.isFinite() && idMid.y.isFinite() && idMid.z.isFinite() && idMid.w.isFinite())
        assertEquals(1f, abs(idMid.w), 1e-5f)

        // Small-angle linear fallback -> zero NaN
        val tiny = Quat.fromAxisAngle(Vec3.UP, 0.05f)
        val tinyMid = Quat.slerp(Quat.IDENTITY, tiny, 0.5f)
        assertTrue(tinyMid.x.isFinite() && tinyMid.y.isFinite() && tinyMid.z.isFinite() && tinyMid.w.isFinite())
        val tinyNorm = sqrt(tinyMid.x * tinyMid.x + tinyMid.y * tinyMid.y + tinyMid.z * tinyMid.z + tinyMid.w * tinyMid.w)
        assertEquals(1f, tinyNorm, 1e-5f)

        // Opposite hemisphere shortest-path test:
        // Rotate 40 deg around Y, then negate quaternion (same orientation, dot < 0).
        // Slerp at t=0.5 MUST produce +20 deg rotation, NOT -160 deg!
        val q0 = Quat.IDENTITY
        val q40 = Quat.fromAxisAngle(Vec3.UP, 40f)
        val q40Negated = Quat(-q40.x, -q40.y, -q40.z, -q40.w)
        val mid = Quat.slerp(q0, q40Negated, 0.5f)
        val expected20 = Quat.fromAxisAngle(Vec3.UP, 20f)
        assertVec3Equals(expected20.rotateVec(Vec3.RIGHT), mid.rotateVec(Vec3.RIGHT), 1e-4f)

        // Opposite exact identity: q vs -q stays identity
        val negId = Quat(0f, 0f, 0f, -1f)
        val sameMid = Quat.slerp(Quat.IDENTITY, negId, 0.5f)
        assertVec3Equals(Vec3.RIGHT, sameMid.rotateVec(Vec3.RIGHT), 1e-4f)
    }

    @Test
    fun mat4Util_trsMultiplyLookAtPerspectiveOrthoAndHelpers() {
        val id = Mat4Util.identity()
        val trs = Mat4Util.trs(
            pos = Vec3(2f, 3f, -4f),
            rot = Quat.fromAxisAngle(Vec3.UP, 90f),
            scale = Vec3(2f, 1f, 3f)
        )
        // Multiply by identity leaves matrix unchanged
        val mulId = Mat4Util.multiply(id, trs)
        for (i in 0 until 16) {
            assertEquals(trs[i], mulId[i], 1e-5f)
        }

        // Point (1, 1, 0) -> scale -> (2, 1, 0) -> rotY(+90) -> (0, 1, -2) -> translate -> (2, 4, -6)
        assertVec3Equals(Vec3(2f, 4f, -6f), Mat4Util.transformPoint(trs, Vec3(1f, 1f, 0f)))

        // LookAt: eye at (0, 2, 5) looking at (0, 2, 0) -> eye maps to origin, target maps to (0, 0, -5)
        val view = Mat4Util.lookAt(eye = Vec3(0f, 2f, 5f), target = Vec3(0f, 2f, 0f), up = Vec3.UP)
        assertVec3Equals(Vec3.ZERO, Mat4Util.transformPoint(view, Vec3(0f, 2f, 5f)))
        assertVec3Equals(Vec3(0f, 0f, -5f), Mat4Util.transformPoint(view, Vec3(0f, 2f, 0f)))

        // LookAt degenerate parallel up -> must stay finite without NaN
        val topDown = Mat4Util.lookAt(eye = Vec3(0f, 10f, 0f), target = Vec3.ZERO, up = Vec3.UP)
        assertTrue(topDown.all { it.isFinite() })

        // Perspective: near plane maps to z = -1, far plane maps to z = +1
        val proj = Mat4Util.perspective(fovYDeg = 60f, aspect = 16f / 9f, near = 1f, far = 101f)
        assertEquals(-1f, Mat4Util.transformPoint(proj, Vec3(0f, 0f, -1f)).z, 1e-4f)
        assertEquals(1f, Mat4Util.transformPoint(proj, Vec3(0f, 0f, -101f)).z, 1e-4f)

        // Ortho: center maps to origin, bounds map to +-1
        val ortho = Mat4Util.ortho(-2f, 2f, -1f, 1f, 0.5f, 10.5f)
        assertVec3Equals(Vec3(0f, 0f, -1f), Mat4Util.transformPoint(ortho, Vec3(0f, 0f, -0.5f)))
        assertVec3Equals(Vec3(1f, 1f, 1f), Mat4Util.transformPoint(ortho, Vec3(2f, 1f, -10.5f)))

        // dampFactor frame-rate independence: (1 - d(k, dt))^2 == 1 - d(k, 2*dt)
        val d1 = Mat4Util.dampFactor(6f, 0.016f)
        val d2 = Mat4Util.dampFactor(6f, 0.032f)
        assertEquals(1f - d2, (1f - d1) * (1f - d1), 1e-5f)
        assertEquals(0f, Mat4Util.dampFactor(6f, 0f), 1e-6f)

        // smoothStep invariants
        assertEquals(0f, Mat4Util.smoothStep(-0.5f), 1e-6f)
        assertEquals(0f, Mat4Util.smoothStep(0f), 1e-6f)
        assertEquals(0.5f, Mat4Util.smoothStep(0.5f), 1e-6f)
        assertEquals(1f, Mat4Util.smoothStep(1f), 1e-6f)
        assertEquals(1f, Mat4Util.smoothStep(1.5f), 1e-6f)

        // normalMatrix3 handles non-uniform scale cleanly
        val nMat = Mat4Util.normalMatrix3(Mat4Util.scale(2f, 4f, 0.5f))
        assertEquals(0.5f, nMat[0], 1e-5f)
        assertEquals(0.25f, nMat[4], 1e-5f)
        assertEquals(2f, nMat[8], 1e-5f)
    }

    @Test
    fun meshPrimitives_allMeshesSatisfyGeometryInvariants() {
        val meshes = mapOf(
            "beveledBox" to MeshPrimitives.beveledBox(1f, 1f, 1f, 0.06f),
            "box" to MeshPrimitives.box(1.2f, 0.8f, 0.5f),
            "sphere" to MeshPrimitives.sphere(0.5f, 14, 20),
            "capsule" to MeshPrimitives.capsule(0.3f, 0.8f, 8, 16),
            "cylinder" to MeshPrimitives.cylinder(0.4f, 0.5f, 1.2f, 18),
            "cone" to MeshPrimitives.cylinder(0f, 0.5f, 1f, 16),
            "torus" to MeshPrimitives.torus(0.5f, 0.16f, 22, 12),
            "extrudedHexBar" to MeshPrimitives.extrudedHexBar(1f, 0.22f, 0.14f),
            "sculptedDuvet" to MeshPrimitives.sculptedDuvet(1.6f, 2.0f, 0.18f, 14, 14),
            "plane" to MeshPrimitives.plane(2f, 2f),
            "quadXY" to MeshPrimitives.quadXY(1.5f, 1f)
        )

        for ((name, mesh) in meshes) {
            assertTrue("$name vertices must be non-empty", mesh.vertices.isNotEmpty())
            assertTrue("$name indices must be non-empty", mesh.indices.isNotEmpty())
            assertEquals("$name vertices must be multiple of 8 floats", 0, mesh.vertices.size % 8)
            assertEquals("$name indices must be multiple of 3", 0, mesh.indices.size % 3)

            // All vertex floats must be finite (zero NaN / Infinity)
            for (i in mesh.vertices.indices) {
                assertTrue("$name vertex float[$i] not finite", mesh.vertices[i].isFinite())
            }

            val vCount = mesh.vertexCount
            assertTrue("$name vertexCount must fit in positive Short", vCount in 3..Short.MAX_VALUE)

            // Every vertex normal must be unit-length
            for (v in 0 until vCount) {
                val base = v * 8
                val nx = mesh.vertices[base + 3]
                val ny = mesh.vertices[base + 4]
                val nz = mesh.vertices[base + 5]
                val nLen = sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
                assertEquals("$name vertex[$v] normal must be unit length", 1f, nLen, 1e-3f)
            }

            // Every index must be valid and non-degenerate triangles must wind outward
            for (t in 0 until mesh.indices.size step 3) {
                val i0 = mesh.indices[t].toInt()
                val i1 = mesh.indices[t + 1].toInt()
                val i2 = mesh.indices[t + 2].toInt()
                assertTrue("$name index i0=$i0 out of range 0..<$vCount", i0 in 0 until vCount)
                assertTrue("$name index i1=$i1 out of range 0..<$vCount", i1 in 0 until vCount)
                assertTrue("$name index i2=$i2 out of range 0..<$vCount", i2 in 0 until vCount)

                val p0 = Vec3(mesh.vertices[i0 * 8], mesh.vertices[i0 * 8 + 1], mesh.vertices[i0 * 8 + 2])
                val p1 = Vec3(mesh.vertices[i1 * 8], mesh.vertices[i1 * 8 + 1], mesh.vertices[i1 * 8 + 2])
                val p2 = Vec3(mesh.vertices[i2 * 8], mesh.vertices[i2 * 8 + 1], mesh.vertices[i2 * 8 + 2])
                val geoN = (p1 - p0).cross(p2 - p0)
                if (geoN.lengthSquared() > 1e-10f) {
                    val n0 = Vec3(mesh.vertices[i0 * 8 + 3], mesh.vertices[i0 * 8 + 4], mesh.vertices[i0 * 8 + 5])
                    val n1 = Vec3(mesh.vertices[i1 * 8 + 3], mesh.vertices[i1 * 8 + 4], mesh.vertices[i1 * 8 + 5])
                    val n2 = Vec3(mesh.vertices[i2 * 8 + 3], mesh.vertices[i2 * 8 + 4], mesh.vertices[i2 * 8 + 5])
                    val avgN = (n0 + n1 + n2).normalized()
                    assertTrue(
                        "$name triangle $t has inverted winding (dot=${geoN.normalized().dot(avgN)})",
                        geoN.normalized().dot(avgN) > 0f
                    )
                }
            }
        }
    }
}
