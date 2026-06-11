package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SceneObject
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.ScrollPane
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.BorderPane
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.stage.Stage
import java.io.File
import java.io.FileInputStream

/** 独立纹理查看器窗口，查看选中模型的各贴图，支持滚轮缩放。 */
class TextureViewer(private val obj: SceneObject) {
    private val stage = Stage()
    private var zoom = 1.0

    private val imageView = ImageView().apply {
        isPreserveRatio = true
        isSmooth = true
        style = "-fx-background-color: #333;"
    }

    private val statusLabel = Label("").apply {
        style = "-fx-text-fill: #aaa; -fx-font-size: 11px; -fx-padding: 4;"
    }

    private val scrollPane = ScrollPane().apply {
        style = "-fx-background-color: #333; -fx-fit-to-width: true; -fx-fit-to-height: true;"
        isPannable = true
        content = StackPane(imageView).apply { style = "-fx-background-color: #333;" }
    }

    private val comboBox = ComboBox<String>()

    private data class TexSlot(val label: String, val path: String?, val hasGpuTex: Boolean)

    init {
        val baseDir = obj.sourceDir
        val slots = mutableListOf<TexSlot>()

        for ((mi, entry) in obj.entries.withIndex()) {
            val suffix = if (obj.entries.size > 1) " [${mi}]" else ""
            fun add(label: String, path: String?, gpuTex: Any?) {
                if (gpuTex != null && !path.isNullOrBlank()) {
                    if (slots.none { it.path == path }) {
                        slots.add(TexSlot("$label$suffix", path, true))
                    }
                }
            }
            add("漫反射", entry.diffuseTexPath, entry.diffuseTexture)
            add("法线", entry.normalTexPath, entry.normalTexture)
            add("金属粗糙度", entry.metallicRoughnessTexPath, entry.metallicRoughnessTexture)
            add("AO", entry.aoTexPath, entry.aoTexture)
            add("自发光", entry.emissiveTexPath, entry.emissiveTexture)
        }

        if (slots.isEmpty()) {
            val mat = obj.model.materials.firstOrNull()
            fun addIf(path: String?, label: String) {
                if (!path.isNullOrBlank()) slots.add(TexSlot(label, path, false))
            }
            addIf(mat?.diffuseTexturePath, "漫反射 (Diffuse)")
            addIf(mat?.normalTexturePath, "法线 (Normal)")
            addIf(mat?.metallicRoughnessTexturePath, "金属粗糙度 (MetallicRoughness)")
            addIf(mat?.aoTexturePath, "AO")
            addIf(mat?.emissiveTexturePath, "自发光 (Emissive)")
        }

        comboBox.items.addAll(slots.map { it.label })
        if (slots.isNotEmpty()) comboBox.selectionModel.select(0)

        comboBox.setOnAction {
            val idx = comboBox.selectionModel.selectedIndex
            if (idx >= 0 && idx < slots.size) {
                zoom = 1.0
                loadTexture(slots[idx], baseDir)
            }
        }

        // Mouse wheel zoom
        scrollPane.addEventFilter(ScrollEvent.SCROLL) { e ->
            if (e.isControlDown) {
                val delta = if (e.deltaY > 0) 1.1 else 0.9
                zoom = (zoom * delta).coerceIn(0.1, 10.0)
                applyZoom()
                e.consume()
            }
        }

        val root = BorderPane().apply {
            top = VBox(4.0).apply {
                style = "-fx-padding: 6; -fx-background-color: #2d2d2d;"
                children.addAll(
                    Label("模型: ${obj.name}  |  Ctrl+滚轮缩放").apply {
                        style = "-fx-text-fill: #ddd; -fx-font-weight: bold;"
                    },
                    comboBox
                )
            }
            center = scrollPane
            bottom = statusLabel
        }

        stage.title = "纹理查看器 - ${obj.name}"
        stage.scene = javafx.scene.Scene(root, 700.0, 550.0)
        stage.show()

        if (slots.isEmpty()) {
            showError("该模型无贴图（可能为纯色材质或 GLB 内嵌纹理）")
        } else {
            loadTexture(slots[0], baseDir)
        }
    }

    private fun loadTexture(slot: TexSlot, baseDir: String?) {
        val path = slot.path
        if (path.isNullOrBlank()) { showError("无贴图路径"); return }
        if (path.startsWith("*")) { showError("GLB 内嵌纹理，暂不支持预览"); return }

        try {
            val file = File(path)
            val resolved = if (file.isAbsolute) file else File(baseDir ?: ".", path)
            if (!resolved.exists()) {
                showError("文件不存在:\n${resolved.absolutePath}")
                return
            }
            val img = Image(FileInputStream(resolved))
            if (img.isError) {
                showError("加载失败: ${img.exception?.message ?: "未知错误"}")
                return
            }
            imageView.image = img
            applyZoom()
            stage.title = "纹理查看器 - ${resolved.name} (${img.width.toInt()}x${img.height.toInt()})"
            statusLabel.text = "${img.width.toInt()} x ${img.height.toInt()}  |  缩放: ${"%.0f".format(zoom * 100)}%"
        } catch (e: Exception) {
            showError("加载失败: ${e.message}")
        }
    }

    private fun applyZoom() {
        val img = imageView.image ?: return
        val vpW = scrollPane.viewportBounds.width
        val vpH = scrollPane.viewportBounds.height
        if (vpW <= 0 || vpH <= 0) return
        // Fit to viewport at current zoom level, preserving aspect ratio
        val imgW = img.width
        val imgH = img.height
        val fitW = vpW * zoom
        val fitH = vpH * zoom
        val scale = minOf(fitW / imgW, fitH / imgH)
        imageView.fitWidth = imgW * scale
        imageView.fitHeight = imgH * scale
        statusLabel.text = "${img.width.toInt()} x ${img.height.toInt()}  |  缩放: ${"%.0f".format(zoom * 100)}%"
    }

    private fun showError(msg: String) {
        imageView.image = null
        statusLabel.text = msg
    }

    companion object {
        fun show(obj: SceneObject) { TextureViewer(obj) }
    }
}
