package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MeshSimplificationTest {

    /** n×n 规则网格：n² 顶点，2(n-1)² 三角形。返回 (交错 xyz, 索引)。 */
    private fun gridMesh(n: Int): Pair<FloatArray, IntArray> {
        val verts = FloatArray(n * n * 3)
        for (y in 0 until n) for (x in 0 until n) {
            val i = (y * n + x) * 3
            verts[i] = x.toFloat(); verts[i + 1] = y.toFloat(); verts[i + 2] = 0f
        }
        val idx = ArrayList<Int>()
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val i0 = y * n + x; val i1 = i0 + 1; val i2 = i0 + n; val i3 = i2 + 1
            idx.addAll(listOf(i0, i1, i3, i0, i3, i2))
        }
        return verts to idx.toIntArray()
    }

    private fun assertValidMesh(verts: FloatArray, idx: IntArray) {
        assertEquals(0, verts.size % 3)
        assertEquals(0, idx.size % 3)
        val vCount = verts.size / 3
        for (i in idx) assertTrue(i in 0 until vCount, "索引越界: $i")
        for (t in idx.indices step 3) {
            val a = idx[t]; val b = idx[t + 1]; val c = idx[t + 2]
            assertTrue(a != b && b != c && a != c, "退化三角形 ($a,$b,$c)")
        }
    }

    @Test
    fun `simplify 面数接近目标比例`() {
        val (verts, idx) = gridMesh(50) // 2500 顶点 / 4802 三角形
        val targetTris = idx.size / 3 / 2
        val (nv, ni) = MeshSimplification.simplify(verts, idx, 0.5f)
        val got = ni.size / 3
        assertTrue(got >= targetTris * 0.8 && got <= targetTris * 1.2, "面数 $got 不在目标 $targetTris ±20% 内")
        assertValidMesh(nv, ni)
    }

    @Test
    fun `simplify 输出无退化三角形且索引合法`() {
        val (verts, idx) = gridMesh(30)
        val (nv, ni) = MeshSimplification.simplify(verts, idx, 0.3f)
        assertValidMesh(nv, ni)
        assertTrue(ni.size / 3 < idx.size / 3, "简化后面数应减少")
    }

    @Test
    fun `simplify 长折叠链不退化失控`() {
        // 80×80 网格（12802 三角形）简化到 5%：只要求正常完成并输出合法
        val (verts, idx) = gridMesh(80)
        val (nv, ni) = MeshSimplification.simplify(verts, idx, 0.05f)
        assertValidMesh(nv, ni)
    }

    @Test
    fun `simplify targetRatio 大于等于 1 短路返回`() {
        val (verts, idx) = gridMesh(10)
        val (nv, ni) = MeshSimplification.simplify(verts, idx, 1f)
        assertEquals(verts.size, nv.size)
        assertEquals(idx.size, ni.size)
    }

    @Test
    fun `simplify 过小网格短路返回`() {
        val verts = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f)
        val idx = intArrayOf(0, 1, 2)
        val (nv, ni) = MeshSimplification.simplify(verts, idx, 0.1f)
        assertEquals(verts.size, nv.size)
        assertEquals(idx.size, ni.size)
    }

    // ---- simplifyMesh（Vertex 版） ----

    /** 顶点属性可区分的小网格：每个顶点的 UV/颜色/骨骼都不同。 */
    private fun attributedGrid(n: Int): Pair<List<Vertex>, IntArray> {
        val (pos, idx) = gridMesh(n)
        val verts = ArrayList<Vertex>(n * n)
        for (i in 0 until n * n) {
            verts.add(
                Vertex(
                    position = Vector3f(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]),
                    normal = Vector3f(0f, 1f, 0f),
                    texCoords = floatArrayOf(i * 0.01f, i * 0.02f),
                    color = floatArrayOf(i * 0.001f, 0.5f, 0.5f, 1f),
                    boneIds = intArrayOf(i % 5, -1, -1, -1),
                    boneWeights = floatArrayOf(1f, 0f, 0f, 0f),
                    tangent = floatArrayOf(1f, 0f, 0f, 1f),
                )
            )
        }
        return verts to idx
    }

    @Test
    fun `simplifyMesh 顶点属性迁移规则正确`() {
        val (verts, idx) = attributedGrid(20)
        val result = MeshSimplification.simplifyMesh(verts, idx, 0.5f)
        assertTrue(result.vertices.isNotEmpty())

        // 构造输入顶点属性查找表（UV 是唯一的）
        val byUv = HashMap<Long, Vertex>()
        for (v in verts) {
            byUv[(v.texCoords[0].toBits().toLong() shl 32) or v.texCoords[1].toBits().toLong()] = v
        }
        for (v in result.vertices) {
            val key = (v.texCoords[0].toBits().toLong() shl 32) or v.texCoords[1].toBits().toLong()
            val src = byUv[key]
            assertTrue(src != null, "输出顶点 UV ${v.texCoords.toList()} 不来自任何原顶点")
            // color / boneIds / boneWeights 与幸存者一致
            assertTrue(src!!.color!!.contentEquals(v.color), "color 应随幸存者迁移")
            assertTrue(src.boneIds.contentEquals(v.boneIds), "boneIds 应随幸存者迁移")
            assertTrue(src.boneWeights.contentEquals(v.boneWeights), "boneWeights 应随幸存者迁移")
            // normal 归一或兜底
            val len = v.normal.length()
            assertTrue(abs(len - 1f) < 1e-3f, "法线应归一，实际 |n|=$len")
        }
    }

    @Test
    fun `simplifyMesh 面数与 simplify 一致`() {
        val (verts, idx) = attributedGrid(30)
        val (posArr, _) = gridMesh(30)
        val (_, ni) = MeshSimplification.simplify(posArr, idx, 0.5f)
        val result = MeshSimplification.simplifyMesh(verts, idx, 0.5f)
        assertEquals(ni.size, result.indices.size, "同一输入同一比例，两入口三角形数应一致")
    }

    @Test
    fun `simplifyMesh 输出无退化三角形且索引合法`() {
        val (verts, idx) = attributedGrid(25)
        val result = MeshSimplification.simplifyMesh(verts, idx, 0.3f)
        val vCount = result.vertices.size
        assertEquals(0, result.indices.size % 3)
        for (i in result.indices) assertTrue(i in 0 until vCount, "索引越界: $i")
        for (t in result.indices.indices step 3) {
            val a = result.indices[t]; val b = result.indices[t + 1]; val c = result.indices[t + 2]
            assertTrue(a != b && b != c && a != c, "退化三角形 ($a,$b,$c)")
        }
    }
}
