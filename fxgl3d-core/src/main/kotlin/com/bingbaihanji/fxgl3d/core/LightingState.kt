package com.bingbaihanji.fxgl3d.core

import com.bingbaihanji.fxgl3d.api.structure.DirectionalLightData
import com.bingbaihanji.fxgl3d.api.structure.PointLightData
import com.bingbaihanji.fxgl3d.api.structure.Rgba
import org.joml.Vector3f
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 光照状态（core 侧）：环境光 + 方向光/点光源快照。
 * UI 线程可编辑，GL 线程每帧通过 [RenderFrameBuilder] 读取 CopyOnWrite 列表。
 */
class LightingState {
    @Volatile
    var ambientColor: Rgba = Rgba(0.45f, 0.47f, 0.5f, 1f)

    private val dirs = CopyOnWriteArrayList<DirectionalLightData>()
    private val points = CopyOnWriteArrayList<PointLightData>()

    init {
        // 默认值迁自 LightManager：单方向光、无点光源
        dirs.add(
            DirectionalLightData(
                Vector3f(-0.5f, -1.0f, -0.5f).normalize(),
                Rgba.WHITE,
                2.2f,
                true,
            )
        )
    }

    fun directionalLights(): List<DirectionalLightData> = dirs.toList()

    fun pointLights(): List<PointLightData> = points.toList()

    fun setDirectionalLights(list: List<DirectionalLightData>) {
        dirs.clear()
        dirs.addAll(list)
    }

    fun setPointLights(list: List<PointLightData>) {
        points.clear()
        points.addAll(list)
    }

    /** 原子替换指定方向光（越界时忽略）。 */
    fun updateDirectional(index: Int, block: (DirectionalLightData) -> DirectionalLightData) {
        val current = dirs.getOrNull(index) ?: return
        dirs[index] = block(current)
    }

    /** 原子替换指定点光源（越界时忽略）。 */
    fun updatePoint(index: Int, block: (PointLightData) -> PointLightData) {
        val current = points.getOrNull(index) ?: return
        points[index] = block(current)
    }
}
