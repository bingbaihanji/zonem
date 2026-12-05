package com.bingbaihanji.fxgl3d.view.renderer

import org.lwjgl.opengl.GL30.*

/** 坐标轴辅助对象：在原点绘制红 (X)、绿 (Y)、蓝 (Z) 三条轴线 */
class AxisHelper {
    var vao = 0
    var indexCount = 0
        private set
    private var vbo = 0

    fun init() {
        val vertices = floatArrayOf(
            0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f,  // X axis red
            0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f,  // Y axis green
            0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f,  // Z axis blue
        )
        indexCount = 6

        vao = glGenVertexArrays()
        vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, vertices, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun dispose() {
        glDeleteVertexArrays(vao)
        glDeleteBuffers(vbo)
        vao = 0
        vbo = 0
    }
}
