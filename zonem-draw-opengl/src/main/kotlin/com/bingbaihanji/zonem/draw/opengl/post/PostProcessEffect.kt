package com.bingbaihanji.zonem.draw.opengl.post

import com.bingbaihanji.zonem.api.structure.RenderSettings

/** 后处理特效接口；[settings] 为当前帧纯数据快照，不得读取全局配置。 */
interface PostProcessEffect {
    fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings)

    fun dispose()
}
