package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;

/** 方向光快照。 */
public record DirectionalLightData(
        Vector3f direction, Rgba color, float intensity, boolean castsShadows) {
}
