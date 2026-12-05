package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;

import java.util.List;

/** 一条测量记录：折线顶点与颜色。 */
public record MeasurementData(List<Vector3f> points, Rgba color) {
}
