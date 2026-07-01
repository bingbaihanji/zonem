package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 线框渲染通道，在多边形表面叠加黑色线框。 */
class WireframePass {
    private val shader by lazy { ShaderManager.get("wireframe") }

    /** 以 GL_LINE 模式绘制所有可见物体的线框。 */
    fun render(objects: List<SceneObject>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)
        glEnable(GL_POLYGON_OFFSET_LINE)
        glPolygonOffset(-1.0f, -1.0f)
        shader.setVec3("wireframeColor", 0f, 0f, 0f)
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        val modelArr = FloatArray(16)
        for (obj in objects.filter { it.visible }) {
            obj.transform.getMatrix().get(modelArr)
            shader.setMat4("model", modelArr)
            for (entry in obj.entries) {
                val gpuBuf = entry.buffer
                gpuBuf.draw()
            }
        }

        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        glDisable(GL_POLYGON_OFFSET_LINE)
    }
}
