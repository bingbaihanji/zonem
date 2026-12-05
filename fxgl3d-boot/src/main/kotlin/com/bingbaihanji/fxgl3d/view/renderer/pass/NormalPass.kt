package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import org.joml.Matrix4f

/** 法线可视化通道，从顶点着色器绘制法线向量。 */
class NormalPass {
    private val shader by lazy { ShaderManager.get("normal_viz") }

    /** 为每个可见物体渲染指定长度的法线。 */
    fun render(objects: List<SceneObject>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        shader.setFloat("normalLength", Config.render.normalLength)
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
    }
}
