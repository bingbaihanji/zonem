package com.bingbaihanji.fxgl3d.measure

import org.joml.Vector3f
import kotlin.math.acos

sealed class Measurement(
    open val points: List<Vector3f>,
    open val color: FloatArray = floatArrayOf(1f, 1f, 0f, 1f),
) {
    abstract val label: String
}

class DistanceMeasurement(
    val first: Vector3f,
    val second: Vector3f,
) : Measurement(listOf(first, second)) {
    override val label: String
        get() {
            val d = first.distance(second)
            return if (d < 1f) "%.2f mm".format(d * 1000f)
            else if (d < 100f) "%.2f cm".format(d * 100f)
            else "%.2f m".format(d)
        }
    val distance: Float get() = first.distance(second)
}

class AngleMeasurement(
    val vertex: Vector3f,   // 角度顶点（第一点）
    val armA: Vector3f,     // 第一臂端点（第二点）
    val armB: Vector3f,     // 第二臂端点（第三点）
) : Measurement(listOf(vertex, armA, armB), floatArrayOf(0f, 1f, 1f, 1f)) {
    override val label: String
        get() {
            val va = Vector3f(armA).sub(vertex).normalize()
            val vb = Vector3f(armB).sub(vertex).normalize()
            val dot = va.dot(vb).coerceIn(-1f, 1f)
            return "%.1f deg".format(Math.toDegrees(acos(dot).toDouble()))
        }
    val angleRad: Float
        get() {
            val va = Vector3f(armA).sub(vertex).normalize()
            val vb = Vector3f(armB).sub(vertex).normalize()
            return acos(va.dot(vb).coerceIn(-1f, 1f))
        }

    /** 标签显示位置：armA 上方（第二点） */
    val labelPosition: Vector3f get() = armA
}
