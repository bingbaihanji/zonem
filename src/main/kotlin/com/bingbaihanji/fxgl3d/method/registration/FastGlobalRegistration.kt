package com.bingbaihanji.fxgl3d.method.registration

import com.bingbaihanji.fxgl3d.method.common.KdTree
import com.bingbaihanji.fxgl3d.method.feature.FpfhFeature
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 快速全局配准（Zhou et al. 2016 简化版）。
 * 用 FPFH 特征 + 互近邻匹配 + Tukey 鲁棒优化获得粗略对齐。
 * 结果可传给 IcpPlane 精修。
 */
object FastGlobalRegistration {

    data class FGRResult(val transform: Matrix4f, val rmse: Float, val correspondences: Int)

    /**
     * @param source 源点云
     * @param target 目标点云
     * @param sourceNormals 源法线
     * @param targetNormals 目标法线
     * @param voxelSize 体素尺寸用于特征匹配加速
     */
    fun register(
        source: List<Vector3f>,
        target: List<Vector3f>,
        sourceNormals: List<Vector3f>,
        targetNormals: List<Vector3f>,
        voxelSize: Float = 0.1f,
    ): FGRResult {
        require(source.size >= 10 && target.size >= 10) { "Need ≥10 points each" }

        // Compute FPFH features
        val srcFpfh = FpfhFeature.compute(source, sourceNormals)
        val tgtFpfh = FpfhFeature.compute(target, targetNormals)

        // Build target feature index for fast matching
        val tgtKd = KdTree(target)

        // Find mutual nearest neighbor correspondences in feature space
        val correspondences = findMutualMatches(source, target, srcFpfh, tgtFpfh, voxelSize)
        if (correspondences.size < 6) {
            // Fallback: use geometric nearest neighbor directly
            val fallback = findGeometricCorrespondences(source, target, tgtKd, 6)
            if (fallback.size < 6) return FGRResult(Matrix4f(), 0f, 0)
            return optimizeTransform(source, target, fallback)
        }

        return optimizeTransform(source, target, correspondences)
    }

    private fun findMutualMatches(
        source: List<Vector3f>, target: List<Vector3f>,
        srcFpfh: Array<FloatArray>, tgtFpfh: Array<FloatArray>,
        voxelSize: Float,
    ): List<Pair<Int, Int>> {
        // Use voxel grid to speed up feature matching
        val voxelMap = HashMap<Long, MutableList<Int>>()
        val invVoxel = 1f / voxelSize

        // Voxel hashing: use floor() for correct negative coordinate handling
        fun voxelKey(px: Float, py: Float, pz: Float, dx: Int = 0, dy: Int = 0, dz: Int = 0): Long =
            ((floor(px * invVoxel).toLong() + dx) and 0xFFFF) or
                    (((floor(py * invVoxel).toLong() + dy) and 0xFFFF) shl 16) or
                    (((floor(pz * invVoxel).toLong() + dz) and 0xFFFF) shl 32)

        for (j in target.indices) {
            val p = target[j]
            voxelMap.getOrPut(voxelKey(p.x, p.y, p.z)) { ArrayList<Int>(4) }.add(j)
        }

        val matches = ArrayList<Pair<Int, Int>>()
        for (i in source.indices) {
            val p = source[i]
            var bestDist = Float.MAX_VALUE;
            var bestJ = -1
            for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
                val nKey = voxelKey(p.x, p.y, p.z, dx, dy, dz)
                for (j in voxelMap[nKey] ?: continue) {
                    val d = FpfhFeature.distance(srcFpfh[i], tgtFpfh[j])
                    if (d < bestDist) {
                        bestDist = d; bestJ = j
                    }
                }
            }

            // Mutual check
            if (bestJ >= 0) {
                var backBest = -1;
                var backMinDist = Float.MAX_VALUE
                for (si in source.indices) {
                    val dist = FpfhFeature.distance(tgtFpfh[bestJ], srcFpfh[si])
                    if (dist < backMinDist) {
                        backMinDist = dist; backBest = si
                    }
                }
                if (backBest == i && bestDist < 0.5f) matches.add(i to bestJ)
            }
        }

