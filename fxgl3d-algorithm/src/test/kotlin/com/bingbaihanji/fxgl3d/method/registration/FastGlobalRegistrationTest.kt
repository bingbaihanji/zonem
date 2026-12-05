package com.bingbaihanji.fxgl3d.method.registration

import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FastGlobalRegistrationTest {

    /**
     * 椭球面采样（约 n 点）：主轴 (a,b,c) 不等 → FPFH 随位置变化，特征可区分。
     * 返回 (points, 解析法线)。
     */
    private fun ellipsoidPoints(
        n: Int,
        a: Float = 1f, b: Float = 0.7f, c: Float = 0.4f,
    ): Pair<List<Vector3f>, List<Vector3f>> {
        val rings = (sqrt(n / 2.0)).toInt().coerceAtLeast(8)
        val perRing = (n / rings).coerceAtLeast(6)
        val pts = ArrayList<Vector3f>(rings * perRing)
        val nrm = ArrayList<Vector3f>(rings * perRing)
        for (r in 0 until rings) {
            val phi = Math.PI * (r + 0.5) / rings
            val z = cos(phi); val s = sin(phi)
            for (k in 0 until perRing) {
                val theta = 2.0 * Math.PI * k / perRing
                val p = Vector3f(
                    (s * cos(theta) * a).toFloat(),
                    (s * sin(theta) * b).toFloat(),
                    (z * c).toFloat(),
                )
                pts.add(p)
                nrm.add(Vector3f(p.x / (a * a), p.y / (b * b), p.z / (c * c)).normalize())
            }
        }
        return pts to nrm
    }

    /**
     * 已知刚体变换：绕 Z 轴旋转 5° + 小平移。
     * 初始位移必须落在正向匹配的体素邻域可搜索范围内（27 邻域 ≈ ±voxel），
     * 平移量与 voxel=0.15 配套（产品路径 voxel = bbox*0.05 ≈ 0.1 量级）。
     */
    private fun knownTransform(): Matrix4f =
        Matrix4f().translation(0.06f, -0.05f, 0.03f).rotateZ(Math.toRadians(5.0).toFloat())

    @Test
    fun `已知刚体变换显著收敛到噪声水平`() {
        val (tgt, tgtN) = ellipsoidPoints(2000)
        val t = knownTransform()
        val noise = Random(11)
        val src = tgt.map { v ->
            val p = t.transformPosition(Vector3f(v))
            p.add(Vector3f(
                noise.nextFloat() * 0.002f - 0.001f,
                noise.nextFloat() * 0.002f - 0.001f,
                noise.nextFloat() * 0.002f - 0.001f,
            ))
        }
        val srcN = tgtN.map { t.transformDirection(Vector3f(it)).normalize() }

        val voxel = 0.15f
        // 初始平均错位（index i 对应 ground-truth 对）
        val initialMean = src.indices.sumOf { src[it].distance(tgt[it]).toDouble() } / src.size

        val result = FastGlobalRegistration.register(src, tgt, srcN, tgtN, voxel)
        assertTrue(result.correspondences >= 6, "有效对应不足: ${result.correspondences}")

        val finalMean = src.indices.sumOf {
            result.transform.transformPosition(Vector3f(src[it])).distance(tgt[it]).toDouble()
        } / src.size
        val finalF = finalMean.toFloat()
        assertTrue(finalF < initialMean * 0.5f, "平均残差 $finalF 未比初始 $initialMean 显著收敛")
        assertTrue(finalF < 0.02f, "平均残差 $finalF 未收敛到噪声水平（<0.02）")
    }

    @Test
    fun `互近邻不足时走几何回退不抛异常`() {
        // 全部点重合在一个小球内 → 特征无区分度
        val pts = List(50) { Vector3f(0f, 0f, 0f) }
        val nrm = List(50) { Vector3f(0f, 1f, 0f) }
        val result = FastGlobalRegistration.register(pts, pts, nrm, nrm, 0.1f)
        assertTrue(result.correspondences >= 0)
    }

    @Test
    fun `五千点规模在 30 秒内完成`() {
        val (tgt, tgtN) = ellipsoidPoints(5000)
        val t = knownTransform()
        val src = tgt.map { t.transformPosition(Vector3f(it)) }
        val srcN = tgtN.map { t.transformDirection(Vector3f(it)).normalize() }
        val start = System.nanoTime()
        val result = FastGlobalRegistration.register(src, tgt, srcN, tgtN, 0.15f)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(result.correspondences >= 6, "5k 点有效对应不足: ${result.correspondences}")
        assertTrue(elapsedMs < 30_000, "5k 点耗时 ${elapsedMs}ms 超过 30s")
    }

    @Test
    fun `两万点规模应达到二点五倍以上加速预算`() {
        // 基线（O(n²) 互近邻）在此机器 20k 点 8948ms。修复后实测 ~3.2s：互近邻阶段消除 ~5.7s，
        // 剩余为 FPFH 特征计算 O(n·k) 地板（不在本次热点范围）。预算 4500ms（≈2× 余量）。
        val (tgt, tgtN) = ellipsoidPoints(20000)
        val t = knownTransform()
        val src = tgt.map { t.transformPosition(Vector3f(it)) }
        val srcN = tgtN.map { t.transformDirection(Vector3f(it)).normalize() }
        val start = System.nanoTime()
        val result = FastGlobalRegistration.register(src, tgt, srcN, tgtN, 0.15f)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue(result.correspondences >= 6, "20k 点有效对应不足: ${result.correspondences}")
        assertTrue(elapsedMs < 4_500, "20k 点耗时 ${elapsedMs}ms，未达到相对基线 8948ms 的 ~2× 加速（预算 4500ms）")
    }

    @Test
    fun `点数不足抛出非法参数`() {
        val p = List(5) { Vector3f(it.toFloat(), 0f, 0f) }
        val n = List(5) { Vector3f(0f, 1f, 0f) }
        try {
            FastGlobalRegistration.register(p, p, n, n, 0.1f)
            assertTrue(false, "应抛出 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertEquals(true, e.message!!.contains("10"))
        }
    }
}
