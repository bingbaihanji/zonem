package com.bingbaihanji.fxgl3d.view.ui.panels.texture

/** 一个贴图槽位的元数据（只保留路径，预览由 JavaFX Image 按路径加载） */
data class TextureSlot(
    val label: String,        // "漫反射 [0]"
    val mtlField: String,     // "map_Kd"
    val path: String?,        // 绝对路径
    val materialName: String?,
    val meshIndex: Int,
)
