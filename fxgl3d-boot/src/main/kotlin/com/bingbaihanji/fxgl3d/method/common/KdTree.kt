package com.bingbaihanji.fxgl3d.method.common

import org.joml.Vector3f
import java.util.*

/** 简单 KD-Tree 实现，用于点云空间查询（K-NN 和半径搜索）。 */
class KdTree(points: List<Vector3f>) {

    private data class Node(
        val point: Vector3f,
        val index: Int,
        val splitDim: Int,
        var left: Node? = null,
        var right: Node? = null,
    )

    private var root: Node? = null

    init {
        if (points.isNotEmpty()) {
            val indexed = points.mapIndexed { i, p -> p to i }
            root = build(indexed, 0)
        }
    }

    private fun build(points: List<Pair<Vector3f, Int>>, depth: Int): Node? {
        if (points.isEmpty()) return null
        val dim = depth % 3
        val sorted = points.sortedBy {
            when (dim) {
                0 -> it.first.x; 1 -> it.first.y; else -> it.first.z
            }
        }
        val median = sorted.size / 2
        return Node(
            sorted[median].first, sorted[median].second, dim,
            left = build(sorted.take(median), depth + 1),
            right = build(sorted.drop(median + 1), depth + 1)
        )
    }

    /**
     * 查找距离 [query] 最近的 [k] 个邻域点，返回 (index, 距离平方) 列表（按距离平方升序）。
     * 注意：第二分量是距离的平方，使用真距离请自行开方。
     */
    fun kNearest(query: Vector3f, k: Int): List<Pair<Int, Float>> {
        if (k <= 0 || root == null) return emptyList()
        val pq = PriorityQueue<Pair<Int, Float>>(k, compareByDescending { it.second })
        knnSearch(root, query, k, pq)
        return pq.toList().sortedBy { it.second }
    }

    private fun knnSearch(node: Node?, query: Vector3f, k: Int, pq: PriorityQueue<Pair<Int, Float>>) {
        if (node == null) return
        val dist = node.point.distanceSquared(query)

        if (pq.size < k) pq.add(node.index to dist)
        else if (dist < pq.peek().second) {
            pq.poll(); pq.add(node.index to dist)
        }

        val splitVal = when (node.splitDim) {
            0 -> query.x; 1 -> query.y; else -> query.z
        }
        val nodeVal = when (node.splitDim) {
            0 -> node.point.x; 1 -> node.point.y; else -> node.point.z
        }

        val near = if (splitVal < nodeVal) node.left else node.right
        val far = if (splitVal < nodeVal) node.right else node.left

        knnSearch(near, query, k, pq)
        val diff = splitVal - nodeVal
        if (pq.size < k || diff * diff < pq.peek().second) knnSearch(far, query, k, pq)
    }

    /** 查找距离 [query] 半径 [radius] 内的所有点，返回 index 列表。 */
    fun radiusSearch(query: Vector3f, radius: Float): List<Int> {
        val result = mutableListOf<Int>()
        radiusSearch(root, query, radius * radius, result)
        return result
    }

    private fun radiusSearch(node: Node?, query: Vector3f, r2: Float, result: MutableList<Int>) {
        if (node == null) return
        if (node.point.distanceSquared(query) <= r2) result.add(node.index)

        val splitVal = when (node.splitDim) {
            0 -> query.x; 1 -> query.y; else -> query.z
        }
        val nodeVal = when (node.splitDim) {
            0 -> node.point.x; 1 -> node.point.y; else -> node.point.z
        }

        val diff = splitVal - nodeVal
        radiusSearch(if (splitVal < nodeVal) node.left else node.right, query, r2, result)
        if (diff * diff <= r2) radiusSearch(if (splitVal < nodeVal) node.right else node.left, query, r2, result)
    }

    /** 查找距离 [query] 最近的单点，返回 (index, 距离平方)。点集为空时返回 null。 */
    fun nearest(query: Vector3f): Pair<Int, Float>? {
        val neighbors = kNearest(query, 1)
        return neighbors.firstOrNull()
    }

    val size: Int get() = countNodes(root)

    private fun countNodes(node: Node?): Int =
        if (node == null) 0 else 1 + countNodes(node.left) + countNodes(node.right)
}
