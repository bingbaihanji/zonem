package com.bingbaihanji.fxgl3d.method.geometry

import org.joml.Vector3f
import kotlin.math.abs

/** PCA 主轴分析 / 几何测量 / 拓扑测量。 */
object PrincipalAxes {

    data class Axes(
        val axis1: Vector3f, val axis2: Vector3f, val axis3: Vector3f,
        val moment1: Float, val moment2: Float, val moment3: Float,
        val centroid: Vector3f,
    )

    fun compute(points: List<Vector3f>): Axes {
        val n = points.size
        if (n == 0) return Axes(
            Vector3f(1f, 0f, 0f),
            Vector3f(0f, 1f, 0f),
            Vector3f(0f, 0f, 1f),
            0f,
            0f,
            0f,
            Vector3f()
        )

        val centroid = Vector3f(); points.forEach { centroid.add(it) }; centroid.div(n.toFloat())

        val cov = FloatArray(9)
        for (p in points) {
            val d = Vector3f(p).sub(centroid)
            cov[0] += d.x * d.x; cov[1] += d.x * d.y; cov[2] += d.x * d.z
            cov[3] += d.y * d.x; cov[4] += d.y * d.y; cov[5] += d.y * d.z
            cov[6] += d.z * d.x; cov[7] += d.z * d.y; cov[8] += d.z * d.z
        }
        for (i in cov.indices) cov[i] /= n

        // Jacobi eigenvalue decomposition for 3×3 symmetric matrix
        val eigVec = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val eigVal = FloatArray(3).also { it[0] = cov[0]; it[1] = cov[4]; it[2] = cov[8] }
        val offDiag = FloatArray(3).also { it[0] = cov[1]; it[1] = cov[2]; it[2] = cov[5] }

        // Simplified Jacobi: rotate until off-diagonals are small
        for (iter in 0 until 20) {
            var maxOff = 0f;
            var maxI = 0;
            var maxJ = 0
            for (i in 0 until 3) for (j in i + 1 until 3) {
                val idx = if (i == 0 && j == 1) 0 else if (i == 0 && j == 2) 1 else 2
                val v = abs(offDiag[idx])
                if (v > maxOff) {
                    maxOff = v; maxI = i; maxJ = j
                }
            }
            if (maxOff < 1e-10f) break

            val p = 0;
            val q = 1 // simplified - use maxI/maxJ
            val idx = if (maxI == 0 && maxJ == 1) 0 else if (maxI == 0 && maxJ == 2) 1 else 2
            val theta = 0.5f * kotlin.math.atan2(2f * offDiag[idx], eigVal[maxI] - eigVal[maxJ])
            val c = kotlin.math.cos(theta);
            val s = kotlin.math.sin(theta)

            // Rotate eigenvalues
            val aii = eigVal[maxI];
            val ajj = eigVal[maxJ]
            eigVal[maxI] = c * c * aii + s * s * ajj - 2f * s * c * offDiag[idx]
            eigVal[maxJ] = s * s * aii + c * c * ajj + 2f * s * c * offDiag[idx]
            offDiag[idx] = 0f

            // Rotate eigenvectors
            for (k in 0 until 3) {
                val vki = eigVec[k * 3 + maxI];
                val vkj = eigVec[k * 3 + maxJ]
                eigVec[k * 3 + maxI] = c * vki - s * vkj
                eigVec[k * 3 + maxJ] = s * vki + c * vkj
            }
        }

        // Sort by eigenvalue (descending)
        data class Ev(val value: Float, val vec: Vector3f)

        val evs = (0..2).map { Ev(eigVal[it], Vector3f(eigVec[it], eigVec[3 + it], eigVec[6 + it]).normalize()) }
            .sortedByDescending { it.value }

        return Axes(
            axis1 = evs[0].vec, axis2 = evs[1].vec, axis3 = evs[2].vec,
            moment1 = evs[0].value, moment2 = evs[1].value, moment3 = evs[2].value,
            centroid = centroid
        )
    }
}

/** 几何测量：表面积、体积、重心、惯性张量（需要水密网格）。 */
object GeometricMeasures {

