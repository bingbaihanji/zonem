package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.api.structure.Bounds3;

public record ModelInfo(
        int vertexCount,
        int triangleCount,
        boolean hasNormals,
        boolean hasTexCoords,
        boolean hasColors,
        Bounds3 bounds) {
}
