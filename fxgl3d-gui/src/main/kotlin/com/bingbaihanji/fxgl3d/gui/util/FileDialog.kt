package com.bingbaihanji.fxgl3d.gui.util

import com.bingbaihanji.fxgl3d.core.SceneManager
import javafx.stage.FileChooser
import javafx.stage.Stage

/** 文件选择对话框工具，用于打开 3D 模型文件 */
object FileDialog {

    /** 打开文件选择对话框，过滤器来自 core 已注册加载器的扩展名 */
    fun openModel(stage: Stage): String? {
        val patterns = SceneManager.supportedExtensions().map { "*$it" }
        val chooser = FileChooser().apply {
            title = "打开 3D 模型"
            if (patterns.isNotEmpty()) {
                extensionFilters.add(FileChooser.ExtensionFilter("3D Models", patterns))
            }
            extensionFilters.add(FileChooser.ExtensionFilter("全部文件", "*.*"))
        }
        return chooser.showOpenDialog(stage)?.absolutePath
    }
}
