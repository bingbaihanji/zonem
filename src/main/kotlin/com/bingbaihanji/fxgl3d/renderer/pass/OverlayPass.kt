package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

/** 叠加渲染通道：渲染地面网格、坐标系轴线及包围盒。 */
class OverlayPass {
    private val shader by lazy { ShaderManager.get("overlay_simple") }

    /** 绘制地面网格、坐标系轴线及选中物体的包围盒。 */
    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        gridVao: Int,
        gridIndexCount: Int,
        axesVao: Int,
        axesIndexCount: Int,
        cameraTarget: Vector3f,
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
            for (obj in objects.filter { it.visible }) {
                shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
                if (obj.boundingBoxVao != 0) {
                    glBindVertexArray(obj.boundingBoxVao)
                    glDrawArrays(GL_LINES, 0, 24)
                }
            }
        }

        glBindVertexArray(0)
    }
}
