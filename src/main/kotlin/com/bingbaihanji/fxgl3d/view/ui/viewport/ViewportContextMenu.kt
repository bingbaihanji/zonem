package com.bingbaihanji.fxgl3d.view.ui.viewport

import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import javafx.scene.Node
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem

/** 视口右键菜单构建器。提供显示/隐藏线框、法线、网格、PBR 渲染等切换选项。 */
object ViewportContextMenu {
    fun show(anchor: Node, screenX: Double, screenY: Double, sceneManager: SceneManager) {
        ContextMenu().apply {
            items.addAll(
                MenuItem("重置视角").apply {
                    setOnAction { sceneManager.resetCamera() }
                },
                SeparatorMenuItem(),
                CheckMenuItem("线框").apply {
                    isSelected = Config.render.showWireframe
                    setOnAction { Config.update { it.copy(showWireframe = isSelected) } }
                },
                CheckMenuItem("法线").apply {
                    isSelected = Config.render.showNormals
                    setOnAction { Config.update { it.copy(showNormals = isSelected) } }
                },
                CheckMenuItem("网格").apply {
                    isSelected = Config.render.showGrid
                    setOnAction { Config.update { it.copy(showGrid = isSelected) } }
                },
                SeparatorMenuItem(),
                CheckMenuItem("PBR 渲染").apply {
                    isSelected = Config.render.usePBR
                    setOnAction { Config.update { it.copy(usePBR = isSelected) } }
                },
                SeparatorMenuItem(),
                CheckMenuItem("天空盒").apply {
                    isSelected = Config.render.showSkybox
                    setOnAction { Config.update { it.copy(showSkybox = isSelected) } }
                },
                CheckMenuItem("SSAO").apply {
                    isSelected = Config.render.ssaoEnabled
                    setOnAction { Config.update { it.copy(ssaoEnabled = isSelected) } }
                },
                CheckMenuItem("雾效").apply {
                    isSelected = Config.render.fogMode > 0
                    setOnAction { Config.update { it.copy(fogMode = if (isSelected) 1 else 0) } }
                },
                CheckMenuItem("后处理").apply {
                    isSelected = Config.render.postProcessing
                    setOnAction { Config.update { it.copy(postProcessing = isSelected) } }
                },
            )
        }.show(anchor, screenX, screenY)
    }
}
