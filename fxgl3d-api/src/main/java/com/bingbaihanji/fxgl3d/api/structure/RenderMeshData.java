package com.bingbaihanji.fxgl3d.api.structure;

import org.jspecify.annotations.Nullable;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** 一次网格上传所需的 CPU 数据，仅几何，不包含材质。
 *  vertices 为 null 时表示 LOD 共享 base 的顶点 VBO（点云 LOD）。 */
public final class RenderMeshData {
    private final @Nullable FloatBuffer vertices;
    private final IntBuffer indices;
    private final int vertexCount;
    private final int indexCount;
    private final VertexFormat format;
    private final PrimitiveTopology topology;

    public RenderMeshData(@Nullable FloatBuffer vertices, IntBuffer indices,
                          int vertexCount, int indexCount,
                          VertexFormat format, PrimitiveTopology topology) {
        this.vertices = vertices;
        this.indices = indices;
        this.vertexCount = vertexCount;
        this.indexCount = indexCount;
        this.format = format;
        this.topology = topology;
    }

    public @Nullable FloatBuffer getVertices() { return vertices; }
    public IntBuffer getIndices() { return indices; }
    public int getVertexCount() { return vertexCount; }
    public int getIndexCount() { return indexCount; }
    public VertexFormat getFormat() { return format; }
    public PrimitiveTopology getTopology() { return topology; }
}