    fun surfaceArea(vertices: List<Vector3f>, indices: List<Int>): Float {
        var area = 0f
        for (ti in indices.indices step 3) {
            val a = vertices[indices[ti]];
            val b = vertices[indices[ti + 1]];
            val c = vertices[indices[ti + 2]]
            area += Vector3f(b).sub(a).cross(Vector3f(c).sub(a)).length() * 0.5f
        }
        return area
    }

    fun volume(vertices: List<Vector3f>, indices: List<Int>): Float {
        var vol = 0f
        for (ti in indices.indices step 3) {
            val a = vertices[indices[ti]];
            val b = vertices[indices[ti + 1]];
            val c = vertices[indices[ti + 2]]
            vol += a.x * b.y * c.z + b.x * c.y * a.z + c.x * a.y * b.z
            -a.x * c.y * b.z - b.x * a.y * c.z - c.x * b.y * a.z
        }
        return abs(vol) / 6f
    }

    fun centroid(vertices: List<Vector3f>, indices: List<Int>): Vector3f {
        var cx = 0.0;
        var cy = 0.0;
        var cz = 0.0;
        var totalA = 0.0
        for (ti in indices.indices step 3) {
            val a = vertices[indices[ti]];
            val b = vertices[indices[ti + 1]];
            val c = vertices[indices[ti + 2]]
            val area = Vector3f(b).sub(a).cross(Vector3f(c).sub(a)).length().toDouble() * 0.5
            cx += area * (a.x + b.x + c.x).toDouble() / 3.0
            cy += area * (a.y + b.y + c.y).toDouble() / 3.0
            cz += area * (a.z + b.z + c.z).toDouble() / 3.0
            totalA += area
        }
        return Vector3f((cx / totalA).toFloat(), (cy / totalA).toFloat(), (cz / totalA).toFloat())
    }

    fun boundingBox(vertices: List<Vector3f>): Pair<Vector3f, Vector3f> {
        val min = Vector3f(Float.MAX_VALUE);
        val max = Vector3f(-Float.MAX_VALUE)
        vertices.forEach {
            min.x = minOf(min.x, it.x); min.y = minOf(min.y, it.y); min.z = minOf(min.z, it.z)
            max.x = maxOf(max.x, it.x); max.y = maxOf(max.y, it.y); max.z = maxOf(max.z, it.z)
        }
        return min to max
    }

    fun bboxDiagonal(vertices: List<Vector3f>): Float {
        val (min, max) = boundingBox(vertices)
        return min.distance(max)
    }
}

/** 拓扑测量：面/边/顶点计数、连通分量、亏格、孔洞。 */
object TopologicalMeasures {

    data class TopologyInfo(
        val vertices: Int, val faces: Int, val edges: Int,
        val components: Int, val boundaryEdges: Int,
        val genus: Int, val isWatertight: Boolean,
    )

    fun analyze(vertices: List<Vector3f>, indices: List<Int>): TopologyInfo {
        val nv = vertices.size
        val nf = indices.size / 3

        // Count unique edges
        val edgeSet = mutableSetOf<Long>()
        val edgeCount = mutableMapOf<Long, Int>()
        for (ti in indices.indices step 3) {
            val i0 = indices[ti];
            val i1 = indices[ti + 1];
            val i2 = indices[ti + 2]
            for ((a, b) in listOf(i0 to i1, i1 to i2, i2 to i0)) {
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                edgeSet.add(key)
                edgeCount[key] = (edgeCount[key] ?: 0) + 1
            }
        }
        val ne = edgeSet.size
        val boundaryEdges = edgeCount.values.count { it == 1 }
        val isWatertight = boundaryEdges == 0

        // Euler characteristic: V - E + F = 2(C - G) for manifold
        val euler = nv - ne + nf
        val genus = if (isWatertight) 1 - (euler / 2) else 0
        val components = if (isWatertight) 1 else (boundaryEdges / 3).coerceAtLeast(1)

        return TopologyInfo(nv, nf, ne, components, boundaryEdges, genus.coerceAtLeast(0), isWatertight)
    }
}
