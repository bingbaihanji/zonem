package com.bingbaihanji.fxgl3d.model

import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

/** 模型部件：同一 o/g 分组下的一个或多个网格（按材质拆分）。 */
data class ModelPart(
    val name: String,
    val meshIndices: List<Int>,
)

/** 模型数据，包含名称、网格列表、材质列表和包围盒 */
data class Model(
    val name: String,
    val meshes: List<Mesh>,
    val materials: List<Material> = listOf(Material()),
    val boundingBox: AABB = computeAABB(meshes),
) {
    val totalVertices: Int get() = meshes.sumOf { it.vertexCount }
    val totalTriangles: Int get() = meshes.sumOf { it.triangleCount }

    /** 由网格的 partName 派生；空名称的网格各自成部件。 */
    val parts: List<ModelPart> = buildParts(meshes)

    private val partIndexByMesh: IntArray = IntArray(meshes.size) { -1 }.also { map ->
        parts.forEachIndexed { partIndex, part ->
            part.meshIndices.forEach { meshIndex -> map[meshIndex] = partIndex }
        }
    }

    /** 返回网格所属部件下标；非法下标返回 -1。 */
    fun partIndexForMesh(meshIndex: Int): Int = partIndexByMesh.getOrElse(meshIndex) { -1 }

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

        private fun buildParts(meshes: List<Mesh>): List<ModelPart> {
            val grouped = linkedMapOf<String, MutableList<Int>>()
            meshes.forEachIndexed { index, mesh ->
                val key = mesh.partName.trim().ifEmpty { "部件 ${index + 1}" }
                grouped.getOrPut(key) { mutableListOf() }.add(index)
            }
            return grouped.map { (name, indices) -> ModelPart(name, indices) }
        }
    }
}
