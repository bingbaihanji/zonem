package com.bingbaihanji.fxgl3d.util

import org.joml.Matrix4f
import org.joml.Vector3f

/** 将 4x4 矩阵展开为长度为 16 的浮点数组 */
fun Matrix4f.toFloatArray(): FloatArray {
    val arr = FloatArray(16)
    this.get(arr)
    return arr
}

/** 矩阵乘法，返回新的结果矩阵 */
fun Matrix4f.multiply(rhs: Matrix4f, dest: Matrix4f = Matrix4f()): Matrix4f = dest.set(this).mul(rhs)

/** 向量线性插值 */
fun Vector3f.lerp(target: Vector3f, t: Float): Vector3f =
    Vector3f(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

/** 轴对齐包围盒类型，表示为 (最小值, 最大值) 对 */
typealias AABB = Pair<Vector3f, Vector3f>  // (min, max)

/** 解构声明：获取 X 分量 */
operator fun Vector3f.component1(): Float = x

/** 解构声明：获取 Y 分量 */
operator fun Vector3f.component2(): Float = y

/** 解构声明：获取 Z 分量 */
operator fun Vector3f.component3(): Float = z

/** 按索引访问向量分量 */
operator fun Vector3f.get(index: Int): Float = when (index) {
    0 -> x; 1 -> y; 2 -> z
    else -> throw IndexOutOfBoundsException()
}

/** 按索引设置向量分量 */
operator fun Vector3f.set(index: Int, value: Float) {
    when (index) {
        0 -> x = value; 1 -> y = value; 2 -> z = value
    }
}
