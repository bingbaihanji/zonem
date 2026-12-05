package com.bingbaihanji.fxgl3d.view.ui.toolbar

import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.FileDialog
import com.bingbaihanji.fxgl3d.view.ui.DarkTheme
import javafx.scene.control.*
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.stage.Stage

/** 主工具栏，提供打开、重置、清空等快捷操作。 */
class MainToolBar(
    private val stage: Stage,
    private val sceneManager: SceneManager,
) : ToolBar() {
    private fun icon(name: String) = ImageView(Image(javaClass.getResourceAsStream("/icon/$name.png"))).apply {
        fitWidth = 16.0; fitHeight = 16.0; isPreserveRatio = true
    }

    private fun presetBtn(text: String, preset: ArcballCamera.CameraPreset) = Button(text).apply {
        setOnAction { sceneManager.camera.lookAtPreset(preset) }
    }

    init {
        items.addAll(
            Button("", icon("open")).apply {
                tooltip = Tooltip("打开模型")
                setOnAction { FileDialog.openModel(stage)?.let { sceneManager.loadModel(it) } }
            },
            Button("", icon("save")).apply {
                tooltip = Tooltip("保存项目")
                setOnAction {
                    val chooser = javafx.stage.FileChooser().apply {
                        title = "保存项目"
                        extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("FX3D 项目", "*.fx3d"))
                        initialFileName = "project.fx3d"
                    }
                    chooser.showSaveDialog(stage)?.let { sceneManager.saveProject(it.absolutePath) }
                }
            },
            Button("", icon("clear")).apply {
                tooltip = Tooltip("清空场景")
                setOnAction {
                    if (sceneManager.sceneGraph.allObjects.isEmpty()) return@setOnAction
                    val alert = Alert(
                        Alert.AlertType.CONFIRMATION,
                        "确定要清空所有已加载的模型吗？",
                        ButtonType.YES,
                        ButtonType.NO
                    )
                    alert.dialogPane.stylesheets.add(DarkTheme.CSS)
                    alert.title = "清空场景"
                    alert.showAndWait().ifPresent { result ->
                        if (result == ButtonType.YES) sceneManager.clearAll()
                    }
                }
            },
            Separator(),
            ToggleButton("", icon("wireframe")).apply {
                tooltip = Tooltip("线框模式 (W)")
                setOnAction { Config.update { it.copy(showWireframe = isSelected) } }
            },
            ToggleButton("", icon("normal")).apply {
                tooltip = Tooltip("法线可视化 (N)")
                setOnAction { Config.update { it.copy(showNormals = isSelected) } }
            },
            ToggleButton("", icon("trackball3D")).apply {
                tooltip = Tooltip("轨迹球")
                isSelected = Config.render.showTrackball
                setOnAction { Config.update { it.copy(showTrackball = isSelected) } }
            },
            Separator(),
            presetBtn("前", ArcballCamera.CameraPreset.FRONT),
            presetBtn("后", ArcballCamera.CameraPreset.BACK),
            presetBtn("左", ArcballCamera.CameraPreset.LEFT),
            presetBtn("右", ArcballCamera.CameraPreset.RIGHT),
            presetBtn("上", ArcballCamera.CameraPreset.TOP),
            presetBtn("下", ArcballCamera.CameraPreset.BOTTOM),
        )
    }
}
