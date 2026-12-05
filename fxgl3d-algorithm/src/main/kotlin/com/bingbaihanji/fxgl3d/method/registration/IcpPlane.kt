package com.bingbaihanji.fxgl3d.method.registration

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Point-to-Plane ICP 配准。
 * 误差最小化目标法线方向上的距离，比 point-to-point 收敛更快。
 */
object IcpPlane {

    data class ICPResult(
        val transform: Matrix4f,
        val rmse: Float,
        val iterations: Int,
        val converged: Boolean,
    )

    /**
     * @param source 源点云
     * @param target 目标点云
     * @param targetNormals 目标点云每点法线（须已归一化）
     * @param kernel 鲁棒核函数（null = 不加权）
     * @param maxIter 最大迭代次数
     * @param toler 收敛阈值
     * @param maxDist 对应点最大距离
     */
    fun align(
        source: List<Vector3f>,
        target: List<Vector3f>,
        targetNormals: List<Vector3f>,
        kernel: RobustKernel? = null,
        maxIter: Int = 60,
        toler: Float = 1e-5f,
        maxDist: Float = Float.POSITIVE_INFINITY,
        signal: TaskSignal = TaskSignal.NONE,
    ): ICPResult {
        require(target.size == targetNormals.size)

        val targetKd = KdTree(target)
        var transform = Matrix4f()
        var prevRmse = Float.MAX_VALUE

        for (iter in 0 until maxIter) {
            signal.ensureActive()
            signal.onProgress(iter.toFloat() / maxIter, "ICP 迭代")
            // Transform source points
            val tSrc = source.map { transform.transformPosition(Vector3f(it)) }

            // Find correspondences
            val correspondences = ArrayList<Pair<Vector3f, Vector3f>>()
            val corrNorms = ArrayList<Vector3f>()
            for (p in tSrc) {
                val (idx, dist) = targetKd.nearest(p) ?: continue
                if (sqrt(dist) > maxDist) continue
                correspondences.add(p to target[idx])
                corrNorms.add(targetNormals[idx])
            }
            if (correspondences.size < 6) break

            // Build 6×6 linear system A·Δx = b
            val A = Array(6) { FloatArray(6) }
            val b = FloatArray(6)
            var totalErr = 0f;
            var totalWeight = 0f

            for (ci in correspondences.indices) {
                val (sp, tp) = correspondences[ci]
                val n = corrNorms[ci]
                val d = tp.dot(n) - sp.dot(n)  // (tp - sp)·n, residual

                val w = kernel?.weight(d) ?: 1f
                if (w <= 0f) continue

                totalErr += w * d * d; totalWeight += w

                // Jacobian: J_omega = sp × n, J_t = n
                val J = floatArrayOf(
                    sp.y * n.z - sp.z * n.y, sp.z * n.x - sp.x * n.z, sp.x * n.y - sp.y * n.x,
                    n.x, n.y, n.z,
                )

                for (ri in 0..5) {
                    for (ci2 in ri..5) A[ri][ci2] += w * J[ri] * J[ci2]
                    b[ri] += w * J[ri] * d
                }
            }

            // Mirror upper triangle
            for (ri in 0..5) for (cj in 0 until ri) A[ri][cj] = A[cj][ri]

            // Solve 6×6 using Cholesky (A is SPD for point-to-plane with enough non-coplanar correspondences)
            val dx = solveCholesky6x6(A, b) ?: break

            val omega = Vector3f(dx[0], dx[1], dx[2])
            val dt = Vector3f(dx[3], dx[4], dx[5])
            val theta = omega.length()

            // Update transform: T = ΔT * T
            if (theta > 1e-10f) {
                val axis = omega.div(theta)
                val c = cos(theta);
                val s = sin(theta);
                val t = 1f - c
                val rx = Matrix4f(
                    t * axis.x * axis.x + c, t * axis.x * axis.y - s * axis.z, t * axis.x * axis.z + s * axis.y, 0f,
                    t * axis.x * axis.y + s * axis.z, t * axis.y * axis.y + c, t * axis.y * axis.z - s * axis.x, 0f,
                    t * axis.x * axis.z - s * axis.y, t * axis.y * axis.z + s * axis.x, t * axis.z * axis.z + c, 0f,
                    0f, 0f, 0f, 1f,
                )
                val deltaT = Matrix4f().translate(dt).mul(rx)
                transform = Matrix4f(deltaT).mul(transform)
            } else {
                transform = Matrix4f().translate(dt).mul(transform)
            }

            val rmse = if (totalWeight > 0f) sqrt(totalErr / totalWeight) else 0f
            if (abs(rmse - prevRmse) < toler) return ICPResult(transform, rmse, iter + 1, true)
            prevRmse = rmse
        }
        return ICPResult(transform, prevRmse, maxIter, false)
    }

    /** Solve 6×6 symmetric positive-definite system via Cholesky decomposition. */
    private fun solveCholesky6x6(A: Array<FloatArray>, b: FloatArray): FloatArray? {
        val L = Array(6) { FloatArray(6) }
        for (i in 0..5) {
            for (j in 0..i) {
                var sum = A[i][j]
                for (k in 0 until j) sum -= L[i][k] * L[j][k]
                if (i == j) {
                    if (sum <= 1e-12f) return null
                    L[i][j] = sqrt(sum)
                } else {
                    L[i][j] = sum / L[j][j]
                }
            }
        }
        // Forward substitution L·y = b
        val y = FloatArray(6)
        for (i in 0..5) {
            var sum = b[i]
            for (j in 0 until i) sum -= L[i][j] * y[j]
            y[i] = sum / L[i][i]
        }
        // Back substitution L^T·x = y
        val x = FloatArray(6)
        for (i in 5 downTo 0) {
            var sum = y[i]
            for (j in i + 1..5) sum -= L[j][i] * x[j]
            x[i] = sum / L[i][i]
        }
        return x
    }
}
