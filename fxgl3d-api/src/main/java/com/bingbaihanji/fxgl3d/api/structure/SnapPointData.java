package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;

/** 吸附点快照；placedAtNanos 用于按时间淡出。 */
public record SnapPointData(Vector3f position, long placedAtNanos) {
}
