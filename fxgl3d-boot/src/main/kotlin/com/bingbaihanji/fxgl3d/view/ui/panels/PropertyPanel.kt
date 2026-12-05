package com.bingbaihanji.fxgl3d.view.ui.panels

import com.bingbaihanji.fxgl3d.controller.ModelLoadedEvent
import com.bingbaihanji.fxgl3d.controller.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Label
import javafx.scene.layout.VBox
import javafx.scene.shape.Rectangle
import org.joml.Vector3f

/** 属性面板，显示选中模型的顶点数、三角面数、包围盒等信息。 */
class PropertyPanel : VBox(8.0), Disposable {
    private val labels = listOf(
        Label("名称: -"), Label("顶点: -"), Label("三角面: -"),
        Label("包围盒: -"), Label("法线: -"), Label("纹理: -"),
    )
    private val nameLabel = labels[0]
    private val vertsLabel = labels[1]
    private val facesLabel = labels[2]
    private val bboxLabel = labels[3]
    private val normalLabel = labels[4]
    private val texLabel = labels[5]
    private val subscriptions = mutableListOf<EventBus.Subscription>()

    init {
        for (lbl in labels) {
            lbl.wrapTextProperty().set(true)
            lbl.maxWidthProperty().bind(widthProperty())
        }
        // 裁剪超出边界的子组件，防止溢出到视口
        val clipRect = Rectangle()
        clipRect.widthProperty().bind(widthProperty())
        clipRect.heightProperty().bind(heightProperty())
        clip = clipRect

        style = "-fx-padding: 8; -fx-background-color: #1e1e2e;"
        children.addAll(labels)

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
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

        subscriptions += EventBusUiAdapter.subscribeUI<ModelLoadedEvent> { event ->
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

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }
}
