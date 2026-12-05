package com.bingbaihanji.fxgl3d.core.transformed.dto

/** 每帧 GPU 性能统计数据。由 ViewportPanel 发布，GPUProfiler 消费。 */
data class GpuStatsEvent(
    val timestamp: Long,       // System.nanoTime()
    val fps: Float,            // 帧率
    val frameTimeMs: Float,    // 帧耗时 (ms)
    val drawCalls: Int,        // 绘制调用数
    val triangles: Int,        // 三角面数
    val vertices: Int,         // 顶点数
    val objects: Int,          // 可见对象数
    val textureMemMB: Float,   // 纹理显存估算 (MB)
)
