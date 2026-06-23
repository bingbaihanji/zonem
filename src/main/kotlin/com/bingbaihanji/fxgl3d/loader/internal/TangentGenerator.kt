package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.sign

/** 为 Mesh 中每个顶点计算切线向量（MikkT 简化版：Lengyel 算法 + Gram-Schmidt 正交化） */
object TangentGenerator {

    /**
     * 为 mesh 生成切线，返回新 Mesh（vertex.tangent 被填充）。
     * 仅处理三角形 mesh 且需要有 UV 与法线。
     */
    fun fillTangents(mesh: Mesh): Mesh {
        if (mesh.renderMode != RenderMode.TRIANGLES) return mesh
        if (mesh.vertices.isEmpty() || mesh.indices.size < 3) return mesh
        if (!mesh.hasTexCoords) return mesh

        val n = mesh.vertices.size
        val tanAccum = FloatArray(n * 3)
        val bitAccum = FloatArray(n * 3)

        val idx = mesh.indices
        var k = 0
        while (k + 2 < idx.size) {
            val i0 = idx[k];
            val i1 = idx[k + 1];
            val i2 = idx[k + 2]
            k += 3

            val v0 = mesh.vertices[i0]
            val v1 = mesh.vertices[i1]
            val v2 = mesh.vertices[i2]

            val x1 = v1.position.x - v0.position.x
            val x2 = v2.position.x - v0.position.x
            val y1 = v1.position.y - v0.position.y
            val y2 = v2.position.y - v0.position.y
            val z1 = v1.position.z - v0.position.z
            val z2 = v2.position.z - v0.position.z

            val s1 = v1.texCoords[0] - v0.texCoords[0]
            val s2 = v2.texCoords[0] - v0.texCoords[0]
            val t1 = v1.texCoords[1] - v0.texCoords[1]
            val t2 = v2.texCoords[1] - v0.texCoords[1]

            val denom = s1 * t2 - s2 * t1
            val r = if (abs(denom) > 1e-8f) 1.0f / denom else 0f

            val tx = (t2 * x1 - t1 * x2) * r
            val ty = (t2 * y1 - t1 * y2) * r
            val tz = (t2 * z1 - t1 * z2) * r
            val bx = (s1 * x2 - s2 * x1) * r
            val by = (s1 * y2 - s2 * y1) * r
            val bz = (s1 * z2 - s2 * z1) * r

            for (ii in intArrayOf(i0, i1, i2)) {
                tanAccum[ii * 3] += tx
                tanAccum[ii * 3 + 1] += ty
                tanAccum[ii * 3 + 2] += tz
                bitAccum[ii * 3] += bx
                bitAccum[ii * 3 + 1] += by
                bitAccum[ii * 3 + 2] += bz
            }
        }

        val newVerts = ArrayList<Vertex>(n)
        val tmpT = Vector3f()
        val tmpB = Vector3f()
        val tmpC = Vector3f()
        for (i in 0 until n) {
            val v = mesh.vertices[i]
            val N = v.normal
            tmpT.set(tanAccum[i * 3], tanAccum[i * 3 + 1], tanAccum[i * 3 + 2])
            tmpB.set(bitAccum[i * 3], bitAccum[i * 3 + 1], bitAccum[i * 3 + 2])

            // Gram-Schmidt：T - (N·T)·N
            val nt = N.x * tmpT.x + N.y * tmpT.y + N.z * tmpT.z
            tmpT.x -= N.x * nt; tmpT.y -= N.y * nt; tmpT.z -= N.z * nt
            val tlen = tmpT.length()
            if (tlen > 1e-8f) tmpT.div(tlen) else tmpT.set(1f, 0f, 0f)

            // 手性 = sign(dot(cross(N, T), B))
            N.cross(tmpT, tmpC)
            val handedness = sign(tmpC.dot(tmpB)).let { if (it == 0f) 1f else it }

            newVerts.add(
                v.copy(
                    tangent = floatArrayOf(tmpT.x, tmpT.y, tmpT.z, handedness)
                )
            )
        }
        return mesh.copy(vertices = newVerts)
    }
}
