package com.bingbaihanji.fxgl3d.method.cloud

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.random.Random

/**
 * RANSAC 平面检测，支持迭代提取多个平面。
 */
object RansacPlane {

    data class PlaneModel(val normal: Vector3f, val d: Float, val inliers: IntArray)

    /**
     * @param distanceThreshold 内点距离阈值
     * @param maxIterations 每轮最大迭代次数
     * @param minPoints 平面最小内点数
     * @param maxPlanes 最多提取的平面数（0 = 持续提取直到剩余点不足）
     */
    fun detectPlanes(
        points: List<Vector3f>,
        distanceThreshold: Float = 0.02f,
        maxIterations: Int = 200,
        minPoints: Int = 20,
        maxPlanes: Int = 5,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<PlaneModel> {
        if (points.size < 3) return emptyList()

        val remaining = BooleanArray(points.size) { true }
        var remainingCount = points.size
        val planes = ArrayList<PlaneModel>()

        while (remainingCount >= minPoints && (maxPlanes == 0 || planes.size < maxPlanes)) {
            val model = findBestPlane(
                points, remaining, remainingCount, distanceThreshold,
                minOf(maxIterations, remainingCount * 2), minPoints, signal
            )
            if (model == null || model.inliers.size < minPoints) break

            planes.add(model)
            for (idx in model.inliers) {
                if (remaining[idx]) {
                    remaining[idx] = false; remainingCount--
                }
            }
        }

        return planes
    }

    private fun findBestPlane(
        points: List<Vector3f>,
        remaining: BooleanArray,
        remainingCount: Int,
        threshold: Float,
        maxIter: Int,
        minPts: Int,
        signal: TaskSignal = TaskSignal.NONE,
    ): PlaneModel? {
        // Build index of remaining points for random sampling
        val activeIdx = ArrayList<Int>(remainingCount)
        for (i in points.indices) if (remaining[i]) activeIdx.add(i)

        var bestModel: PlaneModel? = null
        var bestCount = 0

        for (iter in 0 until maxIter) {
            signal.ensureActive()
            signal.onProgress(iter.toFloat() / maxIter, "RANSAC 迭代")
            // Random 3 points
            val i1 = activeIdx[Random.nextInt(activeIdx.size)]
            var i2: Int;
            var i3: Int
            do {
                i2 = activeIdx[Random.nextInt(activeIdx.size)]
            } while (i2 == i1)
            do {
                i3 = activeIdx[Random.nextInt(activeIdx.size)]
            } while (i3 == i1 || i3 == i2)

            val p1 = points[i1];
            val p2 = points[i2];
            val p3 = points[i3]

            val v12 = Vector3f(p2).sub(p1);
            val v13 = Vector3f(p3).sub(p1)
            val cross = Vector3f(v12).cross(v13)
            if (cross.length() < 1e-10f) continue
            val normal = cross.normalize()

            val d = -normal.dot(p1)
            val threshold2 = threshold * threshold

            // Count inliers
            val inliers = ArrayList<Int>()
            for (idx in activeIdx) {
                val p = points[idx]
                val dist2 = normal.dot(p) + d
                if (dist2 * dist2 <= threshold2) inliers.add(idx)
            }

            if (inliers.size > bestCount) {
                bestCount = inliers.size
                // Refine: recompute plane from ALL inliers using PCA
                val cx = inliers.map { points[it].x }.average().toFloat()
                val cy = inliers.map { points[it].y }.average().toFloat()
                val cz = inliers.map { points[it].z }.average().toFloat()

                var cov00 = 0f;
                var cov01 = 0f;
                var cov02 = 0f
                var cov11 = 0f;
                var cov12 = 0f;
                var cov22 = 0f
                for (idx in inliers) {
                    val p = points[idx]
                    val dx = p.x - cx;
                    val dy = p.y - cy;
                    val dz = p.z - cz
                    cov00 += dx * dx; cov01 += dx * dy; cov02 += dx * dz
                    cov11 += dy * dy; cov12 += dy * dz; cov22 += dz * dz
                }
                val n = inliers.size.toFloat()
                cov00 /= n; cov01 /= n; cov02 /= n; cov11 /= n; cov12 /= n; cov22 /= n

                // Smallest eigenvector of covariance = plane normal
                val refinedN = smallestEigenvector(cov00, cov01, cov02, cov11, cov12, cov22)
                val refinedD = -refinedN.dot(Vector3f(cx, cy, cz))

                bestModel = PlaneModel(refinedN, refinedD, inliers.toIntArray())
            }
        }

        return bestModel
    }

    /** Inverse power iteration for smallest eigenvector of 3×3 symmetric covariance. */
    private fun smallestEigenvector(
        c00: Float, c01: Float, c02: Float,
        c11: Float, c12: Float, c22: Float,
    ): Vector3f {
        // Compute trace and shift: A' = A - trace * I (negative semidef component)
        // Simpler: use direct formula for 3×3 smallest eigenvector
        // Power iteration on (C - 3*trace*I)^{-1}
        val trace = c00 + c11 + c22
        val s = trace * 3f

        // Build shifted matrix C - s*I (make smallest eigenvalue dominant)
        val s00 = c00 - s;
        val s11 = c11 - s;
        val s22 = c22 - s

        // Inverse power iteration
        var v = Vector3f(1f, 0f, 0f)
        for (iter in 0 until 15) {
            // Solve (C - sI) * w = v via Cramer's rule for 3×3
            val det = s00 * (s11 * s22 - c12 * c12) - c01 * (c01 * s22 - c12 * c02) + c02 * (c01 * c12 - s11 * c02)
            if (abs(det) < 1e-12f) break
            val invDet = 1f / det
            val wx =
                (v.x * (s11 * s22 - c12 * c12) + v.y * (c02 * c12 - c01 * s22) + v.z * (c01 * c12 - c02 * s11)) * invDet
            val wy =
                (v.x * (c02 * c12 - c01 * s22) + v.y * (s00 * s22 - c02 * c02) + v.z * (c01 * c02 - s00 * c12)) * invDet
            val wz =
                (v.x * (c01 * c12 - c02 * s11) + v.y * (c01 * c02 - s00 * c12) + v.z * (s00 * s11 - c01 * c01)) * invDet
            val w = Vector3f(wx, wy, wz)
            val len = w.length()
            if (len < 1e-10f) break
            v = w.div(len)
        }
        return v
    }
}
