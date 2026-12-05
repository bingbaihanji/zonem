package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.api.draw.RenderFrame
import com.bingbaihanji.fxgl3d.util.toFloatArray
import com.bingbaihanji.fxgl3d.view.renderer.BboxWireframe
import com.bingbaihanji.fxgl3d.view.renderer.MeasureRenderer
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 叠加渲染通道：渲染地面网格、包围盒及测量工具。 */
class OverlayPass {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private val bboxMatrix = Matrix4f()
    private val modelArr = FloatArray(16)

    /** 绘制地面网格、包围盒及测量线段。 */
    fun render(
        frame: RenderFrame,
        gridVao: Int,
        gridIndexCount: Int,
    ) {
        val settings = frame.settings
        val overlay = frame.overlay
        val viewMatrix = frame.viewMatrix
        val projMatrix = frame.projectionMatrix

        shader.use()
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        // Grid — centered on camera target XZ
        if (settings.debug.showGrid && gridIndexCount > 0) {
            val gridMat = Matrix4f().translate(
                overlay.gridCenterX,
                0f,
                overlay.gridCenterZ,
            ).toFloatArray()
            shader.setMat4("model", gridMat)
            glBindVertexArray(gridVao)
            glDrawArrays(GL_LINES, 0, gridIndexCount)
        }

        // Bounding boxes
        if (settings.debug.showBoundingBox) {
            for (item in frame.items) {
                if (!item.isVisible) continue
                BboxWireframe.ensure()
                BboxWireframe.modelMatrix(item, bboxMatrix).get(modelArr)
                shader.setMat4("model", modelArr)
                BboxWireframe.draw()
            }
        }

        // Measurements
        if (settings.debug.showMeasurements) {
            MeasureRenderer.render(overlay, viewMatrix, projMatrix, frame.frameTimeNanos)
        }

        glBindVertexArray(0)
    }
}
