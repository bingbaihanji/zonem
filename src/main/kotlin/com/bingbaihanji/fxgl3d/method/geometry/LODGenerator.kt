package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f

/**
 * Quadric Error Metrics (Garland-Heckbert) 网格简化。
 * 在模型加载时运行，为目标三角面数比例生成简化网格。
 */
object LODGenerator {

    data class SimplifiedMesh(
        val vertices: List<Vertex>,
        val indices: List<Int>,
    )

    /**
     * 为网格生成 LOD 级别。每个 [targetRatios] 生成一级。
     * 例如 [0.5, 0.25] 生成 LOD1 (50%) + LOD2 (25%)。
     */
    fun generateLODs(mesh: Mesh, targetRatios: FloatArray = floatArrayOf(0.5f, 0.25f)): List<SimplifiedMesh> {
        val results = mutableListOf<SimplifiedMesh>()
        for (ratio in targetRatios) {
            val targetTri = (mesh.indices.size / 3 * ratio).toInt().coerceAtLeast(3)
            results.add(simplify(mesh.vertices, mesh.indices, targetTri))
        }
        return results
    }

    /** 对称 4×4 矩阵 */
    private class SymmetricMatrix {
        var m00 = 0.0;
        var m01 = 0.0;
        var m02 = 0.0;
        var m03 = 0.0
        var m11 = 0.0;
        var m12 = 0.0;
        var m13 = 0.0
        var m22 = 0.0;
        var m23 = 0.0;
        var m33 = 0.0

        constructor()

        constructor(a: Double, b: Double, c: Double, d: Double) {
            m00 = a * a; m01 = a * b; m02 = a * c; m03 = a * d
            m11 = b * b; m12 = b * c; m13 = b * d
            m22 = c * c; m23 = c * d
            m33 = d * d
        }

        operator fun plusAssign(o: SymmetricMatrix) {
            m00 += o.m00; m01 += o.m01; m02 += o.m02; m03 += o.m03
            m11 += o.m11; m12 += o.m12; m13 += o.m13
            m22 += o.m22; m23 += o.m23
            m33 += o.m33
        }

        /** 计算 v * Q * v'（齐次坐标） */
        fun evaluate(x: Double, y: Double, z: Double): Double =
            m00 * x * x + 2 * m01 * x * y + 2 * m02 * x * z + 2 * m03 * x +
                    m11 * y * y + 2 * m12 * y * z + 2 * m13 * y +
                    m22 * z * z + 2 * m23 * z + m33
    }

