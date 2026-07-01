package com.bingbaihanji.fxgl3d.view.ui

import javafx.scene.Scene

/** 暗色主题工具。对独立 Scene 的窗口（Stage、Dialog 等）统一注入 CSS。 */
object DarkTheme {
    val CSS = javaClass.getResource("/styles/dark-theme.css")!!.toExternalForm()

    /** 对已有 Scene 注入暗色主题样式表。 */
    fun applyTo(scene: Scene) {
        if (!scene.stylesheets.contains(CSS)) scene.stylesheets.add(CSS)
    }
}
