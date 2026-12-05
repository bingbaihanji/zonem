package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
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
     * 各级均从原始网格独立简化（非级联）。各级进度映射到全局 [0,1] 的对应子区间。
     */
    fun generateLODs(
        mesh: Mesh,
        targetRatios: FloatArray = floatArrayOf(0.5f, 0.25f),
        signal: TaskSignal = TaskSignal.NONE,
    ): List<SimplifiedMesh> {
        val results = mutableListOf<SimplifiedMesh>()
        val baseTris = mesh.indices.size / 3
        for ((li, ratio) in targetRatios.withIndex()) {
            val targetTri = (baseTris * ratio).toInt().coerceAtLeast(3)
            if (baseTris <= targetTri) {
                results.add(SimplifiedMesh(mesh.vertices, mesh.indices))
                continue
            }
            // 把内层 0..1 进度映射到本级的子区间，保证全局单调推进
            val base = li.toFloat() / targetRatios.size
            val span = 1f / targetRatios.size
            val scoped = object : TaskSignal {
                override fun onProgress(fraction: Float, message: String) =
                    signal.onProgress(base + fraction * span, message)
                override fun ensureActive() = signal.ensureActive()
            }
            val s = MeshSimplification.simplifyMesh(mesh.vertices, mesh.indices.toIntArray(), ratio, scoped)
            results.add(SimplifiedMesh(s.vertices, s.indices.asList()))
        }
        return results
    }
}
