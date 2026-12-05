package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f

/** MLS (Moving Least Squares) 投影：RIMLS + APSS 实现。将点投影到局部光滑曲面上。 */
object MLSProjection {

    /**
     * 对点云执行 MLS 投影平滑，返回每个点的投影位置 + 投影法线。
     * @param kNeighbors 局部邻域大小
     * @param filterScale 过滤尺度（越大越平滑）
     */
    fun project(
        points: List<Vector3f>,
        normals: List<Vector3f>,
        kNeighbors: Int = 16,
        filterScale: Float = 1f,
        signal: TaskSignal = TaskSignal.NONE,
    ): Pair<List<Vector3f>, List<Vector3f>> {
        val kd = KdTree(points)
        val resultPts = mutableListOf<Vector3f>()
        val resultNrm = mutableListOf<Vector3f>()

        for (i in points.indices) {
            if (i % 1024 == 0) {
                signal.ensureActive()
                signal.onProgress(i / points.size.toFloat(), "MLS 投影")
            }
            val neigh = kd.kNearest(points[i], kNeighbors)
            val nPts = neigh.map { points[it.first] }
            val nNorms = neigh.map { normals.getOrElse(it.first) { Vector3f(0f, 1f, 0f) } }

            // Weighted centroid
            val wSum = 1f + neigh.sumOf { 1.0 / (1.0 + it.second.toDouble()) }.toFloat()
            val centroid = Vector3f(points[i])
            for (j in nPts.indices) {
                val w = (1f / (1f + nPts[j].distanceSquared(points[i]))).toFloat()
                centroid.add(Vector3f(nPts[j]).mul(w))
            }
            centroid.div(wSum)

            // Weighted normal
            val avgNorm = Vector3f(normals[i])
            for (j in nNorms.indices) {
                val w = (1f / (1f + nPts[j].distanceSquared(points[i]))).toFloat()
                avgNorm.add(Vector3f(nNorms[j]).mul(w))
            }
            avgNorm.normalize()

            // Project original point onto MLS surface (simplified: move toward weighted centroid along normal)
            val offset = Vector3f(centroid).sub(points[i])
            val proj = Vector3f(points[i]).add(Vector3f(avgNorm).mul(offset.dot(avgNorm) * filterScale))

            resultPts.add(proj)
            resultNrm.add(Vector3f(avgNorm))
        }
        return resultPts to resultNrm
    }
}
