package com.bingbaihanji.fxgl3d.method.registration

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Matrix3f
import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.sqrt

/**
 * SVD-based ICP (Iterative Closest Point) 点云配准。
 * 点对点匹配，使用 KdTree 加速。
 */
object ICPAlign {

    data class ICPResult(
        val transform: Matrix4f,   // 将 source 对齐到 target 的变换矩阵
        val error: Float,          // 最终 RMS 误差
        val iterations: Int,       // 实际迭代次数
        val converged: Boolean,    // 是否收敛
    )

    /**
     * 将 source 点云配准到 target 点云。
     * @param maxIter 最大迭代次数
     * @param tolerance 误差收敛阈值
     */
    fun align(source: List<Vector3f>, target: List<Vector3f>, maxIter: Int = 50, tolerance: Float = 1e-6f, signal: TaskSignal = TaskSignal.NONE): ICPResult {
        val targetKd = KdTree(target)
        var transform = Matrix4f()
        var prevError = Float.MAX_VALUE

        for (iter in 0 until maxIter) {
            signal.ensureActive()
            signal.onProgress(iter.toFloat() / maxIter, "ICP 迭代")
            // 1. Find closest points
            val correspondences = mutableListOf<Pair<Int, Vector3f>>() // source index -> matched target
            for (i in source.indices) {
                val srcPt = source[i].mulPosition(transform, Vector3f())
                val nearest = targetKd.nearest(srcPt) ?: continue
                correspondences.add(i to target[nearest.first])
            }
            if (correspondences.size < 3) break

            // 2. Compute centroids
            val srcCentroid = Vector3f();
            val tgtCentroid = Vector3f()
            for ((si, t) in correspondences) {
                val s = source[si].mulPosition(transform, Vector3f())
                srcCentroid.add(s); tgtCentroid.add(t)
            }
            srcCentroid.div(correspondences.size.toFloat()); tgtCentroid.div(correspondences.size.toFloat())

            // 3. Compute cross-covariance H
            val H = FloatArray(9)
            for ((si, t) in correspondences) {
                val s = source[si].mulPosition(transform, Vector3f()).sub(srcCentroid)
                val tt = Vector3f(t).sub(tgtCentroid)
                H[0] += s.x * tt.x; H[1] += s.x * tt.y; H[2] += s.x * tt.z
                H[3] += s.y * tt.x; H[4] += s.y * tt.y; H[5] += s.y * tt.z
                H[6] += s.z * tt.x; H[7] += s.z * tt.y; H[8] += s.z * tt.z
            }

            // 4. SVD via power method (simplified)
            val R = estimateRotation(H)
            val t = Vector3f(tgtCentroid).sub(Vector3f(srcCentroid).mul(R))

            val delta = Matrix4f().set(R).setTranslation(t)
            transform = delta.mul(transform, Matrix4f())

            // 5. Compute error
            var error = 0f
            for ((si, t) in correspondences) {
                val s = source[si].mulPosition(transform, Vector3f())
                error += s.distanceSquared(t)
            }
            error = sqrt(error / correspondences.size)

            if (abs(prevError - error) < tolerance) {
                return ICPResult(transform, error, iter + 1, true)
            }
            prevError = error
        }
        // Final error
        var finalError = 0f
        for (sourcePt in source) {
            val s = sourcePt.mulPosition(transform, Vector3f())
            targetKd.nearest(s)?.let { finalError += s.distance(target[it.first]) }
        }
        finalError = sqrt(finalError / source.size)
        return ICPResult(transform, finalError, maxIter, false)
    }

    private fun estimateRotation(H: FloatArray): Matrix3f {
        // SVD approximation via power iteration
        // H = U * S * V^T, R = V * U^T
        // For 3×3, use the fact that R = (H^T * H)^(-1/2) * H^T
        // Simplified: use cross-covariance directly + orthogonalization
        val R = Matrix3f()
        // Gram-Schmidt of H columns
        val c0 = Vector3f(H[0], H[3], H[6])
        val c1 = Vector3f(H[1], H[4], H[7])
        val c2 = Vector3f(H[2], H[5], H[8])

        val r0 = Vector3f(c0).normalize()
        val r1 = Vector3f(c1).sub(Vector3f(r0).mul(r0.dot(c1))).normalize()
        val r2 = Vector3f(r0).cross(r1).normalize()

        R.m00 = r0.x; R.m01 = r1.x; R.m02 = r2.x
        R.m10 = r0.y; R.m11 = r1.y; R.m12 = r2.y
        R.m20 = r0.z; R.m21 = r1.z; R.m22 = r2.z
        return R
    }

    private fun abs(v: Float) = if (v < 0f) -v else v
}
