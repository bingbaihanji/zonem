package com.bingbaihanji.fxgl3d.method.feature

import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurvatureEstimationTest {

    /** 细分二十面体球。subdiv=2 约 162 顶点 / 320 面。顶点在半径 radius 的球面上。 */
    private fun icosphere(subdiv: Int, radius: Float): Pair<List<Vector3f>, List<Int>> {
        val t = (1f + sqrt(5f)) / 2f
        val verts = mutableListOf(
            Vector3f(-1f, t, 0f), Vector3f(1f, t, 0f), Vector3f(-1f, -t, 0f), Vector3f(1f, -t, 0f),
            Vector3f(0f, -1f, t), Vector3f(0f, 1f, t), Vector3f(0f, -1f, -t), Vector3f(0f, 1f, -t),
            Vector3f(t, 0f, -1f), Vector3f(t, 0f, 1f), Vector3f(-t, 0f, -1f), Vector3f(-t, 0f, 1f),
        ).map { it.normalize() }.toMutableList()
        var faces = mutableListOf(
            0, 11, 5, 0, 5, 1, 0, 1, 7, 0, 7, 10, 0, 10, 11,
            1, 5, 9, 5, 11, 4, 11, 10, 2, 10, 7, 6, 7, 1, 8,
            3, 9, 4, 3, 4, 2, 3, 2, 6, 3, 6, 8, 3, 8, 9,
            4, 9, 5, 2, 4, 11, 6, 2, 10, 8, 6, 7, 9, 8, 1,
        )
        repeat(subdiv) {
            val midCache = HashMap<Long, Int>()
            fun midpoint(a: Int, b: Int): Int {
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                midCache[key]?.let { return it }
                verts.add(Vector3f(verts[a]).add(verts[b]).normalize())
                val idx = verts.size - 1
                midCache[key] = idx
                return idx
            }
            val next = mutableListOf<Int>()
            for (i in faces.indices step 3) {
                val a = faces[i]; val b = faces[i + 1]; val c = faces[i + 2]
                val ab = midpoint(a, b); val bc = midpoint(b, c); val ca = midpoint(c, a)
                next.addAll(listOf(a, ab, ca, b, bc, ab, c, ca, bc, ab, bc, ca))
            }
            faces = next
        }
        return verts.map { Vector3f(it).mul(radius) } to faces
    }

    /** n×n 规则 XY 平面网格（z=0），三角化。 */
    private fun planeGrid(n: Int, spacing: Float = 1f): Pair<List<Vector3f>, List<Int>> {
        val verts = ArrayList<Vector3f>(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            verts.add(Vector3f(x * spacing, y * spacing, 0f))
        }
        val idx = ArrayList<Int>()
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val i0 = y * n + x; val i1 = i0 + 1; val i2 = i0 + n; val i3 = i2 + 1
            idx.addAll(listOf(i0, i1, i3, i0, i3, i2))
        }
        return verts to idx
    }

    @Test
    fun `单位球曲率 H 与 K 均约为 1`() {
        // 说明：细分二十面体的 12 个原始顶点为五价奇异点（valence=5），
        // Meyer 离散算子在此有 ~14% 固有偏差且不随细分消失，故逐顶点容差取 ±16%，
        // 同时用均值 ±2% 锁全局精度。
        val (verts, idx) = icosphere(3, 1f) // 642 顶点：细分 2 时 K 均值离散误差 ~2.1%，细分 3 收敛到 ~0.5%
        val curv = CurvatureEstimation.computeCurvature(verts, idx)
        assertEquals(verts.size, curv.size)
        val hs = curv.map { it.meanCurvature }
        val ks = curv.map { it.gaussianCurvature }
        assertTrue(abs(hs.average().toFloat() - 1f) < 0.02f, "H 均值 ${hs.average()} 应约为 1")
        assertTrue(abs(ks.average().toFloat() - 1f) < 0.02f, "K 均值 ${ks.average()} 应约为 1")
        for ((i, c) in curv.withIndex()) {
            assertTrue(c.meanCurvature in 0.84f..1.16f, "H[$i]=${c.meanCurvature} 超出 1±16%")
            assertTrue(c.gaussianCurvature in 0.84f..1.16f, "K[$i]=${c.gaussianCurvature} 超出 1±16%")
        }
    }

    @Test
    fun `半径 2 的球 H 约为 0_5 K 约为 0_25`() {
        val (verts, idx) = icosphere(3, 2f)
        val curv = CurvatureEstimation.computeCurvature(verts, idx)
        val hs = curv.map { it.meanCurvature }
        val ks = curv.map { it.gaussianCurvature }
        assertTrue(abs(hs.average().toFloat() - 0.5f) < 0.01f, "H 均值 ${hs.average()} 应约为 0.5")
        assertTrue(abs(ks.average().toFloat() - 0.25f) < 0.005f, "K 均值 ${ks.average()} 应约为 0.25")
        for ((i, c) in curv.withIndex()) {
            assertTrue(c.meanCurvature in 0.42f..0.58f, "H[$i]=${c.meanCurvature} 超出 0.5±16%")
            assertTrue(c.gaussianCurvature in 0.21f..0.29f, "K[$i]=${c.gaussianCurvature} 超出 0.25±16%")
        }
    }

    @Test
    fun `平面网格内部顶点曲率约为 0`() {
        // 边界顶点角亏缺不为 0（边界效应），只断言内部顶点
        val n = 20
        val (verts, idx) = planeGrid(n, spacing = 0.5f)
        val curv = CurvatureEstimation.computeCurvature(verts, idx)
        for (y in 1 until n - 1) for (x in 1 until n - 1) {
            val i = y * n + x
            val c = curv[i]
            assertTrue(abs(c.meanCurvature) < 1e-3f, "平面 H[$i]=${c.meanCurvature} 应约为 0")
            assertTrue(abs(c.gaussianCurvature) < 1e-3f, "平面 K[$i]=${c.gaussianCurvature} 应约为 0")
        }
    }

    @Test
    fun `孤立顶点输出零曲率不崩`() {
        val (verts, idx) = planeGrid(3)
        // 追加一个不属于任何三角形的顶点
        val withOrphan = verts + Vector3f(99f, 99f, 99f)
        val curv = CurvatureEstimation.computeCurvature(withOrphan, idx)
        assertEquals(withOrphan.size, curv.size)
        val orphan = curv.last()
        assertEquals(0f, orphan.meanCurvature)
        assertEquals(0f, orphan.gaussianCurvature)
    }

    @Test
    fun `输出数量等于顶点数`() {
        val (verts, idx) = icosphere(1, 1f)
        assertEquals(verts.size, CurvatureEstimation.computeCurvature(verts, idx).size)
        assertTrue(CurvatureEstimation.computeCurvature(emptyList(), emptyList()).isEmpty())
    }
}
