package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.ModelLoadedEvent
import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Label
import javafx.scene.layout.VBox
import org.joml.Vector3f

/** 属性面板，显示选中模型的顶点数、三角面数、包围盒等信息。 */
class PropertyPanel : VBox(8.0) {
    private val nameLabel = Label("名称: -")
    private val vertsLabel = Label("顶点: -")
    private val facesLabel = Label("三角面: -")
    private val bboxLabel = Label("包围盒: -")
    private val normalLabel = Label("法线: -")
    private val texLabel = Label("纹理: -")

    init {
        prefWidth = 220.0
        style = "-fx-padding: 8; -fx-background-color: #f0f0f0;"
        children.addAll(nameLabel, vertsLabel, facesLabel, bboxLabel, normalLabel, texLabel)

        EventBus.subscribe<SelectionChangedEvent> { event ->
            val obj = event.sceneObject
            if (obj != null) {
                val m = obj.model
                nameLabel.text = "名称: ${m.name}"
                vertsLabel.text = "顶点: ${m.totalVertices}"
                facesLabel.text = "三角面: ${m.totalTriangles}"
                bboxLabel.text = "包围盒: ${formatVec3(m.boundingBox.first)} - ${formatVec3(m.boundingBox.second)}"
                normalLabel.text = "法线: ${if (m.meshes.firstOrNull()?.hasNormals == true) "是" else "否"}"
                texLabel.text = "纹理: ${if (m.meshes.firstOrNull()?.hasTexCoords == true) "是" else "否"}"
            } else {
                nameLabel.text = "名称: -"
                vertsLabel.text = "顶点: -"
                facesLabel.text = "三角面: -"
                bboxLabel.text = "包围盒: -"
                normalLabel.text = "法线: -"
                texLabel.text = "纹理: -"
            }
        }

        EventBus.subscribe<ModelLoadedEvent> { event ->
            val m = event.sceneObject.model
            nameLabel.text = "名称: ${m.name}"
            vertsLabel.text = "顶点: ${m.totalVertices}"
            facesLabel.text = "三角面: ${m.totalTriangles}"
            bboxLabel.text = "包围盒: ${formatVec3(m.boundingBox.first)} - ${formatVec3(m.boundingBox.second)}"
            normalLabel.text = "法线: ${if (m.meshes.firstOrNull()?.hasNormals == true) "是" else "否"}"
            texLabel.text = "纹理: ${if (m.meshes.firstOrNull()?.hasTexCoords == true) "是" else "否"}"
        }
    }

    private fun formatVec3(v: Vector3f) = "%.2f, %.2f, %.2f".format(v.x, v.y, v.z)
}
