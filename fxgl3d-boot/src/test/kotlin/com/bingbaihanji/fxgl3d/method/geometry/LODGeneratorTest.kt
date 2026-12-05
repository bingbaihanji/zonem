package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LODGeneratorTest {

    /** n×n 规则网格 Mesh：顶点带可区分 UV，法线初始 (0,1,0)。 */
    private fun gridMesh(n: Int): Mesh {
        val verts = ArrayList<Vertex>(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            verts.add(
                Vertex(
                    position = Vector3f(x.toFloat(), y.toFloat(), 0f),
                    normal = Vector3f(0f, 1f, 0f),
                    texCoords = floatArrayOf(x / (n - 1f), y / (n - 1f)),
                )
            )
        }
        val idx = ArrayList<Int>()
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val i0 = y * n + x; val i1 = i0 + 1; val i2 = i0 + n; val i3 = i2 + 1
            idx.addAll(listOf(i0, i1, i3, i0, i3, i2))
        }
        return Mesh(vertices = verts, indices = idx)
    }

    @Test
    fun `generateLODs 两级面数递减且接近比例`() {
        val mesh = gridMesh(70) // 2*(69)² = 9522 三角形
        val baseTris = mesh.indices.size / 3
        val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f))
        assertEquals(2, lods.size)

        val t1 = lods[0].indices.size / 3
        val t2 = lods[1].indices.size / 3
        assertTrue(t1 >= baseTris * 0.5f * 0.8f && t1 <= baseTris * 0.5f * 1.2f, "LOD1 面数 $t1 不在 50% ±20% 内（基数 $baseTris）")
        assertTrue(t2 >= baseTris * 0.25f * 0.8f && t2 <= baseTris * 0.25f * 1.2f, "LOD2 面数 $t2 不在 25% ±20% 内")
        assertTrue(t2 < t1 && t1 < baseTris, "LOD 面数应递减: base=$baseTris l1=$t1 l2=$t2")
    }

    @Test
    fun `generateLODs 顶点属性完整`() {
        val mesh = gridMesh(40)
        val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f))
        val lod = lods[0]
        assertTrue(lod.vertices.isNotEmpty())
        for (v in lod.vertices) {
            assertEquals(2, v.texCoords.size, "UV 维数应为 2")
            val len = v.normal.length()
            assertTrue(abs(len - 1f) < 1e-3f || v.normal == Vector3f(0f, 1f, 0f), "法线应归一或兜底 (0,1,0)，实际 |n|=$len")
        }
        val vCount = lod.vertices.size
        for (i in lod.indices) assertTrue(i in 0 until vCount, "索引越界: $i")
    }

    @Test
    fun `generateLODs 小网格原样返回`() {
        // 2×2 网格：2 个三角形 ≤ 目标数（max(3, 2*0.5)=3）→ 该级别原样返回
        val mesh = gridMesh(2) // 4 顶点 / 2 三角形
        val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f))
        assertEquals(1, lods.size)
        assertEquals(mesh.vertices.size, lods[0].vertices.size)
        assertEquals(mesh.indices.size, lods[0].indices.size)
    }

    @Test
    fun `generateLODs 空比例返回空列表`() {
        val mesh = gridMesh(20)
        assertTrue(LODGenerator.generateLODs(mesh, floatArrayOf()).isEmpty())
    }

    /** 第 n 次 onProgress 后，下一次 ensureActive 开始抛出。 */
    private class CancelAfter(val n: Int) : TaskSignal {
        var calls = 0
        override fun onProgress(fraction: Float, message: String) { calls++ }
        override fun ensureActive() { if (calls >= n) throw InterruptedException() }
    }

    private class Recording : TaskSignal {
        val fractions = mutableListOf<Float>()
        override fun onProgress(fraction: Float, message: String) { fractions.add(fraction) }
        override fun ensureActive() {}
    }

    @Test
    fun `generateLODs 中途取消抛 InterruptedException`() {
        val mesh = gridMesh(70) // 9522 三角形，折叠循环足够多次检查点
        assertFailsWith<InterruptedException> {
            LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f), CancelAfter(5))
        }
    }

    @Test
    fun `generateLODs 进度跨级别单调递增`() {
        val mesh = gridMesh(70)
        val rec = Recording()
        LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f), rec)
        assertTrue(rec.fractions.isNotEmpty(), "应有进度上报")
        for (i in 1 until rec.fractions.size) {
            assertTrue(rec.fractions[i] >= rec.fractions[i - 1], "fraction 应单调不减: ${rec.fractions}")
        }
        assertTrue(rec.fractions.all { it in 0f..1f }, "fraction 应在 [0,1]")
    }
}
