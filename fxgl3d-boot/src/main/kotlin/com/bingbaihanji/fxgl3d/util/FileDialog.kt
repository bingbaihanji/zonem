package com.bingbaihanji.fxgl3d.util

import javafx.stage.FileChooser
import javafx.stage.Stage

/** 文件选择对话框工具，用于打开 3D 模型文件 */
object FileDialog {
    private val extFilter = FileChooser.ExtensionFilter(
        "3D Models", "*.glb", "*.gltf", "*.obj", "*.stl", "*.ply", "*.pcd"
    )

    /** 打开文件选择对话框，返回选中文件的路径 */
    fun openModel(stage: Stage): String? {
        val chooser = FileChooser().apply {
            title = "打开 3D 模型"
            extensionFilters.add(extFilter)
            extensionFilters.add(FileChooser.ExtensionFilter("全部文件", "*.*"))
        }
        return chooser.showOpenDialog(stage)?.absolutePath
    }
}
