package com.bingbaihanji.fxgl3d.method.common

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KdTreeTest {

    private fun randomPoints(n: Int, seed: Long = 42): List<Vector3f> {
        val rnd = Random(seed)
        return List(n) { Vector3f(rnd.nextFloat() * 10f, rnd.nextFloat() * 10f, rnd.nextFloat() * 10f) }
    }

    private fun bruteNearest(points: List<Vector3f>, q: Vector3f): Pair<Int, Float> {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in points.indices) {
            val d = points[i].distanceSquared(q)
            if (d < bestD) { bestD = d; best = i }
        }
        return best to sqrt(bestD)
    }

    @Test
    fun `nearest 对拍暴力最近邻`() {
        val points = randomPoints(100)
        val tree = KdTree(points)
        val queries = randomPoints(20, seed = 7)
        for (q in queries) {
            val expected = bruteNearest(points, q)
            val actual = tree.nearest(q)!!
            // API 约定：第二分量是距离平方（同距多解不比下标）
            assertEquals(expected.second * expected.second, actual.second, 1e-3f, "query=$q")
            // 返回点的真实距离确实是最近距离
            val dist = points[actual.first].distance(q)
            assertEquals(expected.second, dist, 1e-4f, "query=$q")
        }
    }

    @Test
    fun `kNearest 返回 k 个且按距离升序`() {
        val points = randomPoints(80)
        val tree = KdTree(points)
        val result = tree.kNearest(points[0], 5)
        assertEquals(5, result.size)
        for (i in 1 until result.size) {
            assertTrue(result[i - 1].second <= result[i].second, "kNearest 未按距离升序: $result")
        }
        // 全部下标合法且互不相同
        assertEquals(5, result.map { it.first }.toSet().size)
        assertTrue(result.all { it.first in points.indices })
    }

    @Test
    fun `radiusSearch 覆盖半径内全部点`() {
        val points = randomPoints(150)
        val tree = KdTree(points)
        val q = Vector3f(5f, 5f, 5f)
        val r = 3f
        val expected = points.indices.filter { points[it].distance(q) <= r + 1e-4f }.toSet()
        val actual = tree.radiusSearch(q, r).toSet()
        assertEquals(expected, actual)
    }

    @Test
    fun `radiusSearch 半径为零只返回自身`() {
        val points = listOf(Vector3f(1f, 2f, 3f), Vector3f(4f, 5f, 6f))
        val tree = KdTree(points)
        val result = tree.radiusSearch(Vector3f(1f, 2f, 3f), 0f)
        assertEquals(setOf(0), result.toSet())
    }

    @Test
    fun `空点集不崩`() {
        val tree = KdTree(emptyList())
        assertEquals(null, tree.nearest(Vector3f()))
        assertTrue(tree.kNearest(Vector3f(), 3).isEmpty())
        assertTrue(tree.radiusSearch(Vector3f(), 1f).isEmpty())
    }
}
