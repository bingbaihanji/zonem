package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SceneManager
import javafx.scene.control.Label
import javafx.scene.layout.HBox

/** 状态栏，显示帧率、对象数量和三角面数量。 */
class StatusBar(private val sceneManager: SceneManager) : HBox(16.0) {
    private val fpsLabel = Label("帧率: --")
    private val objectsLabel = Label("对象: 0")
    private val trisLabel = Label("三角面: 0")

    private val msgLabel = Label("")

    init {
        style = "-fx-padding: 4 8; -fx-background-color: #e0e0e0; -fx-font-size: 11px;"
        children.addAll(fpsLabel, objectsLabel, trisLabel, msgLabel)
        com.bingbaihanji.fxgl3d.util.EventBus.subscribe<com.bingbaihanji.fxgl3d.scene.StatusMessageEvent> { event ->
            javafx.application.Platform.runLater {
                msgLabel.text = event.text
            }
        }
    }

    fun updateFps(fps: Double) {
        fpsLabel.text = "帧率: %.0f".format(fps)
        objectsLabel.text = "对象: ${sceneManager.sceneGraph.allObjects.size}"
        trisLabel.text = "三角面: ${sceneManager.sceneGraph.totalTriangles}"
    }
}
