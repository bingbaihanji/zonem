package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.toFloatArray
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 在选中模型上叠加渲染亮色线框，关闭深度测试使其始终可见。 */
class OutlinePass {
    private val shader by lazy { ShaderManager.get("outline") }

    /** 在选中模型上绘制亮色线框轮廓，关闭深度测试以确保叠加可见。 */
    fun render(
        selectedObject: SceneObject?,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val obj = selectedObject ?: return
        if (!obj.visible) return

        glDisable(GL_DEPTH_TEST)
        shader.use()
        val modelMat = obj.transform.getMatrix()
        shader.setMat4("model", modelMat.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glLineWidth(2.5f)
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)

        for (entry in obj.entries) {
            val gpuBuf = entry.buffer
            gpuBuf.draw()
        }

        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        glLineWidth(1f)
        glEnable(GL_DEPTH_TEST)
    }
}
