package com.bingbaihanji.fxgl3d.core.transformed.validator

/**
 * 算法参数校验工具。
 *
 * 在 UI 传入的参数到达算法层之前进行范围/类型/非空校验。
 */
object AlgorithmParams {

    /** 校验正浮点数参数 */
    fun requirePositive(value: Double, name: String) {
        require(value > 0.0) { "$name 必须为正数，当前值: $value" }
    }

    /** 校验非负整数参数 */
    fun requireNonNegative(value: Int, name: String) {
        require(value >= 0) { "$name 不能为负数，当前值: $value" }
    }

    /** 校验球半径（用于 Ball Pivoting 等曲面重建） */
    fun requireBallRadius(radius: Double) {
        requirePositive(radius, "球半径")
        require(radius <= 100.0) { "球半径过大: $radius（最大 100.0）" }
    }
}
