package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;

/** 点光源快照。 */
public record PointLightData(
        Vector3f position, Rgba color, float intensity, float attenuation) {
}
