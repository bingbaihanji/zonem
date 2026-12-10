package com.bingbaihanji.zonem.gui.viewport

import com.bingbaihanji.zonem.core.SceneManager
import com.bingbaihanji.zonem.gui.settings.Config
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
                // 模型展示变换:网格化(仅线框) / 点云化(顶点散点),二者互斥
                CheckMenuItem("网格化(线框)").apply {
                    isSelected = Config.showWireframeProperty.get()
                    setOnAction {
                        Config.showWireframeProperty.set(isSelected)
                        if (isSelected) Config.showPointCloudProperty.set(false)
                    }
                },
                CheckMenuItem("点云化").apply {
                    isSelected = Config.showPointCloudProperty.get()
                    setOnAction {
                        Config.showPointCloudProperty.set(isSelected)
                        if (isSelected) Config.showWireframeProperty.set(false)
                    }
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
