package com.bingbaihanji.fxgl3d.method.feature

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt

/**
 * 离散曲率计算：均值曲率 H、高斯曲率 K、主曲率、形状指数、弯曲度。
 * Meyer 离散微分几何方法，复杂度 O(T)（顶点→面 CSR 邻接表）。
 */
object CurvatureEstimation {

    data class VertexCurvature(
        val meanCurvature: Float,      // H = (k1 + k2) / 2，有符号
        val gaussianCurvature: Float,  // K = k1 * k2
        val k1: Float,                 // 最大主曲率
        val k2: Float,                 // 最小主曲率
        val shapeIndex: Float,         // 2/π * atan((k1+k2)/(k1-k2))，-1 到 1
        val curvedness: Float,         // sqrt((k1^2 + k2^2) / 2)
    )

    /** 顶点→三角面 CSR 邻接表。vertFaceStart 大小 n+1，末位为哨兵。 */
    private class FaceAdjacency(
        val vertFaceStart: IntArray,
        val vertFaces: IntArray, // 三角形序号（第 ti/3 个面）
    )

    private fun buildFaceAdjacency(n: Int, indices: List<Int>): FaceAdjacency {
        val tCount = indices.size / 3
        val start = IntArray(n + 1)
        // 第一遍计数
        for (ti in 0 until tCount * 3 step 3) {
            start[indices[ti]]++
            start[indices[ti + 1]]++
            start[indices[ti + 2]]++
        }
        // 前缀和
        var acc = 0
        for (i in 0 until n) {
            val c = start[i]
            start[i] = acc
            acc += c
        }
        start[n] = acc
        // 第二遍填入
        val cursor = start.copyOf(n)
        val faces = IntArray(tCount * 3)
        for (ti in 0 until tCount * 3 step 3) {
            val fi = ti / 3
            for (k in 0..2) {
                val v = indices[ti + k]
                faces[cursor[v]++] = fi
            }
        }
        return FaceAdjacency(start, faces)
    }

    /** cot(∠(u,v))。近共线（|u×v|≈0）时返回 0，防除零。 */
    private fun cotBetween(u: Vector3f, v: Vector3f): Float {
        val cross = Vector3f(u).cross(v)
        val area2 = cross.length()
        if (area2 < 1e-12f) return 0f
        return u.dot(v) / area2
    }

