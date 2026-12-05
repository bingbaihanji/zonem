package com.bingbaihanji.fxgl3d.util

import org.joml.Vector3f
import kotlin.math.sqrt

/**
 * Arcball 球面投影数学工具。
 * 实现 MeshLab 风格的双曲面投影算法：
 * 屏幕坐标 → 归一化设备坐标 → 单位半球 / 双曲面包络。
 */
object ArcballMath {
    /**
     * 将屏幕坐标投影到虚拟单位球面上。
     * @param sx 屏幕 X 坐标 (像素)
     * @param sy 屏幕 Y 坐标 (像素)
     * @param viewportW 视口宽度
     * @param viewportH 视口高度
     * @return 单位球面上的点 (已归一化)
     */
    fun projectToSphere(sx: Double, sy: Double, viewportW: Int, viewportH: Int): Vector3f {
        val nx = ((sx / viewportW) * 2.0 - 1.0).toFloat()
        val ny = ((1.0 - sy / viewportH) * 2.0 - 1.0).toFloat()
        val len2 = nx * nx + ny * ny

        if (len2 <= 1.0f) {
            return Vector3f(nx, ny, sqrt(1.0f - len2))
        }

        // 双曲面: z = 0.5 / r (MeshLab HitHyper)
        val r = sqrt(len2)
        val hyperZ = 0.5f / r
        val invLen = 1.0f / sqrt(len2 + hyperZ * hyperZ)
        return Vector3f(nx * invLen, ny * invLen, hyperZ * invLen)
    }
}
