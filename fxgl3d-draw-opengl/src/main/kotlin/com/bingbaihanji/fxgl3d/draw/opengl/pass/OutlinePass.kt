package com.bingbaihanji.fxgl3d.draw.opengl.pass

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 在选中模型上叠加渲染亮色线框，关闭深度测试使其始终可见。 */
class OutlinePass {
    private val shader by lazy { ShaderManager.get("outline") }

    /** 在选中模型或部件上绘制亮色线框轮廓，关闭深度测试以确保叠加可见。 */
    fun render(
        items: List<RenderItem>,
        selectedPickId: Int,
        selectedPartPickId: Int,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val partScoped = selectedPartPickId >= 0
        val item = if (partScoped) {
            items.firstOrNull { candidate ->
                candidate.isVisible &&
                    (0 until candidate.subMeshCount).any {
                        candidate.getSubMesh(it).pickId == selectedPartPickId
                    }
            }
        } else {
            items.firstOrNull { it.pickId == selectedPickId && it.isVisible }
        } ?: return

        glDisable(GL_DEPTH_TEST)
        shader.use()
        shader.setMat4("model", item.modelMatrix.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glLineWidth(2.5f)
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)

        for (index in 0 until item.subMeshCount) {
            val sub = item.getSubMesh(index)
            if (partScoped && sub.pickId != selectedPartPickId) continue
            val mesh = sub.baseMesh as? GPUBuffer ?: continue
            mesh.draw()
        }

        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        glLineWidth(1f)
        glEnable(GL_DEPTH_TEST)
    }
}
