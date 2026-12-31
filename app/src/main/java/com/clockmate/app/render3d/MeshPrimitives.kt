package com.clockmate.app.render3d

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved triangle mesh geometry in ClockMate's standard 8-float vertex layout:
 * `[px, py, pz, nx, ny, nz, u, v]` (stride = 32 bytes).
 */
data class MeshData(
    val vertices: FloatArray,
    val indices: ShortArray
) {
    val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
    val indexCount: Int get() = indices.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MeshData) return false
        return vertices.contentEquals(other.vertices) && indices.contentEquals(other.indices)
    }

    override fun hashCode(): Int {
        var result = vertices.contentHashCode()
        result = 31 * result + indices.contentHashCode()
        return result
    }

    companion object {
        const val FLOATS_PER_VERTEX = 8
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
        const val POS_OFFSET_BYTES = 0
        const val NORM_OFFSET_BYTES = 3 * 4
        const val UV_OFFSET_BYTES = 6 * 4
    }
}

/**
 * GPU-backed VBO + IBO wrapper for [MeshData] targeting OpenGL ES 2.0.
 */
class GpuMesh(val data: MeshData) {
    private var vboId: Int = 0
    private var iboId: Int = 0
    private var uploaded: Boolean = false

    val indexCount: Int = data.indices.size

    /**
     * Uploads vertex and index buffers to GLES20. Safe to call repeatedly on the GL thread;
     * subsequent calls are no-ops until [release] is invoked.
     */
    fun upload() {
        if (uploaded && vboId != 0 && iboId != 0) return
        if (data.vertices.isEmpty() || data.indices.isEmpty()) return

        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        vboId = ids[0]
        iboId = ids[1]

        val vBuf = ByteBuffer
            .allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data.vertices)
                position(0)
            }

        val iBuf = ByteBuffer
            .allocateDirect(data.indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(data.indices)
                position(0)
            }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            data.vertices.size * 4,
            vBuf,
            GLES20.GL_STATIC_DRAW
        )

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            data.indices.size * 2,
            iBuf,
            GLES20.GL_STATIC_DRAW
        )

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        uploaded = true
    }

    /**
     * Binds VBO/IBO, configures attribute pointers, issues `glDrawElements`, and unbinds cleanly.
     */
    fun draw(posLoc: Int, normLoc: Int, uvLoc: Int) {
        if (!uploaded) upload()
        if (vboId == 0 || iboId == 0 || indexCount <= 0) return

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)

        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(
                posLoc,
                3,
                GLES20.GL_FLOAT,
                false,
                MeshData.STRIDE_BYTES,
                MeshData.POS_OFFSET_BYTES
            )
        }
        if (normLoc >= 0) {
            GLES20.glEnableVertexAttribArray(normLoc)
            GLES20.glVertexAttribPointer(
                normLoc,
                3,
                GLES20.GL_FLOAT,
                false,
                MeshData.STRIDE_BYTES,
                MeshData.NORM_OFFSET_BYTES
            )
        }
        if (uvLoc >= 0) {
            GLES20.glEnableVertexAttribArray(uvLoc)
            GLES20.glVertexAttribPointer(
                uvLoc,
                2,
                GLES20.GL_FLOAT,
                false,
                MeshData.STRIDE_BYTES,
                MeshData.UV_OFFSET_BYTES
            )
        }

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        if (posLoc >= 0) GLES20.glDisableVertexAttribArray(posLoc)
        if (normLoc >= 0) GLES20.glDisableVertexAttribArray(normLoc)
        if (uvLoc >= 0) GLES20.glDisableVertexAttribArray(uvLoc)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    /**
     * Releases GPU buffers. Safe to call multiple times.
     */
    fun release() {
        if (vboId != 0 || iboId != 0) {
            val ids = intArrayOf(vboId, iboId)
            GLES20.glDeleteBuffers(2, ids, 0)
        }
        vboId = 0
        iboId = 0
        uploaded = false
    }
}

/**
 * Procedural 3D primitive mesh generators for ClockMate v3.0.0.
 * All meshes use right-handed CCW outward winding and unit-length vertex normals.
 */
object MeshPrimitives {

    private class MeshBuilder(initialVerts: Int = 64, initialIndices: Int = 128) {
        private var verts = FloatArray(initialVerts * 8)
        private var vLen = 0
        private var inds = ShortArray(initialIndices)
        private var iLen = 0

        val vertexCount: Int get() = vLen / 8

