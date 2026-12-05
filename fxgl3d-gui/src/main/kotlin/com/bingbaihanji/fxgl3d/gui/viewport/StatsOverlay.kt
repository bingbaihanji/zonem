package com.bingbaihanji.fxgl3d.gui.viewport

import com.bingbaihanji.fxgl3d.gui.settings.Config
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.control.Label
import javafx.scene.layout.StackPane

/** 渲染统计覆盖层：视口左上角显示 FPS、三角面数和 DrawCall 数量。 */
class StatsOverlay : StackPane() {
    private val label = Label()

    init {
        label.style = "-fx-background-color: rgba(0,0,0,0.5); " +
                "-fx-text-fill: white; " +
                "-fx-font-family: 'Consolas', monospace; " +
                "-fx-font-size: 12px; " +
                "-fx-padding: 4 8 4 8;"
        children.add(label)
        StackPane.setAlignment(label, Pos.TOP_LEFT)
        StackPane.setMargin(label, Insets(8.0))
        isMouseTransparent = true
        label.isVisible = false
    }

    private val frameTimes = ArrayDeque<Long>()
    private var lastUpdate = System.nanoTime()
    private var frameCounter = 0
    var currentFps: Float = 0f
        private set
    var estimatedTextureMemMB: Float = 0f
        private set

    fun update(triangleCount: Int, drawCalls: Int) {
        val now = System.nanoTime()
        frameTimes.addLast(now - lastUpdate)
        lastUpdate = now
        if (frameTimes.size > 30) frameTimes.removeFirst()

        if (!Config.render.showStats) {
            if (label.isVisible) Platform.runLater { label.isVisible = false }
            return
        }

        frameCounter++
        // Update display every ~15 frames to reduce allocations
        if (frameCounter % 15 != 0) return

        if (frameTimes.isEmpty()) return
        val avgNanos = frameTimes.average().toLong()
        val fps = if (avgNanos > 0) 1_000_000_000.0 / avgNanos else 0.0
        currentFps = fps.toFloat()
        val text = String.format("FPS: %3d | Tris: %,d | Draws: %d", fps.toInt(), triangleCount, drawCalls)

        Platform.runLater {
            label.text = text
            label.isVisible = true
        }
    }
}
