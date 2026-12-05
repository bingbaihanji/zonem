package com.bingbaihanji.fxgl3d.api.structure;

/** 顶点格式。当前只有标准 16 float 布局。 */
public enum VertexFormat {
    STANDARD_16F(16);

    private final int floatCount;

    VertexFormat(int floatCount) {
        this.floatCount = floatCount;
    }

    public int getFloatCount() {
        return floatCount;
    }
}
