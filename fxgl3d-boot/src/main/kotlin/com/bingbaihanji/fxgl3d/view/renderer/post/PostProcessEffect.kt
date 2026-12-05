package com.bingbaihanji.fxgl3d.view.renderer.post

import com.bingbaihanji.fxgl3d.util.Disposable

/** 后处理特效接口，定义特效的初始化与应用方法。 */
interface PostProcessEffect : Disposable {
    fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int)
}