        // If too few feature matches, use geometry-based
        return if (matches.size >= 6) matches else emptyList()
    }

    private fun findGeometricCorrespondences(
        source: List<Vector3f>, target: List<Vector3f>,
        targetKd: KdTree, minCount: Int,
    ): List<Pair<Int, Int>> {
        val result = ArrayList<Pair<Int, Int>>()
        val sample = if (source.size <= 200) source.indices.toList()
        else List(200) { Random.nextInt(source.size) }
        for (i in sample) {
            val (tgtIdx, _) = targetKd.nearest(source[i]) ?: continue
            result.add(i to tgtIdx)
        }
        return result
    }

    private fun optimizeTransform(
        source: List<Vector3f>, target: List<Vector3f>,
        correspondences: List<Pair<Int, Int>>,
    ): FGRResult {
        var transform = Matrix4f()

        // Graduated Non-Convexity schedule for Tukey k parameter
        val kSchedule = floatArrayOf(0.5f, 0.25f, 0.1f, 0.05f, 0.02f)
        var bestRmse = Float.MAX_VALUE

        for (k in kSchedule) {
            val kernel = TukeyKernel(k)
            for (iter in 0..30) {
                val A = Array(6) { FloatArray(6) }
                val b = FloatArray(6)

                var totalWeight = 0f;
                var totalErr = 0f
                for ((si, ti) in correspondences) {
                    val sp = transform.transformPosition(Vector3f(source[si]))
                    val tp = target[ti]
                    val ex = sp.x - tp.x;
                    val ey = sp.y - tp.y;
                    val ez = sp.z - tp.z
                    val r = sqrt(ex * ex + ey * ey + ez * ez)
                    val w = kernel.weight(r)
                    if (w <= 0f) continue

                    totalWeight += w
                    totalErr += w * r

                    // Jacobian for point-to-point Gauss-Newton
                    // J = [-I_3 | [sp]×]  for Δ action on the right
                    // Actually we minimize ||T(p) - q||² with small update Δ:
                    // residual = p + ω×p + t - q
                    // J_ω = -[p]×, J_t = I
                    val J = floatArrayOf(
                        0f, sp.z, -sp.y, 1f, 0f, 0f,
                        -sp.z, 0f, sp.x, 0f, 1f, 0f,
                        sp.y, -sp.x, 0f, 0f, 0f, 1f,
                    )
                    val rhs = floatArrayOf(-ex, -ey, -ez)

                    for (rIdx in 0..2) {
                        val wRhs = w * rhs[rIdx]
                        for (cIdx in 0..5) {
                            for (r2Idx in 0..5) {
                                A[cIdx][r2Idx] += w * J[rIdx * 6 + cIdx] * J[rIdx * 6 + r2Idx]
                            }
                        }
                        for (cIdx in 0..5) b[cIdx] += J[rIdx * 6 + cIdx] * wRhs
                    }
                }
                if (totalWeight < 1f) break

                val dx = solve6x6(A, b) ?: break
                val omega = Vector3f(dx[0], dx[1], dx[2])
                val dt = Vector3f(dx[3], dx[4], dx[5])
                val theta = omega.length()

                val deltaT: Matrix4f = if (theta > 1e-10f) {
                    val axis = omega.div(theta)
                    Matrix4f().translate(dt).mul(Matrix4f().rotate(theta, axis))
                } else {
                    Matrix4f().translate(dt)
                }
                transform = Matrix4f(deltaT).mul(transform)

                val rmse = if (totalWeight > 0f) totalErr / totalWeight else 0f
                if (rmse < bestRmse) bestRmse = rmse
                if (theta < 1e-6f && dt.length() < 1e-6f) break
            }
        }

        return FGRResult(transform, bestRmse, correspondences.size)
    }

    private fun solve6x6(A: Array<FloatArray>, b: FloatArray): FloatArray? {
        val L = Array(6) { FloatArray(6) }
        for (i in 0..5) {
            for (j in 0..i) {
                var sum = A[i][j]
                for (k in 0 until j) sum -= L[i][k] * L[j][k]
                if (i == j) {
                    if (sum <= 1e-12f) sum = 1e-6f  // regularization
                    L[i][j] = sqrt(sum)
                } else {
                    L[i][j] = sum / L[j][j]
                }
            }
        }
        val y = FloatArray(6)
        for (i in 0..5) {
            var s = b[i]; for (j in 0 until i) s -= L[i][j] * y[j]; y[i] = s / L[i][i]
        }
        val x = FloatArray(6)
        for (i in 5 downTo 0) {
            var s = y[i]; for (j in i + 1..5) s -= L[j][i] * x[j]; x[i] = s / L[i][i]
        }
        return x
    }
}
