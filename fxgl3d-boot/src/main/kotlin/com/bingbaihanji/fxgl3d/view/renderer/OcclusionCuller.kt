package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL15.*
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL33.GL_ANY_SAMPLES_PASSED

/**
 * 硬件遮挡剔除：使用 GL_ANY_SAMPLES_PASSED 查询，1 帧延迟。
 * 在视锥体裁剪之后执行，使用对象的包围盒 VAO 发起遮挡查询。
 */
class OcclusionCuller {
    data class ObjectState(
        var queryId: Int = 0,
        var pending: Boolean = false,
        var visible: Boolean = true,  // default visible until first result arrives
    )

    private val states = mutableMapOf<SceneObject, ObjectState>()
    private val shader by lazy { ShaderManager.get("occlusion") }
    private val modelArr = FloatArray(16)

    fun register(obj: SceneObject) {
        states.getOrPut(obj) { ObjectState() }
    }

    fun unregister(obj: SceneObject) {
        states.remove(obj)?.let { if (it.queryId != 0) glDeleteQueries(it.queryId) }
    }

    /**
     * 执行遮挡查询：用包围盒渲染所有候选对象，读取上一帧的查询结果。
     * [candidates] 为视锥体裁剪后的候选对象列表，结果写入 [target]。
     */
    fun cull(
        candidates: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        target: MutableList<SceneObject>,
    ) {
        target.clear()

        shader.use()
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glDepthMask(false)
        glColorMask(false, false, false, false)

        for (obj in candidates) {
            if (obj.boundingBoxVao == 0) {
                target.add(obj) // no bbox VAO — always visible
                continue
            }
            val st = states.getOrPut(obj) { ObjectState() }

            if (st.queryId == 0) {
                st.queryId = glGenQueries()
            }

            // Issue occlusion query for this frame
            glBeginQuery(GL_ANY_SAMPLES_PASSED, st.queryId)
            shader.setMat4("model", obj.transform.getMatrix().get(modelArr))
            glBindVertexArray(obj.boundingBoxVao)
            glDrawArrays(GL_LINES, 0, 24)
            glEndQuery(GL_ANY_SAMPLES_PASSED)
            st.pending = true
        }

        glBindVertexArray(0)
        glColorMask(true, true, true, true)
        glDepthMask(true)

        // Collect last frame's results
        for (obj in candidates) {
            val st = states[obj] ?: continue

            if (!st.pending) {
                // First frame for this object — default visible
                target.add(obj)
                continue
            }

            // Read result availability (non-blocking)
            val available = glGetQueryObjecti(st.queryId, GL_QUERY_RESULT_AVAILABLE)
            if (available == GL_TRUE) {
                st.visible = glGetQueryObjecti(st.queryId, GL_QUERY_RESULT) != 0
                st.pending = false
            }
            // Use last known visibility
            if (st.visible || st.pending) target.add(obj)
        }
    }

    fun dispose() {
        states.values.forEach { if (it.queryId != 0) glDeleteQueries(it.queryId) }
        states.clear()
    }
}
