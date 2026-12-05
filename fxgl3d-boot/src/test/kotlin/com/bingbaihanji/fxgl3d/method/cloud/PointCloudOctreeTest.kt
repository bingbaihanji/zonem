package com.bingbaihanji.fxgl3d.method.cloud

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PointCloudOctreeTest {

    /** 生成 side×side×side 的均匀网格点云，保证八叉树逐层均匀细分 */
    private fun gridPoints(side: Int): List<Vector3f> {
        val pts = ArrayList<Vector3f>(side * side * side)
        for (x in 0 until side) {
            for (y in 0 until side) {
                for (z in 0 until side) {
                    pts.add(Vector3f(x.toFloat(), y.toFloat(), z.toFloat()))
                }
            }
        }
        return pts
    }

    @Test
    fun `representative sampling scales with target count`() {
        val points = gridPoints(40) // 64000 点
        val n = points.size
        val octree = PointCloudOctree(points)

        val l1 = octree.sampleRepresentatives(n / 4)
        val l2 = octree.sampleRepresentatives(n / 16)

        // LOD1 应显著多于「最细层每节点一个代表点」的塌缩结果（≈512），并接近 n/4
        assertTrue(l1.size > n / 8, "LOD1 点数过少: ${l1.size}")
        // LOD2 应明显少于 LOD1，且仍保留一定数量（不能与 LOD1 相同）
        assertTrue(l2.size < l1.size / 2, "LOD2 未显著少于 LOD1: l1=${l1.size} l2=${l2.size}")
        assertTrue(l2.size > n / 64, "LOD2 点数过少: ${l2.size}")
        // 所有采样索引均落在原始点数组范围内
        assertTrue(l1.all { it in 0 until n })
        assertTrue(l2.all { it in 0 until n })
    }

    @Test
    fun `sampling target at least total returns all points`() {
        val points = gridPoints(8) // 512 点
        val octree = PointCloudOctree(points)
        assertEquals(points.size, octree.sampleRepresentatives(points.size).size)
        assertEquals(points.size, octree.sampleRepresentatives(Int.MAX_VALUE).size)
    }

    @Test
    fun `sampling zero returns empty`() {
        val octree = PointCloudOctree(gridPoints(8))
        assertEquals(0, octree.sampleRepresentatives(0).size)
    }
}
