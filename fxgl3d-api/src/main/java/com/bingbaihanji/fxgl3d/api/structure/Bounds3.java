package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;

/** 轴对齐包围盒，替代 foundation 中的 kotlin.Pair AABB。 */
public record Bounds3(
        float minX, float minY, float minZ,
        float maxX, float maxY, float maxZ) {

    public static Bounds3 empty() {
        return new Bounds3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
    }

    public static Bounds3 of(Vector3f min, Vector3f max) {
        return new Bounds3(min.x, min.y, min.z, max.x, max.y, max.z);
    }

    public boolean isEmpty() {
        return minX > maxX || minY > maxY || minZ > maxZ;
    }
}
