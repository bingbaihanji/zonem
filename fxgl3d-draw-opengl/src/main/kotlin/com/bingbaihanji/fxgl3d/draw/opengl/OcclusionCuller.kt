package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderFrame
import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL15.*
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL33.GL_ANY_SAMPLES_PASSED

/**
 * 硬件遮挡剔除：使用 GL_ANY_SAMPLES_PASSED 查询，1 帧延迟。
 * 在视锥体裁剪之后执行，使用共享的单位包围盒线框代理发起遮挡查询。
 * 状态以 itemKey 为键，渲染项对象可按帧复用。
 */
class OcclusionCuller {
    data class ObjectState(
        var queryId: Int = 0,
        var pending: Boolean = false,
        var visible: Boolean = true,  // default visible until first result arrives
    )

    private val states = mutableMapOf<String, ObjectState>()
    private val shader by lazy { ShaderManager.get("occlusion") }
    private val modelArr = FloatArray(16)
    private val bboxMatrix = Matrix4f()

    fun unregister(key: String) {
        states.remove(key)?.let { if (it.queryId != 0) glDeleteQueries(it.queryId) }
    }

    /**
     * 执行遮挡查询：用包围盒渲染所有候选项，读取上一帧的查询结果。
     * [candidates] 为视锥体裁剪后的候选列表，结果写入 [target]。
     */
    fun cull(
        candidates: List<RenderItem>,
        frame: RenderFrame,
        target: MutableList<RenderItem>,
    ) {
        target.clear()
        BboxWireframe.ensure()

        shader.use()
        shader.setMat4("view", frame.viewMatrix.toFloatArray())
        shader.setMat4("projection", frame.projectionMatrix.toFloatArray())

        glDepthMask(false)
        glColorMask(false, false, false, false)

        for (item in candidates) {
            if (item.bounds.isEmpty()) {
                target.add(item) // 无包围盒 — 始终可见
                continue
            }
            val st = states.getOrPut(item.itemKey) { ObjectState() }

            if (st.queryId == 0) {
                st.queryId = glGenQueries()
            }

            // Issue occlusion query for this frame
            glBeginQuery(GL_ANY_SAMPLES_PASSED, st.queryId)
            BboxWireframe.modelMatrix(item, bboxMatrix).get(modelArr)
            shader.setMat4("model", modelArr)
            BboxWireframe.draw()
            glEndQuery(GL_ANY_SAMPLES_PASSED)
            st.pending = true
        }

        glColorMask(true, true, true, true)
        glDepthMask(true)

        // Collect last frame's results
        for (item in candidates) {
            val st = states[item.itemKey] ?: continue

            if (!st.pending) {
                // First frame for this object — default visible
                target.add(item)
                continue
            }

            // Read result availability (non-blocking)
            val available = glGetQueryObjecti(st.queryId, GL_QUERY_RESULT_AVAILABLE)
            if (available == GL_TRUE) {
                st.visible = glGetQueryObjecti(st.queryId, GL_QUERY_RESULT) != 0
                st.pending = false
            }
            // Use last known visibility
            if (st.visible || st.pending) target.add(item)
        }

        glBindVertexArray(0)
    }

    fun dispose() {
        states.values.forEach { if (it.queryId != 0) glDeleteQueries(it.queryId) }
        states.clear()
    }
}
