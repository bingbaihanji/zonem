package com.bingbaihanji.fxgl3d.view.renderer

import org.lwjgl.opengl.GL30.*

/** 网格辅助对象：在 XZ 平面上绘制可自适应缩放的地面网格 */
class GridHelper(private var size: Int = 200, private var step: Float = 1.0f) {
    var vao = 0
    var indexCount = 0
        private set

    fun init() {
        build()
    }

    fun rebuild(newSize: Int, newStep: Float) {
        if (size == newSize && step == newStep) return
        if (vao != 0) glDeleteVertexArrays(vao)
        size = newSize; step = newStep
        build()
    }

    private fun build() {
        val vertices = mutableListOf<Float>()
        val half = (size * step)
        for (i in -size..size) {
            val v = i * step
            vertices.addAll(listOf(-half, 0f, v, 0.4f, 0.4f, 0.4f))
            vertices.addAll(listOf(half, 0f, v, 0.4f, 0.4f, 0.4f))
            vertices.addAll(listOf(v, 0f, -half, 0.4f, 0.4f, 0.4f))
            vertices.addAll(listOf(v, 0f, half, 0.4f, 0.4f, 0.4f))
        }
        val data = vertices.toFloatArray()
        indexCount = data.size / 6

        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun dispose() {
        glDeleteVertexArrays(vao)
    }
}