    /** 对三角网格计算逐顶点曲率（Meyer 离散微分几何方法）。复杂度 O(T)。 */
    fun computeCurvature(
        vertices: List<Vector3f>,
        indices: List<Int>,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<VertexCurvature> {
        val n = vertices.size
        val tCount = indices.size / 3
        if (n == 0 || tCount == 0) return emptyList()

        val adj = buildFaceAdjacency(n, indices)

        // 逐面：重心 Voronoi 面积、面积加权顶点法线、cotangent Laplacian 累加
        val voronoiAreas = FloatArray(n)
        val lap = Array(n) { Vector3f() }
        val vertNormals = Array(n) { Vector3f() }

        for (ti in 0 until tCount * 3 step 3) {
            val fi = ti / 3
            if (fi % 256 == 0) {
                signal.ensureActive()
                signal.onProgress(fi / (2f * tCount), "曲率: 累加面数据")
            }
            val ia = indices[ti]; val ib = indices[ti + 1]; val ic = indices[ti + 2]
            val a = vertices[ia]; val b = vertices[ib]; val c = vertices[ic]
            val areaVec = Vector3f(b).sub(a).cross(Vector3f(c).sub(a))
            val area = areaVec.length() * 0.5f
            val third = area / 3f
            voronoiAreas[ia] += third; voronoiAreas[ib] += third; voronoiAreas[ic] += third
            vertNormals[ia].add(areaVec); vertNormals[ib].add(areaVec); vertNormals[ic].add(areaVec)

            // 三条边的 cot 权重：wA=角a（对边 BC）、wB=角b（对边 CA）、wC=角c（对边 AB）
            val uAB = Vector3f(b).sub(a)
            val uAC = Vector3f(c).sub(a)
            val uBC = Vector3f(c).sub(b)
            val wA = cotBetween(uAB, uAC)                                    // 角 a：向量 ab、ac
            val wB = cotBetween(Vector3f(uAB).negate(), uBC)                 // 角 b：向量 ba、bc
            val wC = cotBetween(Vector3f(uAC).negate(), Vector3f(uBC).negate()) // 角 c：向量 ca、cb

            // 边 AB（权重 wC）：L[a] += wC*(b-a)，L[b] += wC*(a-b)
            lap[ia].add(Vector3f(b).sub(a).mul(wC))
            lap[ib].add(Vector3f(a).sub(b).mul(wC))
            // 边 BC（权重 wA）
            lap[ib].add(Vector3f(c).sub(b).mul(wA))
            lap[ic].add(Vector3f(b).sub(c).mul(wA))
            // 边 CA（权重 wB）
            lap[ic].add(Vector3f(a).sub(c).mul(wB))
            lap[ia].add(Vector3f(c).sub(a).mul(wB))
        }

        // 逐顶点汇总
        val result = ArrayList<VertexCurvature>(n)
        val pi2 = Math.PI.toFloat()
        for (i in 0 until n) {
            if (i % 256 == 0) {
                signal.ensureActive()
                signal.onProgress(0.5f + i / (2f * n), "曲率: 汇总顶点")
            }
            val area = voronoiAreas[i]
            if (area < 1e-10f) {
                result.add(VertexCurvature(0f, 0f, 0f, 0f, 0f, 0f))
                continue
            }

            // 有符号均值曲率：Δx = L/(2A) = -2H·n̂（n̂ 外向），故 H = -0.5·dot(Δx, n̂)。
            // 约定：凸面（如球）对外向法线 H 为正，单位球 H = +1。
            val hn = Vector3f(lap[i]).div(2f * area)
            val nrm = Vector3f(vertNormals[i])
            if (nrm.lengthSquared() > 1e-12f) nrm.normalize() else nrm.set(0f, 1f, 0f)
            val h = -0.5f * hn.dot(nrm)

            // 高斯曲率：角度亏缺，只遍历邻接面
            var angleSum = 0f
            for (k in adj.vertFaceStart[i] until adj.vertFaceStart[i + 1]) {
                val ti = adj.vertFaces[k] * 3
                val i0 = indices[ti]; val i1 = indices[ti + 1]; val i2 = indices[ti + 2]
                val va: Vector3f
                val vb: Vector3f
                val vc: Vector3f
                when (i) {
                    i0 -> { va = vertices[i0]; vb = vertices[i1]; vc = vertices[i2] }
                    i1 -> { va = vertices[i1]; vb = vertices[i2]; vc = vertices[i0] }
                    i2 -> { va = vertices[i2]; vb = vertices[i0]; vc = vertices[i1] }
                    else -> continue
                }
                val e1 = Vector3f(vb).sub(va).normalize()
                val e2 = Vector3f(vc).sub(va).normalize()
                angleSum += kotlin.math.acos(e1.dot(e2).coerceIn(-1f, 1f))
            }
            val k = (2f * pi2 - angleSum) / area

            // k1 = H + sqrt(H^2 - K)，k2 = H - sqrt(H^2 - K)；判别式为负时退化为 H
            val disc = h * h - k
            val k1 = if (disc >= 0f) h + sqrt(disc) else h
            val k2 = if (disc >= 0f) h - sqrt(disc) else h

            val shapeIdx = if (abs(k1 - k2) > 1e-8f)
                (2f / pi2) * atan((k1 + k2) / (k1 - k2))
            else 0f
            val curvedness = sqrt((k1 * k1 + k2 * k2) / 2f)

            result.add(
                VertexCurvature(
                    meanCurvature = h.coerceIn(-1e6f, 1e6f),
                    gaussianCurvature = k.coerceIn(-1e6f, 1e6f),
                    k1 = k1, k2 = k2,
                    shapeIndex = shapeIdx, curvedness = curvedness,
                )
            )
        }
        return result
    }
}
