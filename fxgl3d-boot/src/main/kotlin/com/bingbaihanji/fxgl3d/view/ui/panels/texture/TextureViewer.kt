package com.bingbaihanji.fxgl3d.view.ui.panels.texture

import com.bingbaihanji.fxgl3d.controller.SceneObject
import javafx.scene.Scene
import javafx.scene.layout.BorderPane
import javafx.stage.Stage

/** 独立纹理查看器窗口：左侧槽位列表 + 中央预览 + 右侧信息面板 */
class TextureViewer private constructor(private val obj: SceneObject) {

    private val stage = Stage()
    private val canvas = TextureCanvas()
    private val infoPanel = TextureInfoPanel()
    private val slotList: TextureSlotList

    init {
        val slots = buildSlots(obj)
        slotList = TextureSlotList(slots) { slot ->
            loadSlot(slot)
        }

        val root = BorderPane().apply {
            style = "-fx-background-color: #2d2d2d;"
            top = canvas.toolbar
            left = slotList.view
            center = canvas.view
            right = infoPanel.view
        }

        stage.title = "纹理查看器 - ${obj.name}"
        stage.scene = Scene(root, 1100.0, 650.0).apply {
            stylesheets.add(javaClass.getResource("/styles/dark-theme.css")!!.toExternalForm())
        }
        stage.show()

        if (slots.isEmpty()) {
            canvas.showMessage("该模型无贴图（可能为纯色材质或 GLB 内嵌纹理）")
        } else {
            slotList.selectFirst()
        }
    }

    private fun loadSlot(slot: TextureSlot) {
        canvas.showLoading()
        infoPanel.showSlot(slot)

        val path = slot.path
        if (path.isNullOrBlank()) {
            canvas.showMessage("无贴图路径"); return
        }

        TextureAsyncLoader.load(path) { result ->
            when (result) {
                is TextureAsyncLoader.Result.Success -> {
                    canvas.showImage(result.image, result.channelImages)
                    infoPanel.showImageMeta(result)
                }

                is TextureAsyncLoader.Result.Failure -> {
                    canvas.showMessage("加载失败: ${result.error}")
                }
            }
        }
    }

    private fun buildSlots(obj: SceneObject): List<TextureSlot> {
        val out = mutableListOf<TextureSlot>()
        // MeshEntry.texturePaths 顺序：diffuse, normal, metallicRoughness, ao, emissive, specular, opacity, roughness, metallic
        val defs = listOf(
            Triple("漫反射", "map_Kd", 0),
            Triple("法线", "map_Bump", 1),
            Triple("金属粗糙度", "map_MR", 2),
            Triple("AO", "map_Ao", 3),
            Triple("自发光", "map_Ke", 4),
            Triple("高亮", "map_Ks", 5),
            Triple("透明度", "map_d", 6),
            Triple("粗糙度", "map_Pr", 7),
            Triple("金属度", "map_Pm", 8),
        )
        for ((mi, e) in obj.entries.withIndex()) {
            val suffix = if (obj.entries.size > 1) " [$mi]" else ""
            for ((label, field, pathIndex) in defs) {
                val path = e.texturePaths.getOrNull(pathIndex)
                if (!path.isNullOrBlank()) {
                    out.add(
                        TextureSlot(
                            label = "$label$suffix",
                            mtlField = field,
                            path = path,
                            materialName = e.materialName,
                            meshIndex = mi,
                        )
                    )
                }
            }
        }
        return out
    }

    companion object {
        fun show(obj: SceneObject) {
            TextureViewer(obj)
        }
    }
}
