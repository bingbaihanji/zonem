package com.bingbaihanji.fxgl3d.method.cloud

import org.joml.Vector3f

/**
 * 点云八叉树：把点索引按空间递归划分，用于大点云的 LOD 代表点抽样。
 * 每个叶节点保留原始点索引，抽样时取各节点中离节点质心最近的点，
 * 保证抽样结果在空间上均匀分布（优于随机抽样）。
 */
class PointCloudOctree(
    points: List<Vector3f>,
    private val maxPointsPerLeaf: Int = 256,
    private val maxDepth: Int = 12,
) {
    private class Node(
        val depth: Int,
        val indices: MutableList<Int>,
        val min: Vector3f,
        val max: Vector3f,
    ) {
        val children = arrayOfNulls<Node>(8)
        var centroid: Vector3f? = null

        val isLeaf: Boolean get() = children[0] == null
    }

    private val points: List<Vector3f> = points
    private val root: Node

    /** 每个深度层的节点列表（惰性构建时填充） */
    private val levels = mutableMapOf<Int, MutableList<Node>>()

    init {
        require(points.isNotEmpty()) { "PointCloudOctree: empty point cloud" }
        val min = Vector3f(points[0])
        val max = Vector3f(points[0])
        for (p in points) {
            min.min(p)
            max.max(p)
        }
        // 避免退化包围盒导致除零
        max.x = maxOf(max.x, min.x + 1e-6f)
        max.y = maxOf(max.y, min.y + 1e-6f)
        max.z = maxOf(max.z, min.z + 1e-6f)
        root = Node(0, points.indices.toMutableList(), min, max)
        levels.getOrPut(0) { mutableListOf() }.add(root)
        split(root)
    }

    private fun split(node: Node) {
        if (node.indices.size <= maxPointsPerLeaf || node.depth >= maxDepth) return
        val center = Vector3f(node.min).add(node.max).mul(0.5f)
        val buckets = Array(8) { mutableListOf<Int>() }
        for (i in node.indices) {
            val p = points[i]
            val oct = (if (p.x >= center.x) 1 else 0) or
                    (if (p.y >= center.y) 2 else 0) or
                    (if (p.z >= center.z) 4 else 0)
            buckets[oct].add(i)
        }
        // 所有点落在同一子节点时不继续细分，避免无意义递归
        if (buckets.count { it.isNotEmpty() } <= 1) return

        val level = levels.getOrPut(node.depth + 1) { mutableListOf() }
        for (oct in 0 until 8) {
            if (buckets[oct].isEmpty()) continue
            val cMin = Vector3f(
                if (oct and 1 != 0) center.x else node.min.x,
                if (oct and 2 != 0) center.y else node.min.y,
                if (oct and 4 != 0) center.z else node.min.z,
            )
            val cMax = Vector3f(
                if (oct and 1 != 0) node.max.x else center.x,
                if (oct and 2 != 0) node.max.y else center.y,
                if (oct and 4 != 0) node.max.z else center.z,
            )
            val child = Node(node.depth + 1, buckets[oct], cMin, cMax)
            node.children[oct] = child
            level.add(child)
        }
        for (child in node.children) {
            if (child != null) split(child)
        }
    }

    /** 节点代表点：离节点质心最近的原始点索引 */
    private fun representative(node: Node): Int {
        var centroid = node.centroid
        if (centroid == null) {
            centroid = Vector3f()
            for (i in node.indices) centroid.add(points[i])
            centroid.div(node.indices.size.toFloat())
            node.centroid = centroid
        }
        var best = node.indices[0]
        var bestDist = Float.MAX_VALUE
        for (i in node.indices) {
            val d = points[i].distanceSquared(centroid)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    /**
     * 按目标点数抽代表点，返回的索引指向原始点数组。
     *
     * 当最细层节点数已经多于目标时，选择节点数最接近 [targetCount] 的较粗深度层，
     * 每个节点贡献一个代表点；当最细层节点数不足目标（大点云的常见情况）时，
     * 在每个叶节点内按点数比例抽样以逼近目标点数 —— 这样不同目标比例会得到
     * 不同数量的 LOD，而不是全部塌缩到同一粗粒度。
     */
    fun sampleRepresentatives(targetCount: Int): IntArray {
        if (targetCount <= 0) return IntArray(0)
        val total = points.size
        if (targetCount >= total) return points.indices.toList().toIntArray()

        val finestDepth = levels.keys.maxOrNull() ?: return intArrayOf(0)
        val finest = levels[finestDepth] ?: return intArrayOf(0)

        val result = mutableListOf<Int>()
        if (finest.size <= targetCount) {
            // 叶内按比例抽样，逼近目标点数
            val ratio = targetCount.toDouble() / total
            for (node in finest) {
                val take = maxOf(1, (node.indices.size * ratio).toInt()).coerceAtMost(node.indices.size)
                sampleNode(node, take, result)
            }
        } else {
            // 目标比最细层更粗：选节点数最接近目标的深度层，每节点一个代表点
            var bestDepth = 0
            for ((depth, nodes) in levels) {
                if (nodes.size <= targetCount && depth > bestDepth) bestDepth = depth
            }
            val nodes = levels[bestDepth] ?: return intArrayOf(0)
            for (node in nodes) result.add(representative(node))
        }
        return result.toIntArray()
    }

    /** 从单个节点中均匀抽取 [take] 个代表点（保证包含离质心最近的点） */
    private fun sampleNode(node: Node, take: Int, out: MutableList<Int>) {
        val n = node.indices.size
        if (take >= n) {
            out.addAll(node.indices)
            return
        }
        if (take == 1) {
            out.add(representative(node))
            return
        }
        out.add(representative(node))
        val step = (n - 1).toDouble() / (take - 1)
        for (k in 1 until take) {
            out.add(node.indices[(k * step).toInt().coerceIn(0, n - 1)])
        }
    }
}
