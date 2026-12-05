package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.model.AnimationClip
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.animation.AnimationTimer
import javafx.geometry.Pos
import javafx.scene.control.*
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import javafx.util.StringConverter

/** 动画面板，控制动画播放、速度、循环等参数，支持多动画切换。 */
class AnimationPanel(private val sceneManager: SceneManager) : VBox(4.0), Disposable {
    private val player get() = sceneManager.animationPlayer
    private val title = Label("动画").apply { style = "-fx-font-weight: bold; -fx-font-size: 12px;" }
    private val clipCombo = ComboBox<AnimationClip>().apply {
        prefWidth = 204.0
        converter = object : StringConverter<AnimationClip>() {
            override fun toString(c: AnimationClip?) = c?.name ?: ""
            override fun fromString(s: String?) = null
        }
    }
    private val timeLabel = Label("0.0s / 0.0s")
    private val progress = Slider(0.0, 1.0, 0.0).apply { prefWidth = 170.0 }
    private val speedBox = HBox(
        4.0, Label("速度"),
        Spinner(SpinnerValueFactory.DoubleSpinnerValueFactory(0.1, 5.0, 1.0, 0.1)).apply {
            prefWidth = 65.0; isEditable = true
            valueProperty().addListener { _, _, v -> player.speed = v.toFloat() }
        }
    ).apply { alignment = Pos.CENTER }
    private val loopCheck = CheckBox("循环").apply { isSelected = true }
    private var updatingUI = false
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private val timer = object : AnimationTimer() {
        override fun handle(now: Long) {
            refreshUI()
        }
    }

    init {
        prefWidth = 220.0
        style = "-fx-padding: 8; -fx-background-color: #181825; -fx-border-color: #313244; -fx-border-width: 1 0 0 0;"

        val controls = HBox(
            6.0,
            Button("▶").apply {
                setOnAction { player.play() }; style = "-fx-font-size: 11px; -fx-padding: 1 7;"
            },
            Button("⏸").apply {
                setOnAction { player.pause() }; style = "-fx-font-size: 11px; -fx-padding: 1 7;"
            },
            Button("⏹").apply {
                setOnAction { player.stop() }; style = "-fx-font-size: 11px; -fx-padding: 1 7;"
            },
        ).apply { alignment = Pos.CENTER }

        // 切换动画：从头开始播放所选 clip
        clipCombo.setOnAction {
            val selected = clipCombo.selectionModel.selectedItem ?: return@setOnAction
            if (updatingUI) return@setOnAction
            player.currentClip = selected
            player.currentTime = 0.0
            player.play()
        }

        progress.valueProperty().addListener { _, _, v ->
            if (!updatingUI && player.currentClip != null)
                player.currentTime = v.toDouble() * (player.currentClip!!.duration)
        }
        loopCheck.setOnAction { player.loop = loopCheck.isSelected }
        loopCheck.isSelected = player.loop

        children.addAll(title, clipCombo, timeLabel, progress, controls, speedBox, loopCheck)
        isVisible = false; isManaged = false

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
            val obj = event.sceneObject
            val clips = obj?.animations ?: emptyList()
            val hasAnim = clips.isNotEmpty()
            isVisible = hasAnim; isManaged = hasAnim
            if (hasAnim) {
                updatingUI = true
                clipCombo.items.setAll(clips)
                // 同步显示当前正在播放的 clip（或默认第一个）
                val current = player.currentClip
                clipCombo.selectionModel.select(if (current != null && clips.contains(current)) current else clips.first())
                updatingUI = false
            }
        }

        // 每帧刷新进度条和时间标签
        timer.start()
    }

    private fun refreshUI() {
        val clip = player.currentClip ?: return
        updatingUI = true
        progress.value = if (clip.duration > 0) player.currentTime / clip.duration else 0.0
        timeLabel.text = "${"%.1f".format(player.currentTime)}s / ${"%.1f".format(clip.duration)}s"
        updatingUI = false
    }

    override fun dispose() {
        timer.stop()
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }
}
