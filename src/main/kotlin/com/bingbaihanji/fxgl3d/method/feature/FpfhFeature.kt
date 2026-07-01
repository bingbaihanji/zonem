package com.bingbaihanji.fxgl3d.method.feature

import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/** FPFH（快速点特征直方图）特征描述子。 */
object FpfhFeature {

    const val BINS = 11
    const val DIM = 33

    /**
     * @param kNeighbors 近邻数
     * @return 每点 33 维浮点直方图
     */
    fun compute(points: List<Vector3f>, normals: List<Vector3f>, kNeighbors: Int = 33): Array<FloatArray> {
        require(points.size == normals.size)
        if (points.size < 3) return Array(points.size) { FloatArray(DIM) }

        val kd = KdTree(points)

        // Step 1: compute SPFH
        val spfh = Array(points.size) { FloatArray(DIM) }
        for (i in points.indices) {
            val p = points[i];
            val np = normals[i]
            val nbrs = kd.kNearest(p, minOf(kNeighbors + 1, points.size))
            for (pair in nbrs) {
                val nbrIdx = pair.first
                if (nbrIdx == i) continue
                val q = points[nbrIdx];
                val nq = normals[nbrIdx]
                val (alpha, phi, theta) = computeAngles(p, np, q, nq)
                spfh[i][binIndex(0, alpha, -1f, 1f)]++
                spfh[i][binIndex(1, phi, -1f, 1f)]++
                spfh[i][binIndex(2, theta, -PI.toFloat(), PI.toFloat())]++
            }
            normalize(spfh[i])
        }

        // Step 2: FPFH = SPFH(p) + Σ (1/d_k * SPFH(q_k))
        val fpfh = Array(points.size) { FloatArray(DIM) }
        for (i in points.indices) {
            val p = points[i];
            val nbrs = kd.kNearest(p, minOf(kNeighbors + 1, points.size))
            spfh[i].copyInto(fpfh[i])
            var wSum = 0f
            for (pair in nbrs) {
                val nbrIdx = pair.first
                if (nbrIdx == i) continue
                val w = 1f / maxOf(sqrt(pair.second), 1e-6f)
                wSum += w
                for (k in 0 until DIM) fpfh[i][k] += w * spfh[nbrIdx][k]
            }
            if (wSum > 0f) {
                val scale = 1f / (1f + wSum)
                for (k in 0 until DIM) fpfh[i][k] *= scale
            }
            normalize(fpfh[i])
        }

        return fpfh
    }

    private fun computeAngles(p: Vector3f, np: Vector3f, q: Vector3f, nq: Vector3f): Triple<Float, Float, Float> {
        val pq = Vector3f(q).sub(p)
        val d = pq.length()
        if (d < 1e-10f) return Triple(0f, 0f, 0f)
        pq.div(d)

        val u = np
        val cross = Vector3f(pq).cross(u)
        val crossLen = cross.length()
        if (crossLen < 1e-10f) return Triple(0f, 0f, 0f)
        val v = cross.div(crossLen)
        val w = Vector3f(u).cross(v)

        val alpha = v.dot(nq).coerceIn(-1f, 1f)
        val phi = u.dot(pq).coerceIn(-1f, 1f)
        val theta = atan2(w.dot(nq), u.dot(nq))

        return Triple(alpha, phi, theta)
    }

    private fun binIndex(dim: Int, value: Float, lo: Float, hi: Float): Int {
        val clamped = value.coerceIn(lo, hi)
        val t = (clamped - lo) / (hi - lo)
        return minOf((t * BINS).toInt(), BINS - 1) + dim * BINS
    }

    private fun normalize(hist: FloatArray) {
        var sum = 0f; for (v in hist) sum += v
        if (sum > 1e-10f) {
            val inv = 1f / sum; for (i in hist.indices) hist[i] *= inv
        }
    }

    fun distance(a: FloatArray, b: FloatArray): Float {
        var d = 0f; for (i in a.indices) {
            val diff = a[i] - b[i]; d += diff * diff
        }
        return sqrt(d)
    }
}
