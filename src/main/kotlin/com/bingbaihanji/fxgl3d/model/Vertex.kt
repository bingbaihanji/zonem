package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

enum class RenderMode { TRIANGLES, POINTS, LINES }

/** 顶点数据，包含位置、法线、纹理坐标、颜色、切线和骨骼信息 */
data class Vertex(
    val position: Vector3f,
    val normal: Vector3f = Vector3f(0f, 1f, 0f),
    val texCoords: FloatArray = floatArrayOf(0f, 0f),
    val color: FloatArray? = null,
    val boneIds: IntArray = intArrayOf(-1, -1, -1, -1),
    val boneWeights: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
    val tangent: FloatArray = floatArrayOf(1f, 0f, 0f, 1f),  // xyz=切线方向 w=手性
) {
    fun addBoneData(boneId: Int, weight: Float) {
        for (i in boneIds.indices) {
            if (boneIds[i] < 0) {
                boneIds[i] = boneId
                boneWeights[i] = weight
                return
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Vertex) return false
        return position == other.position &&
                normal == other.normal &&
                texCoords.contentEquals(other.texCoords) &&
                (color?.contentEquals(other.color ?: floatArrayOf()) ?: (other.color == null)) &&
                boneIds.contentEquals(other.boneIds) &&
                boneWeights.contentEquals(other.boneWeights) &&
                tangent.contentEquals(other.tangent)
    }

    override fun hashCode(): Int {
        var result = position.hashCode()
        result = 31 * result + normal.hashCode()
        result = 31 * result + texCoords.contentHashCode()
        result = 31 * result + (color?.contentHashCode() ?: 0)
        result = 31 * result + boneIds.contentHashCode()
        result = 31 * result + boneWeights.contentHashCode()
        result = 31 * result + tangent.contentHashCode()
        return result
    }
}
