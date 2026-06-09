package com.bingbaihanji.fxgl3d.animation

import org.joml.Quaternionf
import org.joml.Vector3f

/** 动画剪辑：包含名称、时长、每秒刻度和所有通道数据 */
data class AnimationClip(
    val name: String,
    val duration: Double,
    val ticksPerSecond: Double,
    val channels: List<AnimationChannel>,
)

/** 动画通道：对应一个节点（SceneObject）的位置、旋转和缩放关键帧集合 */
data class AnimationChannel(
    val nodeName: String,
    val positionKeys: List<VectorKey<Vector3f>>,
    val rotationKeys: List<QuatKey>,
    val scalingKeys: List<VectorKey<Vector3f>>,
)

/** 向量类型关键帧：时间点和泛型值 */
data class VectorKey<T>(val time: Double, val value: T)

/** 四元数类型关键帧：时间点和旋转值 */
data class QuatKey(val time: Double, val value: Quaternionf)

