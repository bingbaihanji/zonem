package com.bingbaihanji.fxgl3d.method.feature

import com.bingbaihanji.fxgl3d.method.common.KdTree
import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import org.joml.Vector3f
import java.util.*

object PointCloudNormals {

    /** PCA 法线估计。使用逆幂迭代求协方差矩阵最小特征向量。
     * 逐点估计阶段多线程并行（KdTree 查询为只读，线程安全）；方向一致化保持串行。 */
    fun estimateNormals(
        points: List<Vector3f>,
        kNeighbors: Int = 16,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<Vector3f> {
        if (points.size < 3) return points.map { Vector3f(0f, 1f, 0f) }
        val kd = KdTree(points)
        val arr = arrayOfNulls<Vector3f>(points.size)

        // 分块并行：块边界检查取消（parallel forEach 内抛检查异常不可靠），进度按块推进
        for (chunkStart in points.indices step 4096) {
        signal.ensureActive()
        val chunkEnd = minOf(chunkStart + 4096, points.size)
        java.util.stream.IntStream.range(chunkStart, chunkEnd).parallel().forEach { i ->
            val p = points[i]
            val neighbors = kd.kNearest(p, kNeighbors)
            if (neighbors.size < 3) {
                arr[i] = Vector3f(0f, 1f, 0f)
                return@forEach
            }

            val centroid = Vector3f()
            for ((idx, _) in neighbors) centroid.add(points[idx])
            centroid.div(neighbors.size.toFloat())

            // 3×3 covariance
            val cov = FloatArray(9)
            for ((idx, _) in neighbors) {
                val d = Vector3f(points[idx]).sub(centroid)
                cov[0] += d.x * d.x; cov[1] += d.x * d.y; cov[2] += d.x * d.z
                cov[3] = cov[1]; cov[4] += d.y * d.y; cov[5] += d.y * d.z
                cov[6] = cov[2]; cov[7] = cov[5]; cov[8] += d.z * d.z
            }
            val n = neighbors.size.toFloat()
            for (j in cov.indices) cov[j] /= n

            // Shifted inverse power iteration for smallest eigenvector
            // Shift by trace (sum of eigenvalues) to make smallest become dominant
            val trace = cov[0] + cov[4] + cov[8]
            val shift = FloatArray(9)
            for (j in 0 until 9) shift[j] = if (j % 4 == 0) cov[j] - trace else cov[j]

            val nrm = smallestEigenVector(shift)
            arr[i] = nrm.normalize()
        }
            signal.onProgress(chunkEnd / points.size.toFloat(), "估算法线")
        }

        val normals = arr.map { it ?: Vector3f(0f, 1f, 0f) }.toMutableList()
        orientConsistently(normals, points, kd, signal)
        return normals
    }


    /**
     * Jacobi 特征分解。
     *
     * 返回协方差矩阵最小特征值对应的特征向量，
     * 即局部曲面的法线方向。
     */
    private fun smallestEigenVector(cov: FloatArray): Vector3f {
        val a = cov.copyOf()

        val v = FloatArray(9)
        v[0] = 1f
        v[4] = 1f
        v[8] = 1f

        repeat(20) {
            var p = 0
            var q = 1
            var max = kotlin.math.abs(a[1])

            val pairs = intArrayOf(
                0, 1,
                0, 2,
                1, 2
            )

            for (i in pairs.indices step 2) {
                val r = pairs[i]
                val c = pairs[i + 1]
                val value = kotlin.math.abs(a[r * 3 + c])
                if (value > max) {
                    max = value
                    p = r
                    q = c
                }
            }

            if (max < 1e-6f)
                return@repeat

            val app = a[p * 3 + p]
            val aqq = a[q * 3 + q]
            val apq = a[p * 3 + q]

            val phi =
                0.5f * kotlin.math.atan2(
                    2f * apq,
                    aqq - app
                )

            val c = kotlin.math.cos(phi)
            val s = kotlin.math.sin(phi)

            for (k in 0 until 3) {
                val aik = a[p * 3 + k]
                val aqk = a[q * 3 + k]

                a[p * 3 + k] =
                    (c * aik - s * aqk).toFloat()

                a[q * 3 + k] =
                    (s * aik + c * aqk).toFloat()
            }

            for (k in 0 until 3) {
                val akp = a[k * 3 + p]
                val akq = a[k * 3 + q]

                a[k * 3 + p] =
                    (c * akp - s * akq).toFloat()

                a[k * 3 + q] =
                    (s * akp + c * akq).toFloat()
            }

            for (k in 0 until 3) {
                val vip = v[k * 3 + p]
                val viq = v[k * 3 + q]

                v[k * 3 + p] =
                    (c * vip - s * viq).toFloat()

                v[k * 3 + q] =
                    (s * vip + c * viq).toFloat()
            }
        }

        val d0 = a[0]
        val d1 = a[4]
        val d2 = a[8]

        val minIdx =
            if (d0 <= d1 && d0 <= d2)
                0
            else if (d1 <= d2)
                1
            else
                2

        return Vector3f(
            v[minIdx],
            v[3 + minIdx],
            v[6 + minIdx]
        ).normalize()
    }

    /** MST 贪心传播一致法线方向，种子点以朝外方向为准。 */
    private fun orientConsistently(
        normals: MutableList<Vector3f>,
        points: List<Vector3f>,
        kd: KdTree,
        signal: TaskSignal = TaskSignal.NONE,
    ) {
        val centroid = Vector3f()
        for (p in points) centroid.add(p)
        centroid.div(points.size.toFloat())

        val visited = BooleanArray(points.size)

        for (seed in points.indices) {
            if (seed % 4096 == 0) {
                signal.ensureActive()
                signal.onProgress(seed / points.size.toFloat(), "方向一致化")
            }
            if (visited[seed]) continue

            // 每个连通分量的种子：法线朝外（背离重心）
            val outDir = Vector3f(points[seed]).sub(centroid)
            if (outDir.lengthSquared() > 1e-12f && normals[seed].dot(outDir) < 0f) {
                normals[seed].mul(-1f)
            }

            val queue = ArrayDeque<Int>()
            queue.add(seed)
            visited[seed] = true

            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()

                for ((idx, _) in kd.kNearest(points[cur], 16)) {
                    if (idx == cur) continue

                    if (!visited[idx]) {
                        if (normals[cur].dot(normals[idx]) < 0f) {
                            normals[idx].mul(-1f)
                        }
                        visited[idx] = true
                        queue.addLast(idx)
                    }
                }
            }
        }
    }

    fun smoothNormals(
        points: List<Vector3f>,
        normals: List<Vector3f>,
        kNeighbors: Int = 8,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<Vector3f> {
        if (points.size < 2) return normals.toList()
        val kd = KdTree(points)
        val arr = arrayOfNulls<Vector3f>(points.size)
        // 分块并行：块边界检查取消，进度按块推进
        for (chunkStart in points.indices step 4096) {
        signal.ensureActive()
        val chunkEnd = minOf(chunkStart + 4096, points.size)
        java.util.stream.IntStream.range(chunkStart, chunkEnd).parallel().forEach { i ->
            val smoothed = Vector3f(normals[i])
            for ((idx, _) in kd.kNearest(points[i], kNeighbors)) {
                if (normals[idx].dot(smoothed) > 0f) smoothed.add(normals[idx])
                else smoothed.sub(normals[idx])
            }
            arr[i] = smoothed.normalize()
        }
            signal.onProgress(chunkEnd / points.size.toFloat(), "法线平滑")
        }
        return arr.map { it ?: Vector3f(0f, 1f, 0f) }
    }
}
