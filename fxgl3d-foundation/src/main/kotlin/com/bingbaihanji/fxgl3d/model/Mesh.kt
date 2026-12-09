package com.bingbaihanji.fxgl3d.model

/** 网格数据，包含顶点列表、索引列表和渲染模式 */
data class Mesh(
    val vertices: List<Vertex>,
    val indices: List<Int>,
    val renderMode: RenderMode = RenderMode.TRIANGLES,
    val materialIndex: Int = 0,
    /** OBJ 的 o/g 分组名；空表示该网格独立成部件。 */
    val partName: String = "",
) {
    val triangleCount: Int get() = indices.size / 3
    val vertexCount: Int get() = vertices.size
    val hasNormals: Boolean get() = vertices.any { it.normal != org.joml.Vector3f(0f, 1f, 0f) }
    val hasTexCoords: Boolean get() = vertices.any { !it.texCoords.contentEquals(floatArrayOf(0f, 0f)) }
    val hasColors: Boolean get() = vertices.any { it.color != null }

    /** 翻转所有法线方向，返回新的网格副本 */
    fun flipNormals(): Mesh = copy(
        vertices = vertices.map {
            it.copy(normal = it.normal.mul(-1f, org.joml.Vector3f()))
        }
    )
}
