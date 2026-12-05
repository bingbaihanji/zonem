package com.bingbaihanji.fxgl3d.view.ui.panels.texture

import com.bingbaihanji.fxgl3d.graphics.Texture

/** 一个贴图槽位的元数据 */
data class TextureSlot(
    val label: String,        // "漫反射 [0]"
    val mtlField: String,     // "map_Kd"
    val path: String?,        // 绝对路径
    val materialName: String?,
    val gpuTexture: Texture?, // 已上传到 GPU 的纹理
    val meshIndex: Int,
)
