package com.bingbaihanji.fxgl3d.method

import com.bingbaihanji.fxgl3d.method.common.SparseMatrix
import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.cloud.CloudClustering
import com.bingbaihanji.fxgl3d.method.cloud.RansacPlane
import com.bingbaihanji.fxgl3d.method.feature.CurvatureEstimation
import com.bingbaihanji.fxgl3d.method.geometry.MeshSimplification
import com.bingbaihanji.fxgl3d.method.registration.FastGlobalRegistration
import com.bingbaihanji.fxgl3d.method.registration.IcpPlane
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 跨算法取消/进度语义测试（Spec 2 M1）。
 * 规则：预计 >1s 的循环必须定期 ensureActive（失效抛 InterruptedException）；
 * 接线只插入检查点，不得改变数值结果。
 */
class AlgorithmCancelTest {

    /** 第 n 次 onProgress 后，下一次 ensureActive 开始抛出的测试信号。 */
    private class CancelAfter(val n: Int) : TaskSignal {
        var calls = 0
        override fun onProgress(fraction: Float, message: String) { calls++ }
        override fun ensureActive() { if (calls >= n) throw InterruptedException() }
    }

    /** 只记录、永不取消的信号。 */
    private class Recording : TaskSignal {
        val fractions = mutableListOf<Float>()
        override fun onProgress(fraction: Float, message: String) { fractions.add(fraction) }
        override fun ensureActive() {}
    }

    /** n×n 规则网格（交错 xyz + 索引）。 */
    private fun gridMesh(n: Int): Pair<List<Vertex>, IntArray> {
        val verts = ArrayList<Vertex>(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            verts.add(Vertex(position = Vector3f(x.toFloat(), y.toFloat(), 0f)))
        }
        val idx = ArrayList<Int>()
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val i0 = y * n + x; val i1 = i0 + 1; val i2 = i0 + n; val i3 = i2 + 1
            idx.addAll(listOf(i0, i1, i3, i0, i3, i2))
        }
        return verts to idx.toIntArray()
    }

    @Test
    fun `QEM 简化中途取消抛 InterruptedException`() {
        val (verts, idx) = gridMesh(50) // 4802 三角形，折叠循环足够多次检查点
        assertFailsWith<InterruptedException> {
            MeshSimplification.simplifyMesh(verts, idx, 0.5f, CancelAfter(5))
        }
    }

    @Test
    fun `曲率计算中途取消抛 InterruptedException`() {
        val (verts, idx) = gridMesh(50)
        val positions = verts.map { it.position }
        assertFailsWith<InterruptedException> {
            CurvatureEstimation.computeCurvature(positions, idx.toList(), CancelAfter(5))
        }
    }

    @Test
    fun `solveCG 中途取消抛 InterruptedException`() {
        // 10 阶 1D Laplacian（对称正定）
        val n = 10
        val a = SparseMatrix(n, n)
        for (i in 0 until n) {
            a.add(i, i, 2f)
            if (i > 0) a.add(i, i - 1, -1f)
            if (i < n - 1) a.add(i, i + 1, -1f)
        }
        a.freeze()
        val rhs = FloatArray(n) { 1f }
        assertFailsWith<InterruptedException> {
            a.solveCG(rhs, maxIter = 100, signal = CancelAfter(3))
        }
    }

    @Test
    fun `ICP 中途取消抛 InterruptedException`() {
        // 波浪面 z=0.2·sin(3x)·cos(3y)：非共面且法线有变化，point-to-plane 6×6 系统非奇异
        val pts = ArrayList<Vector3f>()
        val nrm = ArrayList<Vector3f>()
        for (gy in 0 until 20) for (gx in 0 until 20) {
            val x = gx / 19f * 2f - 1f
            val y = gy / 19f * 2f - 1f
            val z = 0.2f * kotlin.math.sin(3f * x) * kotlin.math.cos(3f * y)
            pts.add(Vector3f(x, y, z))
            val dx = -0.6f * kotlin.math.cos(3f * x) * kotlin.math.cos(3f * y)
            val dy = 0.6f * kotlin.math.sin(3f * x) * kotlin.math.sin(3f * y)
            nrm.add(Vector3f(dx, dy, 1f).normalize())
        }
        // 源点带偏移且 toler=0：避免提前收敛，保证跑满迭代检查点
        val src = pts.map { Vector3f(it).add(0.02f, 0f, 0.01f) }
        assertFailsWith<InterruptedException> {
            IcpPlane.align(src, pts, nrm, kernel = null, maxIter = 50, toler = 0f, signal = CancelAfter(2))
        }
    }

    @Test
    fun `FGR 中途取消抛 InterruptedException`() {
        val (verts, _) = gridMesh(30) // 900 点
        val pts = verts.map { it.position }
        val nrm = List(pts.size) { Vector3f(0f, 0f, 1f) }
        assertFailsWith<InterruptedException> {
            FastGlobalRegistration.register(pts, pts, nrm, nrm, 0.5f, signal = CancelAfter(2))
        }
    }

    @Test
    fun `RANSAC 中途取消抛 InterruptedException`() {
        val (verts, _) = gridMesh(20)
        val pts = verts.map { it.position }
        assertFailsWith<InterruptedException> {
            RansacPlane.detectPlanes(pts, signal = CancelAfter(2))
        }
    }

    @Test
    fun `DBSCAN 中途取消抛 InterruptedException`() {
        val (verts, _) = gridMesh(50) // 2500 点
        val pts = verts.map { it.position }
        assertFailsWith<InterruptedException> {
            CloudClustering.dbscan(pts, eps = 1.5f, minPts = 4, signal = CancelAfter(2))
        }
    }

    @Test
    fun `接线不改变曲率数值结果`() {
        val (verts, idx) = gridMesh(20)
        val positions = verts.map { it.position }
        val base = CurvatureEstimation.computeCurvature(positions, idx.toList())
        val wired = CurvatureEstimation.computeCurvature(positions, idx.toList(), Recording())
        val none = CurvatureEstimation.computeCurvature(positions, idx.toList(), TaskSignal.NONE)
        assertEqualsCurvature(base, wired)
        assertEqualsCurvature(base, none)
    }

    @Test
    fun `接线不改变简化数值结果`() {
        val (verts, idx) = gridMesh(30)
        val base = MeshSimplification.simplifyMesh(verts, idx, 0.5f)
        val wired = MeshSimplification.simplifyMesh(verts, idx, 0.5f, Recording())
        assertTrue(base.indices.contentEquals(wired.indices), "索引应逐位一致")
        assertEqualsVertices(base.vertices, wired.vertices)
    }

    private fun assertEqualsCurvature(
        a: List<CurvatureEstimation.VertexCurvature>,
        b: List<CurvatureEstimation.VertexCurvature>,
    ) {
        assertTrue(a == b, "曲率结果应逐位一致")
    }

    private fun assertEqualsVertices(a: List<Vertex>, b: List<Vertex>) {
        assertTrue(a.size == b.size, "顶点数应一致")
        for (i in a.indices) {
            assertTrue(a[i].position == b[i].position, "顶点 $i 位置应一致")
            assertTrue(a[i].normal == b[i].normal, "顶点 $i 法线应一致")
            assertTrue(a[i].texCoords.contentEquals(b[i].texCoords), "顶点 $i UV 应一致")
        }
    }
}
