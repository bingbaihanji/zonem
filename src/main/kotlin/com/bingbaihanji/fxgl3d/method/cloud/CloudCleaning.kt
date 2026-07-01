package com.bingbaihanji.fxgl3d.method.cloud

import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f
import kotlin.math.sqrt

/** 点云清洗操作：去重、合并接近点、离群点移除。 */
object CloudCleaning {

    /** 合并距离小于 epsilon 的顶点（保留第一个）。 */
    fun removeDuplicates(points: List<Vector3f>, epsilon: Float = 1e-6f): List<Vector3f> {
        if (points.isEmpty()) return points
        val kd = KdTree(points)
        val keep = BooleanArray(points.size) { true }
        // Mark duplicates first, then collect in one pass (avoid order-dependent bug)
        for (i in points.indices) {
            if (!keep[i]) continue
            for (idx in kd.radiusSearch(points[i], epsilon)) {
                if (idx != i) keep[idx] = false
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    /** 移除 K-NN 平均距离超过 [stddevMul] 倍标准差的离群点。 */
    fun removeOutliers(points: List<Vector3f>, kNeighbors: Int = 8, stddevMul: Float = 2.5f): List<Vector3f> {
        if (points.size < kNeighbors) return points
        val kd = KdTree(points)
        val avgDists = FloatArray(points.size)
        var sum = 0f

        for (i in points.indices) {
            val neighbors = kd.kNearest(points[i], kNeighbors)
            val avg = neighbors.map { sqrt(it.second) }.average().toFloat()
            avgDists[i] = avg; sum += avg
        }
        val mean = sum / points.size
        var variance = 0f
        for (d in avgDists) {
            val diff = d - mean; variance += diff * diff
        }
        variance /= points.size
        val threshold = mean + stddevMul * sqrt(variance)

        return points.filterIndexed { i, _ -> avgDists[i] <= threshold }
    }

    /** 半径滤波器：删除在半径 [radius] 内邻居数少于 [minNeighbors] 的点。 */
    fun radiusFilter(points: List<Vector3f>, radius: Float, minNeighbors: Int): List<Vector3f> {
        if (points.isEmpty()) return points
        val kd = KdTree(points)
        return points.filterIndexed { i, p ->
            kd.radiusSearch(p, radius).size >= minNeighbors
        }
    }
}
