package com.bingbaihanji.fxgl3d.ui.panels.texture

import javafx.geometry.Pos
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import java.io.File

/** 右侧信息面板：文件名、路径、尺寸、文件大小、通道、MTL 字段、材质名、GPU ID */
class TextureInfoPanel {

    private val labels = mutableMapOf<String, Label>()

    val view: VBox = VBox(8.0).apply {
        prefWidth = 240.0
        style = "-fx-padding: 12; -fx-background-color: #252525;"
    }

    init {
        addEntry("文件名"); addEntry("路径")
        addEntry("尺寸");   addEntry("文件大小")
        addEntry("通道")
        addEntry("MTL 字段"); addEntry("材质")
        addEntry("GPU ID")
    }

    fun showSlot(slot: TextureSlot) {
        val file = slot.path?.let { File(it) }
        labels["文件名"]!!.text     = "文件名: ${file?.name ?: "—"}"
        labels["路径"]!!.text       = "路径: ${slot.path ?: "—"}"
        labels["文件大小"]!!.text   = "文件大小: ${file?.takeIf { it.exists() }?.length()?.let { humanSize(it) } ?: "—"}"
        labels["MTL 字段"]!!.text   = "MTL 字段: ${slot.mtlField}"
        labels["材质"]!!.text       = "材质: ${slot.materialName ?: "—"}"
        labels["GPU ID"]!!.text     = "GPU ID: ${slot.gpuTexture?.id?.toString() ?: "未上传"}"
        labels["尺寸"]!!.text       = "尺寸: 加载中..."
        labels["通道"]!!.text       = "通道: —"
    }

    fun showImageMeta(result: TextureAsyncLoader.Result.Success) {
        labels["尺寸"]!!.text = "尺寸: ${result.image.width.toInt()} × ${result.image.height.toInt()}"
        labels["通道"]!!.text = "通道: ${if (result.hasAlpha) "RGBA" else "RGB"}"
    }

    private fun addEntry(key: String) {
        val l = Label("$key: —").apply {
            style = "-fx-text-fill: #ddd; -fx-font-size: 11.5px; -fx-wrap-text: true;"
            maxWidth = 220.0
            isWrapText = true
        }
        labels[key] = l
        view.children.add(l)
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    }
}