    private fun simplify(
        vertices: List<Vertex>,
        indices: List<Int>,
        targetTriangles: Int,
    ): SimplifiedMesh {
        if (indices.size / 3 <= targetTriangles) {
            return SimplifiedMesh(vertices, indices)
        }

        val triCount = indices.size / 3
        val vertList = vertices.map { VertexLoader(it.position, it.normal, it.texCoords) }.toMutableList()
        val triList = mutableListOf<Triangle>()

        // 1) Build triangles
        for (ti in indices.indices step 3) {
            if (ti + 2 >= indices.size) break
            triList.add(Triangle(indices[ti], indices[ti + 1], indices[ti + 2]))
        }

        // 2) Compute quadrics per vertex
        val quadrics = Array(vertList.size) { SymmetricMatrix() }
        for (tri in triList) {
            val v0 = vertList[tri.i0]
            val v1 = vertList[tri.i1]
            val v2 = vertList[tri.i2]
            val n = computeNormal(v0.p, v1.p, v2.p)
            val d = -(n.x * v0.p.x + n.y * v0.p.y + n.z * v0.p.z).toDouble()
            val q = SymmetricMatrix(n.x.toDouble(), n.y.toDouble(), n.z.toDouble(), d)
            quadrics[tri.i0] += q
            quadrics[tri.i1] += q
            quadrics[tri.i2] += q
        }

        // 3) Build edge list and priority queue
        data class Edge(val i: Int, val j: Int, val error: Double, val target: FloatArray)

        val edgeMap = mutableMapOf<Long, Edge>()
        val deleted = BooleanArray(vertList.size)
        val triDeleted = BooleanArray(triList.size)

        fun edgeKey(a: Int, b: Int): Long =
            if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()

        fun computeEdge(i: Int, j: Int): Edge? {
            if (i == j) return null
            val q = SymmetricMatrix()
            q += quadrics[i]; q += quadrics[j]

            // Optimal position by solving linear system
            val det = q.m00 * (q.m11 * q.m22 - q.m12 * q.m12) -
                    q.m01 * (q.m01 * q.m22 - q.m02 * q.m12) +
                    q.m02 * (q.m01 * q.m12 - q.m02 * q.m11)

            val target: FloatArray
            if (kotlin.math.abs(det) > 1e-10) {
                val invDet = 1.0 / det
                val x =
                    ((q.m03 * (q.m12 * q.m12 - q.m11 * q.m22) + q.m02 * (q.m01 * q.m22 - q.m02 * q.m12) + q.m01 * (q.m02 * q.m11 - q.m01 * q.m12)) * invDet).toFloat()
                val y =
                    ((q.m03 * (q.m02 * q.m12 - q.m01 * q.m22) + q.m02 * (q.m00 * q.m22 - q.m02 * q.m02) + q.m01 * (q.m01 * q.m02 - q.m00 * q.m12)) * invDet).toFloat()
                val z =
                    ((q.m03 * (q.m11 * q.m02 - q.m01 * q.m12) + q.m02 * (q.m02 * q.m01 - q.m00 * q.m11) + q.m01 * (q.m12 * q.m00 - q.m01 * q.m02)) * invDet).toFloat()
                target = floatArrayOf(x, y, z)
            } else {
                // Degenerate — use midpoint
                val a = vertList[i].p;
                val b = vertList[j].p
                target = floatArrayOf((a.x + b.x) / 2f, (a.y + b.y) / 2f, (a.z + b.z) / 2f)
            }

            val error = q.evaluate(target[0].toDouble(), target[1].toDouble(), target[2].toDouble())
            return Edge(i, j, error, target)
        }

        fun updateEdges(vi: Int) {
            for (triIdx in 0 until triList.size) {
                if (triDeleted[triIdx]) continue
                val tri = triList[triIdx]
                if (tri.i0 != vi && tri.i1 != vi && tri.i2 != vi) continue
                for ((a, b) in listOf(tri.i0 to tri.i1, tri.i1 to tri.i2, tri.i2 to tri.i0)) {
                    if (a == vi || b == vi) {
                        val key = edgeKey(a, b)
                        val e = computeEdge(a, b) ?: continue
                        val existing = edgeMap[key]
                        if (existing == null || e.error < existing.error) {
                            edgeMap[key] = e
                        }
                    }
                }
            }
        }

        // Initialize all edges
        for (tri in triList) {
            for ((a, b) in listOf(tri.i0 to tri.i1, tri.i1 to tri.i2, tri.i2 to tri.i0)) {
                val key = edgeKey(a, b)
                if (key !in edgeMap) {
                    computeEdge(a, b)?.let { edgeMap[key] = it }
                }
            }
        }

        // 4) Iteratively collapse edges
        var remainingTri = triCount
        while (remainingTri > targetTriangles && edgeMap.isNotEmpty()) {
            // Find best edge
            var bestEdge: Edge? = null
            for (e in edgeMap.values) {
                if (deleted[e.i] || deleted[e.j]) continue
                if (bestEdge == null || e.error < bestEdge.error) bestEdge = e
            }
            if (bestEdge == null) break

            val e = bestEdge
            edgeMap.remove(edgeKey(e.i, e.j))

            if (deleted[e.i] || deleted[e.j]) continue

            // Collapse vertex j into i
            deleted[e.j] = true
            vertList[e.i].p.set(e.target[0], e.target[1], e.target[2])
            quadrics[e.i] += quadrics[e.j]

            // Update triangles: replace j with i
            val collapsedTris = mutableListOf<Int>()
            for (ti in triList.indices) {
                if (triDeleted[ti]) continue
                val tri = triList[ti]
                val indices = intArrayOf(tri.i0, tri.i1, tri.i2)

                var hasJ = false
                for (k in indices.indices) {
                    if (indices[k] == e.j) {
                        indices[k] = e.i; hasJ = true
                    }
                }
                if (indices[0] == indices[1] || indices[1] == indices[2] || indices[0] == indices[2]) {
                    // Degenerate — remove
                    triDeleted[ti] = true
                    collapsedTris.add(ti)
                    remainingTri--
                } else if (hasJ) {
                    triList[ti] = Triangle(indices[0], indices[1], indices[2])
                }
            }

            // Update edges incident on i
            updateEdges(e.i)
        }

        // 5) Rebuild final vertex + index list
        val newVertList = mutableListOf<VertexLoader>()
        val oldToNew = IntArray(vertList.size) { -1 }
        for (i in vertList.indices) {
            if (!deleted[i]) {
                oldToNew[i] = newVertList.size
                newVertList.add(vertList[i])
            }
        }

        val newIndices = mutableListOf<Int>()
        for (ti in triList.indices) {
            if (triDeleted[ti]) continue
            val tri = triList[ti]
            newIndices.add(oldToNew[tri.i0])
            newIndices.add(oldToNew[tri.i1])
            newIndices.add(oldToNew[tri.i2])
        }

        // Recompute normals
        val finalVertices = newVertList.mapIndexed { i, vl ->
            VertexLoader(vl.p, Vector3f(0f, 1f, 0f), vl.uv)
        }
        for (ti in newIndices.indices step 3) {
            val v0 = finalVertices[newIndices[ti]].p
            val v1 = finalVertices[newIndices[ti + 1]].p
            val v2 = finalVertices[newIndices[ti + 2]].p
            val n = computeNormal(v0, v1, v2)
            finalVertices[newIndices[ti]].norm.add(n)
            finalVertices[newIndices[ti + 1]].norm.add(n)
            finalVertices[newIndices[ti + 2]].norm.add(n)
        }
        for (v in finalVertices) {
            if (v.norm.length() > 0.001f) v.norm.normalize()
            else v.norm.set(0f, 1f, 0f)
        }

        val resultVerts = finalVertices.map {
            Vertex(
                position = Vector3f(it.p),
                normal = Vector3f(it.norm),
                texCoords = it.uv.clone(),
            )
        }

        return SimplifiedMesh(resultVerts, newIndices)
    }

    private fun computeNormal(a: Vector3f, b: Vector3f, c: Vector3f): Vector3f {
        val u = Vector3f(b).sub(a)
        val v = Vector3f(c).sub(a)
        return u.cross(v)
    }

    /** Mutable vertex holder for simplification */
    private class VertexLoader(val p: Vector3f, val norm: Vector3f, val uv: FloatArray)

    private class Triangle(val i0: Int, val i1: Int, val i2: Int)

    // JOML vector extensions
    private operator fun Vector3f.component1(): Float = x
    private operator fun Vector3f.component2(): Float = y
    private operator fun Vector3f.component3(): Float = z
}
