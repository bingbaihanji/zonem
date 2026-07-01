package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.StatusMessageEvent
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Label
import javafx.scene.layout.HBox

/** 状态栏，显示帧率、对象数量和三角面数量。 */
class StatusBar(private val sceneManager: SceneManager) : HBox(16.0), Disposable {
    private val fpsLabel = Label("帧率: --")
    private val objectsLabel = Label("对象: 0")
    private val trisLabel = Label("三角面: 0")

    private val msgLabel = Label("")
    private val subscription: EventBus.Subscription

    init {
        style = "-fx-padding: 4 8;"
        children.addAll(fpsLabel, objectsLabel, trisLabel, msgLabel)
        subscription = EventBus.subscribeUI<StatusMessageEvent> { event ->
            msgLabel.text = event.text
        }
    }

    fun updateFps(fps: Double) {
        fpsLabel.text = "帧率: %.0f".format(fps)
        objectsLabel.text = "对象: ${sceneManager.sceneGraph.allObjects.size}"
        trisLabel.text = "三角面: ${sceneManager.sceneGraph.totalTriangles}"
    }

    override fun dispose() {
        subscription.close()
    }
}
