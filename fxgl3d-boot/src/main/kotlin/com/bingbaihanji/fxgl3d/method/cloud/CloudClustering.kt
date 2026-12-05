package com.bingbaihanji.fxgl3d.method.cloud

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f

/** 点云聚类操作：DBSCAN。 */
object CloudClustering {

    /** DBSCAN 密度聚类。返回各簇的原始点下标列表，以及噪声点下标。 */
    fun dbscan(
        points: List<Vector3f>,
        eps: Float,
        minPts: Int = 10,
        signal: TaskSignal = TaskSignal.NONE,
    ): Pair<List<IntArray>, IntArray> {
        if (points.isEmpty()) return Pair(emptyList(), IntArray(0))

        val kd = KdTree(points)
        val labels = IntArray(points.size) { -1 } // -1=未访问, -2=噪声
        var clusterId = 0

        for (i in points.indices) {
            if (i % 1024 == 0) {
                signal.ensureActive()
                signal.onProgress(i / points.size.toFloat(), "DBSCAN")
            }
            if (labels[i] != -1) continue

            val neighbors = kd.radiusSearch(points[i], eps)
            if (neighbors.size < minPts) {
                labels[i] = -2 // 噪声
                continue
            }

            // 新簇
            labels[i] = clusterId
            val seeds = ArrayDeque<Int>()
            for (n in neighbors) {
                if (n != i) {
                    labels[n] = clusterId
                    seeds.add(n)
                }
            }

            while (seeds.isNotEmpty()) {
                val q = seeds.removeFirst()
                val qNeighbors = kd.radiusSearch(points[q], eps)
                if (qNeighbors.size >= minPts) {
                    for (n in qNeighbors) {
                        when {
                            labels[n] == -1 -> { // 未访问点
                                labels[n] = clusterId
                                seeds.add(n)
                            }

                            labels[n] == -2 -> { // 噪声点升级为核心点
                                labels[n] = clusterId
                            }
                        }
                    }
                }
            }
            clusterId++
        }

        val clusters = ArrayList<IntArray>()
        for (c in 0 until clusterId) {
            val members = points.indices.filter { labels[it] == c }.toIntArray()
            if (members.isNotEmpty()) clusters.add(members)
        }
        val noise = points.indices.filter { labels[it] == -2 }.toIntArray()
        return Pair(clusters, noise)
    }
}