        fun addVertex(p: Vec3, n: Vec3, u: Float, v: Float): Int {
            val nn = n.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.UP else it }
            if (vLen + 8 > verts.size) {
                verts = verts.copyOf(max(verts.size * 2, vLen + 64))
            }
            val idx = vLen / 8
            verts[vLen++] = p.x
            verts[vLen++] = p.y
            verts[vLen++] = p.z
            verts[vLen++] = nn.x
            verts[vLen++] = nn.y
            verts[vLen++] = nn.z
            verts[vLen++] = u
            verts[vLen++] = v
            return idx
        }

        fun addIndex(i: Int) {
            if (iLen + 1 > inds.size) {
                inds = inds.copyOf(max(inds.size * 2, iLen + 64))
            }
            inds[iLen++] = i.toShort()
        }

        fun addTriIndices(a: Int, b: Int, c: Int) {
            addIndex(a)
            addIndex(b)
            addIndex(c)
        }

        /**
         * Adds a flat-shaded triangle, automatically orienting CCW winding to align with [desiredNormal].
         */
        fun addFlatTri(
            p0: Vec3,
            p1: Vec3,
            p2: Vec3,
            desiredNormal: Vec3,
            uv0: Pair<Float, Float> = 0f to 0f,
            uv1: Pair<Float, Float> = 1f to 0f,
            uv2: Pair<Float, Float> = 0.5f to 1f
        ) {
            val n = desiredNormal.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.UP else it }
            val geoN = (p1 - p0).cross(p2 - p0)
            if (geoN.dot(n) >= 0f) {
                val i0 = addVertex(p0, n, uv0.first, uv0.second)
                val i1 = addVertex(p1, n, uv1.first, uv1.second)
                val i2 = addVertex(p2, n, uv2.first, uv2.second)
                addTriIndices(i0, i1, i2)
            } else {
                val i0 = addVertex(p0, n, uv0.first, uv0.second)
                val i1 = addVertex(p2, n, uv2.first, uv2.second)
                val i2 = addVertex(p1, n, uv1.first, uv1.second)
                addTriIndices(i0, i1, i2)
            }
        }

        /**
         * Adds a flat-shaded quad `(p0, p1, p2, p3)` in perimeter order,
         * automatically orienting CCW winding to align with [desiredNormal].
         */
        fun addFlatQuad(
            p0: Vec3,
            p1: Vec3,
            p2: Vec3,
            p3: Vec3,
            desiredNormal: Vec3,
            u0: Float = 0f,
            v0: Float = 0f,
            u1: Float = 1f,
            v1: Float = 1f
        ) {
            val n = desiredNormal.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.UP else it }
            val geoN = (p1 - p0).cross(p2 - p0)
            if (geoN.dot(n) >= 0f) {
                val i0 = addVertex(p0, n, u0, v0)
                val i1 = addVertex(p1, n, u1, v0)
                val i2 = addVertex(p2, n, u1, v1)
                val i3 = addVertex(p3, n, u0, v1)
                addTriIndices(i0, i1, i2)
                addTriIndices(i0, i2, i3)
            } else {
                val i0 = addVertex(p0, n, u0, v0)
                val i1 = addVertex(p3, n, u0, v1)
                val i2 = addVertex(p2, n, u1, v1)
                val i3 = addVertex(p1, n, u1, v0)
                addTriIndices(i0, i1, i2)
                addTriIndices(i0, i2, i3)
            }
        }

        fun build(): MeshData = MeshData(
            vertices = verts.copyOf(vLen),
            indices = inds.copyOf(iLen)
        )
    }

    /**
     * Chamfered architectural box catching warm studio specular rim highlights along all 12 edges
     * and 8 corners. Watertight with exact outward normals.
     */
    fun beveledBox(
        w: Float = 1f,
        h: Float = 1f,
        d: Float = 1f,
        bevel: Float = 0.06f
    ): MeshData {
        val hx = max(w, 1e-4f) * 0.5f
        val hy = max(h, 1e-4f) * 0.5f
        val hz = max(d, 1e-4f) * 0.5f
        val maxBevel = minOf(hx, hy, hz) * 0.9f
        val b = bevel.coerceIn(1e-4f, maxBevel)
        val ix = hx - b
        val iy = hy - b
        val iz = hz - b

        val mb = MeshBuilder(96, 132)

        // 6 flat inner faces
        // +Z
        mb.addFlatQuad(
            Vec3(-ix, -iy, hz), Vec3(ix, -iy, hz), Vec3(ix, iy, hz), Vec3(-ix, iy, hz),
            Vec3(0f, 0f, 1f)
        )
        // -Z
        mb.addFlatQuad(
            Vec3(ix, -iy, -hz), Vec3(-ix, -iy, -hz), Vec3(-ix, iy, -hz), Vec3(ix, iy, -hz),
            Vec3(0f, 0f, -1f)
        )
        // +X
        mb.addFlatQuad(
            Vec3(hx, -iy, iz), Vec3(hx, -iy, -iz), Vec3(hx, iy, -iz), Vec3(hx, iy, iz),
            Vec3(1f, 0f, 0f)
        )
        // -X
        mb.addFlatQuad(
            Vec3(-hx, -iy, -iz), Vec3(-hx, -iy, iz), Vec3(-hx, iy, iz), Vec3(-hx, iy, -iz),
            Vec3(-1f, 0f, 0f)
        )
        // +Y
        mb.addFlatQuad(
            Vec3(-ix, hy, iz), Vec3(ix, hy, iz), Vec3(ix, hy, -iz), Vec3(-ix, hy, -iz),
            Vec3(0f, 1f, 0f)
        )
        // -Y
        mb.addFlatQuad(
            Vec3(-ix, -hy, -iz), Vec3(ix, -hy, -iz), Vec3(ix, -hy, iz), Vec3(-ix, -hy, iz),
            Vec3(0f, -1f, 0f)
        )

        val signs = floatArrayOf(-1f, 1f)

        // 4 chamfer edge strips parallel to X
        for (sy in signs) {
            for (sz in signs) {
                val n = Vec3(0f, sy, sz).normalized()
                mb.addFlatQuad(
                    Vec3(-ix, sy * hy, sz * iz),
                    Vec3(ix, sy * hy, sz * iz),
                    Vec3(ix, sy * iy, sz * hz),
                    Vec3(-ix, sy * iy, sz * hz),
                    n
                )
            }
        }

        // 4 chamfer edge strips parallel to Y
        for (sx in signs) {
            for (sz in signs) {
                val n = Vec3(sx, 0f, sz).normalized()
                mb.addFlatQuad(
                    Vec3(sx * hx, -iy, sz * iz),
                    Vec3(sx * hx, iy, sz * iz),
                    Vec3(sx * ix, iy, sz * hz),
                    Vec3(sx * ix, -iy, sz * hz),
                    n
                )
            }
        }

        // 4 chamfer edge strips parallel to Z
        for (sx in signs) {
            for (sy in signs) {
                val n = Vec3(sx, sy, 0f).normalized()
                mb.addFlatQuad(
                    Vec3(sx * hx, sy * iy, -iz),
                    Vec3(sx * hx, sy * iy, iz),
                    Vec3(sx * ix, sy * hy, iz),
                    Vec3(sx * ix, sy * hy, -iz),
                    n
                )
            }
        }

        // 8 chamfer corner triangles
        for (sx in signs) {
            for (sy in signs) {
                for (sz in signs) {
                    val pX = Vec3(sx * hx, sy * iy, sz * iz)
                    val pY = Vec3(sx * ix, sy * hy, sz * iz)
                    val pZ = Vec3(sx * ix, sy * iy, sz * hz)
                    val n = Vec3(sx, sy, sz).normalized()
                    mb.addFlatTri(pX, pY, pZ, n)
                }
            }
        }

        return mb.build()
    }

    /**
     * Standard axis-aligned rectangular box centered at the origin.
     */
    fun box(w: Float = 1f, h: Float = 1f, d: Float = 1f): MeshData {
        val hx = max(w, 1e-4f) * 0.5f
        val hy = max(h, 1e-4f) * 0.5f
        val hz = max(d, 1e-4f) * 0.5f
        val mb = MeshBuilder(24, 36)

        // +Z
        mb.addFlatQuad(
            Vec3(-hx, -hy, hz), Vec3(hx, -hy, hz), Vec3(hx, hy, hz), Vec3(-hx, hy, hz),
            Vec3(0f, 0f, 1f)
        )
        // -Z
        mb.addFlatQuad(
            Vec3(hx, -hy, -hz), Vec3(-hx, -hy, -hz), Vec3(-hx, hy, -hz), Vec3(hx, hy, -hz),
            Vec3(0f, 0f, -1f)
        )
        // +X
        mb.addFlatQuad(
            Vec3(hx, -hy, hz), Vec3(hx, -hy, -hz), Vec3(hx, hy, -hz), Vec3(hx, hy, hz),
            Vec3(1f, 0f, 0f)
        )
        // -X
        mb.addFlatQuad(
            Vec3(-hx, -hy, -hz), Vec3(-hx, -hy, hz), Vec3(-hx, hy, hz), Vec3(-hx, hy, -hz),
            Vec3(-1f, 0f, 0f)
        )
        // +Y
        mb.addFlatQuad(
            Vec3(-hx, hy, hz), Vec3(hx, hy, hz), Vec3(hx, hy, -hz), Vec3(-hx, hy, -hz),
            Vec3(0f, 1f, 0f)
        )
        // -Y
        mb.addFlatQuad(
            Vec3(-hx, -hy, -hz), Vec3(hx, -hy, -hz), Vec3(hx, -hy, hz), Vec3(-hx, -hy, hz),
            Vec3(0f, -1f, 0f)
        )

        return mb.build()
    }

    /**
     * UV sphere centered at the origin with poles along the Y axis.
     */
    fun sphere(radius: Float = 0.5f, rings: Int = 14, sectors: Int = 20): MeshData {
        val r = max(radius, 1e-4f)
        val safeRings = max(rings, 3)
        val safeSectors = max(sectors, 6)
        val mb = MeshBuilder((safeRings + 1) * (safeSectors + 1), safeRings * safeSectors * 6)

        for (ring in 0..safeRings) {
            val v = ring.toFloat() / safeRings.toFloat()
            val phi = v * PI
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()

            for (sec in 0..safeSectors) {
                val u = sec.toFloat() / safeSectors.toFloat()
                val theta = u * 2.0 * PI
                val cosTheta = cos(theta).toFloat()
                val sinTheta = sin(theta).toFloat()

                val nx = sinPhi * cosTheta
                val ny = cosPhi
                val nz = sinPhi * sinTheta
                mb.addVertex(Vec3(nx * r, ny * r, nz * r), Vec3(nx, ny, nz), u, v)
            }
        }

        val stride = safeSectors + 1
        for (ring in 0 until safeRings) {
            for (sec in 0 until safeSectors) {
                val a = ring * stride + sec
                val b = a + 1
                val c = (ring + 1) * stride + sec
                val d = c + 1
                // Outward CCW winding when theta increases +X -> +Z and phi increases +Y -> -Y
                if (ring > 0) {
                    mb.addTriIndices(a, b, d)
                }
                if (ring < safeRings - 1) {
                    mb.addTriIndices(a, d, c)
                }
            }
        }

        return mb.build()
    }

    /**
     * Smooth Y-axis-aligned capsule centered at the origin. Total height is `cylinderHeight + 2 * radius`.
     */
    fun capsule(
        radius: Float = 0.5f,
        cylinderHeight: Float = 1f,
        rings: Int = 8,
        sectors: Int = 16
    ): MeshData {
        val r = max(radius, 1e-4f)
        val halfH = max(cylinderHeight, 0f) * 0.5f
        val safeRings = max(rings, 2)
        val safeSectors = max(sectors, 6)
        val totalRows = safeRings * 2 + 2
        val totalHeight = halfH * 2f + r * 2f

        val mb = MeshBuilder(totalRows * (safeSectors + 1), (totalRows - 1) * safeSectors * 6)

        // Top hemisphere (rows 0..safeRings): phi from 0 (+Y) to PI/2 (equator at +halfH)
        for (ring in 0..safeRings) {
            val phi = (ring.toDouble() / safeRings.toDouble()) * (PI * 0.5)
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()
            val y = halfH + r * cosPhi
            val v = (halfH + r - y) / totalHeight

            for (sec in 0..safeSectors) {
                val u = sec.toFloat() / safeSectors.toFloat()
                val theta = u * 2.0 * PI
                val nx = sinPhi * cos(theta).toFloat()
                val ny = cosPhi
                val nz = sinPhi * sin(theta).toFloat()
                mb.addVertex(Vec3(nx * r, y, nz * r), Vec3(nx, ny, nz), u, v)
            }
        }

        // Bottom hemisphere (rows safeRings+1..2*safeRings+1): phi from PI/2 (-halfH) to PI (-Y)
        for (ring in 0..safeRings) {
            val phi = (PI * 0.5) + (ring.toDouble() / safeRings.toDouble()) * (PI * 0.5)
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()
            val y = -halfH + r * cosPhi
            val v = (halfH + r - y) / totalHeight

            for (sec in 0..safeSectors) {
                val u = sec.toFloat() / safeSectors.toFloat()
                val theta = u * 2.0 * PI
                val nx = sinPhi * cos(theta).toFloat()
                val ny = cosPhi
                val nz = sinPhi * sin(theta).toFloat()
                mb.addVertex(Vec3(nx * r, y, nz * r), Vec3(nx, ny, nz), u, v)
            }
        }

        val stride = safeSectors + 1
        val lastRow = totalRows - 1
        for (row in 0 until lastRow) {
            for (sec in 0 until safeSectors) {
                val a = row * stride + sec
                val b = a + 1
                val c = (row + 1) * stride + sec
                val d = c + 1
                if (row > 0) {
                    mb.addTriIndices(a, b, d)
                }
                if (row < lastRow - 1) {
                    mb.addTriIndices(a, d, c)
                }
            }
        }

        return mb.build()
    }

    /**
     * Capped Y-axis-aligned cylinder or frustum/cone centered at the origin.
     */
    fun cylinder(
        radiusTop: Float = 0.5f,
        radiusBottom: Float = 0.5f,
        height: Float = 1f,
        sectors: Int = 18
    ): MeshData {
        val rTop = max(radiusTop, 0f)
        val rBot = max(radiusBottom, 0f)
        val h = max(height, 1e-4f)
        val halfH = h * 0.5f
        val safeSectors = max(sectors, 6)

        val mb = MeshBuilder((safeSectors + 1) * 4 + 2, safeSectors * 12)

        // Side slope normal components
        val dr = rBot - rTop
        val slopeLen = sqrt((h * h + dr * dr).toDouble()).toFloat().coerceAtLeast(1e-6f)
        val radialN = h / slopeLen
        val upN = dr / slopeLen

        val sideStart = mb.vertexCount
        for (sec in 0..safeSectors) {
            val u = sec.toFloat() / safeSectors.toFloat()
            val theta = u * 2.0 * PI
            val c = cos(theta).toFloat()
            val s = sin(theta).toFloat()
            val normal = Vec3(c * radialN, upN, s * radialN).normalized()

            mb.addVertex(Vec3(c * rTop, halfH, s * rTop), normal, u, 0f)
            mb.addVertex(Vec3(c * rBot, -halfH, s * rBot), normal, u, 1f)
        }

        for (sec in 0 until safeSectors) {
            val topA = sideStart + sec * 2
            val botA = topA + 1
            val topB = topA + 2
            val botB = topA + 3
            // Outward CCW winding matching sphere/capsule convention
            if (rTop > 1e-5f) {
                mb.addTriIndices(topA, topB, botB)
            }
            if (rBot > 1e-5f) {
                mb.addTriIndices(topA, botB, botA)
            }
        }

        // Top cap (+Y)
        if (rTop > 1e-5f) {
            val centerIdx = mb.addVertex(Vec3(0f, halfH, 0f), Vec3(0f, 1f, 0f), 0.5f, 0.5f)
            val rimStart = mb.vertexCount
            for (sec in 0..safeSectors) {
                val theta = (sec.toDouble() / safeSectors.toDouble()) * 2.0 * PI
                val c = cos(theta).toFloat()
                val s = sin(theta).toFloat()
                mb.addVertex(
                    Vec3(c * rTop, halfH, s * rTop),
                    Vec3(0f, 1f, 0f),
                    0.5f + 0.5f * c,
                    0.5f + 0.5f * s
                )
            }
            for (sec in 0 until safeSectors) {
                // Viewed from +Y: theta goes +X -> +Z which is clockwise from +Y, so reverse to CCW
                mb.addTriIndices(centerIdx, rimStart + sec + 1, rimStart + sec)
            }
        }

        // Bottom cap (-Y)
        if (rBot > 1e-5f) {
            val centerIdx = mb.addVertex(Vec3(0f, -halfH, 0f), Vec3(0f, -1f, 0f), 0.5f, 0.5f)
            val rimStart = mb.vertexCount
            for (sec in 0..safeSectors) {
                val theta = (sec.toDouble() / safeSectors.toDouble()) * 2.0 * PI
                val c = cos(theta).toFloat()
                val s = sin(theta).toFloat()
                mb.addVertex(
                    Vec3(c * rBot, -halfH, s * rBot),
                    Vec3(0f, -1f, 0f),
                    0.5f + 0.5f * c,
                    0.5f + 0.5f * s
                )
            }
            for (sec in 0 until safeSectors) {
                // Viewed from -Y: theta +X -> +Z is CCW
                mb.addTriIndices(centerIdx, rimStart + sec, rimStart + sec + 1)
            }
        }

        return mb.build()
    }

    /**
     * Torus revolving around the Z axis (wheel lies in the XY plane, axle along Z).
     * Ideal for Honda ADV 160 wheels and tires.
     */
    fun torus(
        majorRadius: Float = 0.5f,
        minorRadius: Float = 0.16f,
        majorSegs: Int = 22,
        minorSegs: Int = 12
    ): MeshData {
        val rMaj = max(majorRadius, 1e-4f)
        val rMin = max(minorRadius, 1e-4f)
        val segU = max(majorSegs, 6)
        val segV = max(minorSegs, 6)

        val mb = MeshBuilder((segU + 1) * (segV + 1), segU * segV * 6)

        for (i in 0..segU) {
            val uFrac = i.toFloat() / segU.toFloat()
            val u = uFrac * 2.0 * PI
            val cosU = cos(u).toFloat()
            val sinU = sin(u).toFloat()

            for (j in 0..segV) {
                val vFrac = j.toFloat() / segV.toFloat()
                val v = vFrac * 2.0 * PI
                val cosV = cos(v).toFloat()
                val sinV = sin(v).toFloat()

                val ringR = rMaj + rMin * cosV
                val px = ringR * cosU
                val py = ringR * sinU
                val pz = rMin * sinV

                val nx = cosV * cosU
                val ny = cosV * sinU
                val nz = sinV

                mb.addVertex(Vec3(px, py, pz), Vec3(nx, ny, nz), uFrac, vFrac)
            }
        }

        val stride = segV + 1
        for (i in 0 until segU) {
            for (j in 0 until segV) {
                val a = i * stride + j
                val b = a + 1
                val c = (i + 1) * stride + j
                val d = c + 1
                // dP/du x dP/dv is outward: (c - a) x (d - a)
                mb.addTriIndices(a, c, d)
                mb.addTriIndices(a, d, b)
            }
        }

        return mb.build()
    }

    /**
     * Authentic beveled 3D 7-segment display bar lying along the X axis with pointed 45° hexagonal tips.
     */
    fun extrudedHexBar(
        length: Float = 1f,
        thickness: Float = 0.22f,
        depth: Float = 0.14f
    ): MeshData {
        val hl = max(length, 1e-3f) * 0.5f
        val ht = max(thickness, 1e-3f) * 0.5f
        val hd = max(depth, 1e-3f) * 0.5f

        val tip = min(ht, hl * 0.85f)
        val innerX = max(hl - tip, 0f)

        val bevel = minOf(ht * 0.24f, hd * 0.32f, tip * 0.32f)
        val htIn = max(ht - bevel, 1e-4f)
        val hlIn = max(hl - bevel * 1.4142135f, innerX + 1e-4f)
        val innerXIn = max(hlIn - htIn, 0f)

        val zFront = hd
        val zFrontMid = hd - bevel
        val zBackMid = -(hd - bevel)
        val zBack = -hd

        // 6 CCW hexagonal perimeter points in XY plane
        val outer2D = arrayOf(
            -hl to 0f,
            -innerX to -ht,
            innerX to -ht,
            hl to 0f,
            innerX to ht,
            -innerX to ht
        )
        val inner2D = arrayOf(
            -hlIn to 0f,
            -innerXIn to -htIn,
            innerXIn to -htIn,
            hlIn to 0f,
            innerXIn to htIn,
            -innerXIn to htIn
        )

        val mb = MeshBuilder(140, 220)

        fun pt(xy: Pair<Float, Float>, z: Float) = Vec3(xy.first, xy.second, z)
        fun uv(xy: Pair<Float, Float>) = ((xy.first / (2f * hl)) + 0.5f) to ((xy.second / (2f * ht)) + 0.5f)

        val frontCenter = Vec3(0f, 0f, zFront)
        val backCenter = Vec3(0f, 0f, zBack)

        for (i in 0 until 6) {
            val next = (i + 1) % 6
            val inA = inner2D[i]
            val inB = inner2D[next]
            val outA = outer2D[i]
            val outB = outer2D[next]

            // Front cap (+Z)
            mb.addFlatTri(
                frontCenter,
                pt(inA, zFront),
                pt(inB, zFront),
                Vec3(0f, 0f, 1f),
                0.5f to 0.5f,
                uv(inA),
                uv(inB)
            )

            // Back cap (-Z)
            mb.addFlatTri(
                backCenter,
                pt(inB, zBack),
                pt(inA, zBack),
                Vec3(0f, 0f, -1f),
                0.5f to 0.5f,
                uv(inB),
                uv(inA)
            )

            // Outward 2D edge normal for side/bevel reference
            val edgeDx = outB.first - outA.first
            val edgeDy = outB.second - outA.second
            val out2dN = Vec3(edgeDy, -edgeDx, 0f).normalized()

            // Front bevel quad
            val f0 = pt(inA, zFront)
            val f1 = pt(outA, zFrontMid)
            val f2 = pt(outB, zFrontMid)
            val f3 = pt(inB, zFront)
            val frontBevelN = (out2dN + Vec3(0f, 0f, 1f)).normalized()
            mb.addFlatQuad(f0, f1, f2, f3, frontBevelN)

            // Side wall quad
            val s0 = pt(outA, zFrontMid)
            val s1 = pt(outA, zBackMid)
            val s2 = pt(outB, zBackMid)
            val s3 = pt(outB, zFrontMid)
            mb.addFlatQuad(s0, s1, s2, s3, out2dN)

            // Back bevel quad
            val b0 = pt(outA, zBackMid)
            val b1 = pt(inA, zBack)
            val b2 = pt(inB, zBack)
            val b3 = pt(outB, zBackMid)
            val backBevelN = (out2dN + Vec3(0f, 0f, -1f)).normalized()
            mb.addFlatQuad(b0, b1, b2, b3, backBevelN)
        }

        return mb.build()
    }

    /**
     * Softly billowing sculpted 3D bed blanket mesh with organic quilted folds,
     * centered on X (`[-width/2, width/2]`) and Z (`[-length/2, length/2]`), billowing upward along `+Y`.
     */
    fun sculptedDuvet(
        width: Float = 1f,
        length: Float = 1f,
        puffHeight: Float = 0.18f,
        segX: Int = 14,
        segZ: Int = 14
    ): MeshData {
        val sx = max(segX, 4)
        val sz = max(segZ, 4)
        val w = max(width, 1e-3f)
        val l = max(length, 1e-3f)
        val puff = max(puffHeight, 0.005f)

        val cols = sx + 1
        val rows = sz + 1
        val positions = Array(rows * cols) { Vec3.ZERO }
        val uvs = Array(rows * cols) { 0f to 0f }

        for (iz in 0..sz) {
            val vz = iz.toFloat() / sz.toFloat()
            val z = (vz - 0.5f) * l
            // Smooth tucked envelope along Z (0 at edges, plump across body, soft rolled cuff near head)
            val envZ = sin(vz * PI).toFloat()
            val envZSoft = sqrt(envZ.coerceAtLeast(0f).toDouble()).toFloat()

            for (ix in 0..sx) {
                val ux = ix.toFloat() / sx.toFloat()
                val x = (ux - 0.5f) * w
                val envX = sin(ux * PI).toFloat()
                val envXSoft = sqrt(envX.coerceAtLeast(0f).toDouble()).toFloat()

                val basePuff = envXSoft * envZSoft * puff
                // Gentle diagonal drape folds + soft body mound
                val fold1 = sin((ux * 3.1 + vz * 1.4) * PI).toFloat() * 0.14f * puff * envX * envZ
                val fold2 = cos((ux * 1.8 - vz * 2.6) * PI).toFloat() * 0.09f * puff * envX * envZ
                val centerMound = sin(ux * PI).toFloat() * sin(vz * PI).toFloat() * 0.28f * puff

                val y = (basePuff + fold1 + fold2 + centerMound).coerceAtLeast(0f)
                val idx = iz * cols + ix
                positions[idx] = Vec3(x, y, z)
                uvs[idx] = ux to vz
            }
        }

        // Accumulate smooth area-weighted vertex normals from grid triangles
        val normals = Array(rows * cols) { Vec3.ZERO }
        val mb = MeshBuilder(rows * cols, sx * sz * 6)

        val triIndices = IntArray(sx * sz * 6)
        var tPtr = 0
        for (iz in 0 until sz) {
            for (ix in 0 until sx) {
                val a = iz * cols + ix
                val b = a + 1
                val c = (iz + 1) * cols + ix
                val d = c + 1

                // Viewed from +Y (X right, Z toward viewer): (a, c, d) and (a, d, b) are CCW (+Y)
                val n1 = (positions[c] - positions[a]).cross(positions[d] - positions[a])
                normals[a] = normals[a] + n1
                normals[c] = normals[c] + n1
                normals[d] = normals[d] + n1

                val n2 = (positions[d] - positions[a]).cross(positions[b] - positions[a])
                normals[a] = normals[a] + n2
                normals[d] = normals[d] + n2
                normals[b] = normals[b] + n2

                triIndices[tPtr++] = a
                triIndices[tPtr++] = c
                triIndices[tPtr++] = d

                triIndices[tPtr++] = a
                triIndices[tPtr++] = d
                triIndices[tPtr++] = b
            }
        }

        for (i in positions.indices) {
            val n = normals[i].normalized().let { if (it.lengthSquared() < 0.5f) Vec3.UP else it }
            mb.addVertex(positions[i], n, uvs[i].first, uvs[i].second)
        }
        for (idx in triIndices) {
            mb.addIndex(idx)
        }

        return mb.build()
    }

    /**
     * XZ horizontal plane centered at the origin (`Y = 0`), facing `+Y`.
     */
    fun plane(width: Float = 1f, depth: Float = 1f): MeshData {
        val hw = max(width, 1e-4f) * 0.5f
        val hd = max(depth, 1e-4f) * 0.5f
        val mb = MeshBuilder(4, 6)
        mb.addFlatQuad(
            Vec3(-hw, 0f, hd),
            Vec3(hw, 0f, hd),
            Vec3(hw, 0f, -hd),
            Vec3(-hw, 0f, -hd),
            Vec3(0f, 1f, 0f)
        )
        return mb.build()
    }

    /**
     * XY vertical quad centered at the origin (`Z = 0`), facing `+Z`.
     * Used for frosted glass panels, windows, sky backdrops, and fullscreen post-process passes.
     */
    fun quadXY(width: Float = 1f, height: Float = 1f): MeshData {
        val hw = max(width, 1e-4f) * 0.5f
        val hh = max(height, 1e-4f) * 0.5f
        val mb = MeshBuilder(4, 6)
        mb.addFlatQuad(
            Vec3(-hw, -hh, 0f),
            Vec3(hw, -hh, 0f),
            Vec3(hw, hh, 0f),
            Vec3(-hw, hh, 0f),
            Vec3(0f, 0f, 1f)
        )
        return mb.build()
    }
}

