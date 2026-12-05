package com.bingbaihanji.fxgl3d.api.structure;

/** 渲染统计快照。字段可按现有 GPUProfiler 输出增补，但必须是纯数据。 */
public record RenderStats(
        float frameTimeMs,
        float gpuTimeMs,
        int drawCalls,
        long triangleCount,
        long pointCount) {

    public static RenderStats empty() {
        return new RenderStats(0f, 0f, 0, 0L, 0L);
    }
}
