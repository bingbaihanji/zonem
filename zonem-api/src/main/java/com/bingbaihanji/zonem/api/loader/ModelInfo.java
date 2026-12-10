package com.bingbaihanji.zonem.api.loader;

import com.bingbaihanji.zonem.api.structure.Bounds3;

public record ModelInfo(
        int vertexCount,
        int triangleCount,
        boolean hasNormals,
        boolean hasTexCoords,
        boolean hasColors,
        Bounds3 bounds) {
}
