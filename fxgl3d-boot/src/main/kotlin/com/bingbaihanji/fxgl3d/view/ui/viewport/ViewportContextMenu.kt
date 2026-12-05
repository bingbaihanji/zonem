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
                    isSelected = Config.showWireframeProperty.get()
                    setOnAction { Config.showWireframeProperty.set(isSelected) }
                },
                CheckMenuItem("法线").apply {
                    isSelected = Config.showNormalsProperty.get()
                    setOnAction { Config.showNormalsProperty.set(isSelected) }
                },
                CheckMenuItem("网格").apply {
                    isSelected = Config.showGridProperty.get()
                    setOnAction { Config.showGridProperty.set(isSelected) }
                },
                SeparatorMenuItem(),
                CheckMenuItem("PBR 渲染").apply {
                    isSelected = Config.usePBRProperty.get()
                    setOnAction { Config.usePBRProperty.set(isSelected) }
                },
                SeparatorMenuItem(),
                CheckMenuItem("天空盒").apply {
                    isSelected = Config.showSkyboxProperty.get()
                    setOnAction { Config.showSkyboxProperty.set(isSelected) }
                },
                CheckMenuItem("SSAO").apply {
                    isSelected = Config.ssaoEnabledProperty.get()
                    setOnAction { Config.ssaoEnabledProperty.set(isSelected) }
                },
                CheckMenuItem("雾效").apply {
                    isSelected = Config.fogEnabledProperty.get()
                    setOnAction { Config.fogEnabledProperty.set(isSelected) }
                },
                CheckMenuItem("后处理").apply {
                    isSelected = Config.postProcessingProperty.get()
                    setOnAction { Config.postProcessingProperty.set(isSelected) }
                },
            )
        }.show(anchor, screenX, screenY)
    }
}
