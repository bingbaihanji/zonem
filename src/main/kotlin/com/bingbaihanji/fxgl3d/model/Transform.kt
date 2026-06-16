package com.bingbaihanji.fxgl3d.model

import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/** 场景对象的变换数据，包含位置、旋转和缩放 */
class Transform {
    val position: Vector3f = Vector3f(0f, 0f, 0f)
    val rotation: Quaternionf = Quaternionf()
    val scale: Vector3f = Vector3f(1f, 1f, 1f)

    @Volatile
    private var dirty = true
    private val cachedMatrix = Matrix4f()

    /** 外部直接修改 position/rotation/scale 后必须调用此方法以触达缓存失效 */
    fun markDirty() {
        dirty = true
    }

    /** 获取变换矩阵（平移 * 旋转 * 缩放），缓存结果避免每帧重算 */
    fun getMatrix(dest: Matrix4f = Matrix4f()): Matrix4f {
        if (dirty) {
            cachedMatrix.translationRotateScale(position, rotation, scale)
            dirty = false
        }
        return dest.set(cachedMatrix)
    }

    /** 重置变换为单位状态 */
    fun reset() {
        position.set(0f, 0f, 0f)
        rotation.identity()
        scale.set(1f, 1f, 1f)
        dirty = true
    }

    /** 获取旋转的欧拉角（度，XYZ 顺序） */
    fun getEulerDegrees(): Vector3f {
        val euler = Vector3f()
        rotation.getEulerAnglesXYZ(euler)
        euler.mul(180f / Math.PI.toFloat())
        return euler
    }

    /** 从欧拉角（度，XYZ 顺序）设置旋转 */
    fun setEulerDegrees(x: Float, y: Float, z: Float) {
        rotation.rotationXYZ(
            x * Math.PI.toFloat() / 180f,
            y * Math.PI.toFloat() / 180f,
            z * Math.PI.toFloat() / 180f
        )
        dirty = true
    }

    /** 获取世界矩阵，可组合父级变换 */
    fun getWorldMatrix(parentTransform: Transform? = null): Matrix4f {
        val local = getMatrix()
        if (parentTransform != null) {
            val parentMat = parentTransform.getMatrix()
            return parentMat.mul(local, Matrix4f())
        }
        return local
    }
}
