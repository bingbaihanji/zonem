package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.view.renderer.MeasureRenderer
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

/** 叠加渲染通道：渲染地面网格、坐标系轴线、包围盒及测量工具。 */
class OverlayPass {
    private val shader by lazy { ShaderManager.get("overlay_simple") }

    /** 绘制地面网格、坐标系轴线、包围盒及测量线段。 */
    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        gridVao: Int,
        gridIndexCount: Int,
        axesVao: Int,
        axesIndexCount: Int,
        cameraTarget: Vector3f,
        measurements: List<com.bingbaihanji.fxgl3d.model.Measurement> = emptyList(),
        pendingPoints: List<org.joml.Vector3f> = emptyList(),
        previewPoint: org.joml.Vector3f? = null,
        snapPoints: List<com.bingbaihanji.fxgl3d.controller.MeasureManager.SnapPoint> = emptyList(),
    ) {
        shader.use()
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        // Grid — centered on camera target XZ
        if (Config.render.showGrid && gridIndexCount > 0) {
            val gridMat = Matrix4f().translate(
                cameraTarget.x,
                0f,
                cameraTarget.z,
            ).toFloatArray()
            shader.setMat4("model", gridMat)
            glBindVertexArray(gridVao)
            glDrawArrays(GL_LINES, 0, gridIndexCount)
        }

        // Coordinate axes
        if (Config.render.showCoordinateAxes && axesIndexCount > 0) {
            shader.setMat4("model", Matrix4f().toFloatArray())
            glBindVertexArray(axesVao)
            glDrawArrays(GL_LINES, 0, axesIndexCount)
        }

        // Bounding boxes
        if (Config.render.showBoundingBox) {
            val modelArr = FloatArray(16)
            for (obj in objects.filter { it.visible }) {
                obj.transform.getMatrix().get(modelArr)
                shader.setMat4("model", modelArr)
                if (obj.boundingBoxVao != 0) {
                    glBindVertexArray(obj.boundingBoxVao)
                    glDrawArrays(GL_LINES, 0, 24)
                }
            }
        }

        // Measurements
        if (com.bingbaihanji.fxgl3d.util.Config.render.showMeasurements) {
            MeasureRenderer.render(
                measurements, pendingPoints, previewPoint, snapPoints, viewMatrix, projMatrix
            )
        }

        glBindVertexArray(0)
    }
}
