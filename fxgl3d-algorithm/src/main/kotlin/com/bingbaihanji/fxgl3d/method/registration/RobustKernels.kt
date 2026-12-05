package com.bingbaihanji.fxgl3d.method.registration

import kotlin.math.abs

/** 鲁棒核函数，用于 ICP 等优化中的离群点抑制。 */
interface RobustKernel {
    /** 给定残差返回权重（IRLS 重加权）。 */
    fun weight(residual: Float): Float

    /** 损失函数值。 */
    fun loss(residual: Float): Float
}

/** Tukey biweight 核 — 残差超过 k 的完全拒绝。 */
class TukeyKernel(private val k: Float = 0.05f) : RobustKernel {
    override fun weight(residual: Float): Float {
        val a = abs(residual)
        if (a >= k) return 0f
        val x = 1f - (a / k) * (a / k)
        return x * x
    }

    override fun loss(residual: Float): Float {
        val a = abs(residual)
        if (a >= k) return k * k / 6f
        val rk = residual / k
        return k * k / 6f * (1f - (1f - rk * rk).let { it * it * it })
    }
}

/** Huber 核 — 小残差 L2，大残差 L1。 */
class HuberKernel(private val k: Float = 0.05f) : RobustKernel {
    override fun weight(residual: Float): Float {
        val a = abs(residual)
        return if (a <= k) 1f else k / a
    }

    override fun loss(residual: Float): Float {
        val a = abs(residual)
        return if (a <= k) 0.5f * residual * residual else k * (a - 0.5f * k)
    }
}

/** Cauchy 核 — 非凸但不截断，对极端离群点温和。 */
class CauchyKernel(private val k: Float = 0.05f) : RobustKernel {
    override fun weight(residual: Float): Float = 1f / (1f + (residual / k) * (residual / k))
    override fun loss(residual: Float): Float = 0.5f * k * k * kotlin.math.ln(1f + (residual / k) * (residual / k))
}
