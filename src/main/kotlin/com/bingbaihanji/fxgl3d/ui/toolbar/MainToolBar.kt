package com.bingbaihanji.fxgl3d.ui.toolbar

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.FileDialog
import javafx.scene.control.*
import javafx.stage.Stage

/** 主工具栏，提供打开、重置、清空等快捷操作。 */
class MainToolBar(
    private val stage: Stage,
    private val sceneManager: SceneManager,
) : ToolBar() {
    init {
        items.addAll(
            Button("打开").apply {
                setOnAction {
                    FileDialog.openModel(stage)?.let { sceneManager.loadModel(it) }
                }
            },
            Button("重置").apply {
                setOnAction { sceneManager.resetCamera() }
            },
            Button("清空").apply {
                setOnAction {
                    if (sceneManager.sceneGraph.allObjects.isEmpty()) return@setOnAction
                    val alert = Alert(
                        Alert.AlertType.CONFIRMATION,
                        "确定要清空所有已加载的模型吗？",
                        ButtonType.YES,
                        ButtonType.NO
                    )
                    alert.title = "清空场景"
                    alert.showAndWait().ifPresent { result ->
                        if (result == ButtonType.YES) sceneManager.clearAll()
                    }
                }
            },
            Separator(),
            ToggleButton("线框").apply {
                setOnAction { Config.update { it.copy(showWireframe = isSelected) } }
            },
            ToggleButton("法线").apply {
                setOnAction { Config.update { it.copy(showNormals = isSelected) } }
            },
            ToggleButton("轨迹球").apply {
                isSelected = Config.render.showTrackball
                setOnAction { Config.update { it.copy(showTrackball = isSelected) } }
            },
            Separator(),
            Button("前").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.FRONT) }
            },
            Button("后").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.BACK) }
            },
            Button("左").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.LEFT) }
            },
            Button("右").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.RIGHT) }
            },
            Button("上").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.TOP) }
            },
            Button("下").apply {
                style = "-fx-font-size: 10px; -fx-padding: 2 6;"
                setOnAction { sceneManager.camera.lookAtPreset(com.bingbaihanji.fxgl3d.camera.ArcballCamera.CameraPreset.BOTTOM) }
            },
        )
    }
}
