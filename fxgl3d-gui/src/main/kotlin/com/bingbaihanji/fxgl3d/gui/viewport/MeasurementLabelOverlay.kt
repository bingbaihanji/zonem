package com.bingbaihanji.fxgl3d.gui.viewport

import com.bingbaihanji.fxgl3d.model.AngleMeasurement
import com.bingbaihanji.fxgl3d.model.DistanceMeasurement
import com.bingbaihanji.fxgl3d.model.Measurement
import com.bingbaihanji.fxgl3d.gui.settings.Config
import javafx.application.Platform
import javafx.scene.control.Label
import javafx.scene.layout.Pane
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f

/**
 * 测量标签覆盖层：将距离/角度标签投影到屏幕。
 * 距离标签显示在中点，角度标签显示在 armA（第二点）附近。
 * 实时预览时显示引导距离。
 */
class MeasurementLabelOverlay : Pane() {

    private val labels = mutableListOf<Label>()
    private val previewLabel = Label().apply {
        style = "-fx-background-color: rgba(0,0,0,0.5); -fx-text-fill: #00ffff; " +
                "-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-padding: 1 4;"
    }

    init {
        isMouseTransparent = true
        children.add(previewLabel)
        previewLabel.isVisible = false
    }

    fun update(
        measurements: List<Measurement>,
        previewPoint: Vector3f?,
        pendingPoints: List<Vector3f>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        viewportW: Int,
        viewportH: Int,
    ) {
        val needed = measurements.size
        while (labels.size < needed) {
            labels.add(Label().apply {
                style = "-fx-background-color: rgba(0,0,0,0.6); -fx-text-fill: #ffff00; " +
                        "-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-padding: 1 4;"
                isVisible = false
            })
        }
        while (labels.size > needed) {
            children.remove(labels.removeLast())
        }

        Platform.runLater {
            if (!Config.render.showMeasurements) {
                children.forEach { it.isVisible = false }; return@runLater
            }

            val vpMat = Matrix4f(projMatrix).mul(viewMatrix)

            // Confirmed measurement labels
            for (i in measurements.indices) {
                val m = measurements[i];
                val lbl = labels[i]
                val pos = when (m) {
                    is DistanceMeasurement -> Vector3f(m.first).add(m.second).mul(0.5f)
                    is AngleMeasurement -> m.labelPosition
                }
                val sx = projectX(pos, vpMat, viewportW)
                val sy = projectY(pos, vpMat, viewportH)
                lbl.text = m.label
                if (sx > 0 && sy > 0) {
                    lbl.layoutX = sx - 30; lbl.layoutY = sy - 24
                }
                if (!children.contains(lbl)) children.add(lbl)
                lbl.isVisible = true
            }

            // Live preview label
            if (previewPoint != null && pendingPoints.isNotEmpty()) {
                val last = pendingPoints.last()
                val mid = Vector3f(last).add(previewPoint).mul(0.5f)
                val sx = projectX(mid, vpMat, viewportW)
                val sy = projectY(mid, vpMat, viewportH)
                val dist = last.distance(previewPoint)
                val text = if (dist < 1f) "%.2f mm".format(dist * 1000f)
                else if (dist < 100f) "%.2f cm".format(dist * 100f)
                else "%.2f m".format(dist)
                previewLabel.text = text
                if (sx > 0 && sy > 0) {
                    previewLabel.layoutX = sx - 25; previewLabel.layoutY = sy - 20
                }
                previewLabel.isVisible = true
            } else {
                previewLabel.isVisible = false
            }
        }
    }

    private fun projectX(wp: Vector3f, vp: Matrix4f, vpW: Int): Double {
        val t = Vector4f(wp.x, wp.y, wp.z, 1f); vp.transform(t)
        if (kotlin.math.abs(t.w) < 1e-6f) return -1.0
        return ((t.x / t.w + 1.0) / 2.0 * vpW)
    }

    private fun projectY(wp: Vector3f, vp: Matrix4f, vpH: Int): Double {
        val t = Vector4f(wp.x, wp.y, wp.z, 1f); vp.transform(t)
        if (kotlin.math.abs(t.w) < 1e-6f) return -1.0
        return ((1.0 - t.y / t.w) / 2.0 * vpH)
    }
}