/**
 * Shared lazily-created, GPU-uploaded cache of standard [GpuMesh] primitives.
 * Call [release] when the EGL context is torn down; subsequent reads recreate cleanly.
 */
class MeshLibrary {
    private val cache = LinkedHashMap<String, GpuMesh>()

    val unitBeveledBox: GpuMesh
        get() = getOrCreate("unit_beveled_box") { MeshPrimitives.beveledBox(1f, 1f, 1f, 0.06f) }

    val unitBox: GpuMesh
        get() = getOrCreate("unit_box") { MeshPrimitives.box(1f, 1f, 1f) }

    val unitSphere: GpuMesh
        get() = getOrCreate("unit_sphere") { MeshPrimitives.sphere(0.5f, 14, 20) }

    val unitCapsule: GpuMesh
        get() = getOrCreate("unit_capsule") { MeshPrimitives.capsule(0.5f, 1f, 8, 16) }

    val unitCylinder: GpuMesh
        get() = getOrCreate("unit_cylinder") { MeshPrimitives.cylinder(0.5f, 0.5f, 1f, 18) }

    val unitWheelTorus: GpuMesh
        get() = getOrCreate("unit_wheel_torus") { MeshPrimitives.torus(0.5f, 0.16f, 22, 12) }

    val hexBar: GpuMesh
        get() = getOrCreate("hex_bar") { MeshPrimitives.extrudedHexBar(1f, 0.22f, 0.14f) }

    val duvet: GpuMesh
        get() = getOrCreate("duvet") { MeshPrimitives.sculptedDuvet(1f, 1f, 0.18f, 14, 14) }

    val unitPlane: GpuMesh
        get() = getOrCreate("unit_plane") { MeshPrimitives.plane(1f, 1f) }

    val unitQuadXY: GpuMesh
        get() = getOrCreate("unit_quad_xy") { MeshPrimitives.quadXY(1f, 1f) }

    /**
     * Retrieves a cached [GpuMesh] by [key], or builds, uploads, and caches it on demand.
     */
    fun getOrCreate(key: String, builder: () -> MeshData): GpuMesh {
        cache[key]?.let { return it }
        val mesh = GpuMesh(builder())
        mesh.upload()
        cache[key] = mesh
        return mesh
    }

    /**
     * Releases all uploaded GPU buffers and clears the cache.
     */
    fun release() {
        for (mesh in cache.values) {
            mesh.release()
        }
        cache.clear()
    }
}
