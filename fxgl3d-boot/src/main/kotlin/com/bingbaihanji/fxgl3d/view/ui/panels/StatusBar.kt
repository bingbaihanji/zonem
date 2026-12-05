package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.ProcessingFinishedEvent
import com.bingbaihanji.fxgl3d.controller.ProcessingProgressEvent
import com.bingbaihanji.fxgl3d.controller.ProcessingStartedEvent
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.StatusMessageEvent
import com.bingbaihanji.fxgl3d.controller.TaskRunner
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ProgressBar
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority

/**
 * 状态栏：帧率/对象/三角面统计 + 长任务进度条与取消按钮 + 后台（LOD）任务指示。
 * 进度经 ProcessingProgressEvent 更新（限频 ≤10Hz）；message 空串表示沿用上一条文案。
 */
class StatusBar(private val sceneManager: SceneManager) : HBox(16.0), Disposable {
    private val fpsLabel = Label("帧率: --")
    private val objectsLabel = Label("对象: 0")
    private val trisLabel = Label("三角面: 0")

    private val progressBar = ProgressBar(0.0).apply {
        prefWidth = 160.0
        isVisible = false
        isManaged = false
    }
    private val msgLabel = Label("")
    private val cancelButton = Button("取消").apply {
        isVisible = false
        isManaged = false
        setOnAction { TaskRunner.cancelCurrent() }
    }

    private val bgIndicator = Label("").apply {
        isVisible = false
        isManaged = false
    }
    private val bgCancelButton = Button("取消").apply {
        isVisible = false
        isManaged = false
        setOnAction { TaskRunner.cancelBackground() }
    }

    private var bgLabelText = ""   // 后台任务名（Started 时记录，progress 更新百分比）
    private val subscriptions = mutableListOf<EventBus.Subscription>()

    init {
        style = "-fx-padding: 4 8;"
        children.addAll(fpsLabel, objectsLabel, trisLabel, progressBar, msgLabel, cancelButton, bgIndicator, bgCancelButton)
        HBox.setHgrow(msgLabel, Priority.ALWAYS)

        subscriptions.add(EventBusUiAdapter.subscribeUI<StatusMessageEvent> { event ->
            msgLabel.text = event.text
        })
        subscriptions.add(EventBusUiAdapter.subscribeUI<ProcessingStartedEvent> { event ->
            if (event.background) {
                bgLabelText = event.label
                bgIndicator.text = event.label
                bgIndicator.isVisible = true; bgIndicator.isManaged = true
                bgCancelButton.isVisible = true; bgCancelButton.isManaged = true
            } else {
                progressBar.progress = 0.0
                progressBar.isVisible = true; progressBar.isManaged = true
                cancelButton.isVisible = true; cancelButton.isManaged = true
            }
        })
        subscriptions.add(EventBusUiAdapter.subscribeUI<ProcessingProgressEvent> { event ->
            if (event.background) {
                if (bgIndicator.isVisible) {
                    bgIndicator.text = "%s %d%%".format(bgLabelText, (event.fraction * 100).toInt())
                }
            } else {
                progressBar.progress = event.fraction.toDouble()
                if (event.message.isNotBlank()) msgLabel.text = event.message
            }
        })
        subscriptions.add(EventBusUiAdapter.subscribeUI<ProcessingFinishedEvent> { event ->
            if (event.background) {
                bgIndicator.isVisible = false; bgIndicator.isManaged = false
                bgCancelButton.isVisible = false; bgCancelButton.isManaged = false
            } else {
                progressBar.isVisible = false; progressBar.isManaged = false
                cancelButton.isVisible = false; cancelButton.isManaged = false
            }
        })
    }

    fun updateFps(fps: Double) {
        fpsLabel.text = "帧率: %.0f".format(fps)
        objectsLabel.text = "对象: ${sceneManager.sceneGraph.allObjects.size}"
        trisLabel.text = "三角面: ${sceneManager.sceneGraph.totalTriangles}"
    }

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }
}
