package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex

/**
 * LOD 级别生成：委托 [MeshSimplification] 的 QEM 内核（单一实现，共用优先队列与面表维护）。
 * 在模型加载时由 SceneManager.scheduleLodGeneration 调用。
 */
object LODGenerator {

    data class SimplifiedMesh(
        val vertices: List<Vertex>,
        val indices: List<Int>,
    )

    /**
     * 为网格生成 LOD 级别。每个 [targetRatios] 生成一级，例如 [0.5, 0.25] → LOD1 + LOD2。
     * 各级均从原始网格独立简化（非级联）。
     */
    fun generateLODs(mesh: Mesh, targetRatios: FloatArray = floatArrayOf(0.5f, 0.25f)): List<SimplifiedMesh> {
        val results = mutableListOf<SimplifiedMesh>()
        val baseTris = mesh.indices.size / 3
        for (ratio in targetRatios) {
            val targetTri = (baseTris * ratio).toInt().coerceAtLeast(3)
            if (baseTris <= targetTri) {
                results.add(SimplifiedMesh(mesh.vertices, mesh.indices))
                continue
            }
            val s = MeshSimplification.simplifyMesh(mesh.vertices, mesh.indices.toIntArray(), ratio)
            results.add(SimplifiedMesh(s.vertices, s.indices.asList()))
        }
        return results
    }
}
