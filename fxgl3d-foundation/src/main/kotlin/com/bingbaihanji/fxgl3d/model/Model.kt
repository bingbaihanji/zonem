package com.bingbaihanji.fxgl3d.model

import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

/** 模型数据，包含名称、网格列表、材质列表和包围盒 */
data class Model(
    val name: String,
    val meshes: List<Mesh>,
    val materials: List<Material> = listOf(Material()),
    val boundingBox: AABB = computeAABB(meshes),
) {
    val totalVertices: Int get() = meshes.sumOf { it.vertexCount }
    val totalTriangles: Int get() = meshes.sumOf { it.triangleCount }

    companion object {
        /** 根据网格顶点计算轴对齐包围盒 */
        fun computeAABB(meshes: List<Mesh>): AABB {
            val allVerts = meshes.flatMap { it.vertices }
            if (allVerts.isEmpty()) return AABB(Vector3f(0f), Vector3f(0f))
            val min = Vector3f(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val max = Vector3f(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            allVerts.forEach { v ->
                min.x = minOf(min.x, v.position.x)
                min.y = minOf(min.y, v.position.y)
                min.z = minOf(min.z, v.position.z)
                max.x = maxOf(max.x, v.position.x)
                max.y = maxOf(max.y, v.position.y)
                max.z = maxOf(max.z, v.position.z)
            }
            return AABB(min, max)
        }
    }
}
