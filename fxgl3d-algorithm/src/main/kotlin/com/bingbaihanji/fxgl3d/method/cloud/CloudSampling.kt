package com.bingbaihanji.fxgl3d.method.cloud

import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f
import kotlin.random.Random

/** 点云采样算法（Poisson Disk、体素降采样、随机采样）。 */
object CloudSampling {

    /** 随机下采样到 [targetCount] 个点。 */
    fun randomSample(points: List<Vector3f>, targetCount: Int): List<Vector3f> {
        if (points.size <= targetCount) return points.toList()
        val indices = points.indices.shuffled(Random).take(targetCount).toSet()
        return points.filterIndexed { i, _ -> i in indices }
    }

    /** 体素网格降采样：将空间划分为体素，每个体素取质心。 */
    fun voxelGridSample(points: List<Vector3f>, voxelSize: Float): List<Vector3f> {
        if (points.isEmpty()) return points
        val grid = mutableMapOf<Triple<Int, Int, Int>, MutableList<Vector3f>>()
        for (p in points) {
            val key = Triple(
                (p.x / voxelSize).toInt(),
                (p.y / voxelSize).toInt(),
                (p.z / voxelSize).toInt()
            )
            grid.getOrPut(key) { mutableListOf() }.add(Vector3f(p))
        }
        return grid.values.map { voxel ->
            val c = Vector3f()
            voxel.forEach { c.add(it) }
            c.div(voxel.size.toFloat())
        }
    }

    /**
     * 简化的 Poisson Disk 采样。
     * 随机选取种子点，排除半径内的其它点，迭代直到遍历完所有候选。
     */
    fun poissonDiskSample(points: List<Vector3f>, minDistance: Float, seedCount: Int = 30): List<Vector3f> {
        if (points.isEmpty()) return points
        if (points.size <= seedCount) return points.toList()

        val kd = KdTree(points)
        val selected = BooleanArray(points.size)
        val result = mutableListOf<Vector3f>()

        // Randomly order indices
        val indices = points.indices.toList().shuffled(Random)

        for (i in indices) {
            if (selected[i]) continue
            result.add(points[i])
            selected[i] = true
            // Exclude neighbors within minDistance
            val neighbors = kd.radiusSearch(points[i], minDistance)
            for (n in neighbors) selected[n] = true
        }
        return result
    }
}
