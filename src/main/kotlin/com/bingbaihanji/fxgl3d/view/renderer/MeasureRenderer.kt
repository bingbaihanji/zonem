package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.MeasureManager
import com.bingbaihanji.fxgl3d.model.Measurement
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*

/**
 * 测量工具 GL 渲染器。
 * 分离线段和端点的缓冲区，消除顶点偏移计算错误。
 */
object MeasureRenderer {

    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private var vao = 0;
    private var vbo = 0
    private var inited = false

    fun render(
        measurements: List<Measurement>,
        pendingPoints: List<Vector3f>,
        previewPoint: Vector3f?,
        snapPoints: List<MeasureManager.SnapPoint>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val lineVerts = mutableListOf<Float>()   // GL_LINES: pairs of (pos+color, pos+color)
        val pointVerts = mutableListOf<Float>()  // GL_POINTS: (pos+color)
        val now = System.nanoTime()

        // 吸附闪烁 → 大亮点
        for (snap in snapPoints) {
            val age = (now - snap.placedAt) / 1_000_000_000f
            val fade = (1f - age / 0.8f).coerceIn(0f, 1f)
            pointVerts.addAll(snap.pos.toFloats(1f, 1f * fade, 0f))
        }

        // 已确认测量
        for (m in measurements) {
            val r = m.color[0];
            val g = m.color[1];
            val b = m.color[2]
            // 线段
            for (i in 0 until m.points.size - 1) {
                lineVerts.addAll(m.points[i].toFloats(r, g, b))
                lineVerts.addAll(m.points[i + 1].toFloats(r, g, b))
            }
            // 端点
            for (p in m.points) pointVerts.addAll(p.toFloats(r, g, b))
        }

        // 暂存点 → 白点
        for (p in pendingPoints) pointVerts.addAll(p.toFloats(1f, 1f, 1f))

        // 实时预览 → 青色引导线 + 小球
        if (previewPoint != null && pendingPoints.isNotEmpty()) {
            val last = pendingPoints.last()
            lineVerts.addAll(last.toFloats(0f, 1f, 1f))
            lineVerts.addAll(previewPoint.toFloats(0f, 1f, 1f))
            pointVerts.addAll(previewPoint.toFloats(0f, 1f, 1f))
        }

        if (lineVerts.isEmpty() && pointVerts.isEmpty()) return

        shader.use()
        shader.setMat4("view", viewMatrix.get(FloatArray(16)))
        shader.setMat4("projection", projMatrix.get(FloatArray(16)))
        shader.setMat4("model", FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f })

        val depthWasEnabled = glIsEnabled(GL_DEPTH_TEST)
        glDisable(GL_DEPTH_TEST)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)

        initVAO()

        // ---- 绘制线段 ----
        if (lineVerts.isNotEmpty()) {
            val buf = BufferUtils.createFloatBuffer(lineVerts.size)
            lineVerts.forEach { buf.put(it) }; buf.flip()
            glBindVertexArray(vao)
            glBindBuffer(GL_ARRAY_BUFFER, vbo)
            glBufferData(GL_ARRAY_BUFFER, buf, GL_DYNAMIC_DRAW)
            glLineWidth(2f)
            glDrawArrays(GL_LINES, 0, lineVerts.size / 6)
        }

        // ---- 绘制端点 ----
        if (pointVerts.isNotEmpty()) {
            val buf = BufferUtils.createFloatBuffer(pointVerts.size)
            pointVerts.forEach { buf.put(it) }; buf.flip()
            glBindVertexArray(vao)
            glBindBuffer(GL_ARRAY_BUFFER, vbo)
            glBufferData(GL_ARRAY_BUFFER, buf, GL_DYNAMIC_DRAW)
            glPointSize(8f)
            glDrawArrays(GL_POINTS, 0, pointVerts.size / 6)
        }

        glBindVertexArray(0)
        if (depthWasEnabled) glEnable(GL_DEPTH_TEST)
    }

    private fun Vector3f.toFloats(r: Float, g: Float, b: Float) = listOf(x, y, z, r, g, b)

    private fun initVAO() {
        if (inited) return; inited = true
        vao = glGenVertexArrays(); vbo = glGenBuffers()
        glBindVertexArray(vao); glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun dispose() {
        if (vao != 0) {
            glDeleteVertexArrays(vao); glDeleteBuffers(vbo); vao = 0; vbo = 0; inited = false
        }
    }
}
