package com.bingbaihanji.fxgl3d.draw.opengl.pass

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderFrame
import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f

/** 法线可视化通道，从顶点着色器绘制法线向量。 */
class NormalPass {
    private val shader by lazy { ShaderManager.get("normal_viz") }

    /** 为每个可见物体渲染指定长度的法线。 */
    fun render(frame: RenderFrame, items: List<RenderItem>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        shader.setFloat("normalLength", frame.settings.debug.normalLength)
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        val modelArr = FloatArray(16)
        for (item in items) {
            if (!item.isVisible) continue
            item.modelMatrix.get(modelArr)
            shader.setMat4("model", modelArr)
            for (index in 0 until item.subMeshCount) {
                val mesh = item.getSubMesh(index).baseMesh as? GPUBuffer ?: continue
                mesh.draw()
            }
        }
    }
}
