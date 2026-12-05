package com.bingbaihanji.fxgl3d.draw.opengl.graphics

import org.lwjgl.opengl.GL30.*

/**
 * 共享全屏四边形 VAO。
 * 所有后处理效果共享此单例，避免重复创建相同的 [-1,1] NDC 四边形几何体。
 * 顶点格式: vec3 position + vec2 texCoord (5 floats per vertex)。
 */
object ScreenQuad {
    private var vao = 0
    private var vbo = 0
    private var initialized = false

    fun init() {
        if (initialized) return
        val verts = floatArrayOf(
            -1f, 1f, 0f, 0f, 1f,
            -1f, -1f, 0f, 0f, 0f,
            1f, 1f, 0f, 1f, 1f,
            1f, -1f, 0f, 1f, 0f,
        )
        vao = glGenVertexArrays()
        vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 5 * Float.SIZE_BYTES, 0L)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, 5 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
        initialized = true
    }

    fun draw() {
        if (vao == 0) return
        glBindVertexArray(vao)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glBindVertexArray(0)
    }

    fun dispose() {
        if (vao != 0) {
            glDeleteVertexArrays(vao); vao = 0
        }
        if (vbo != 0) {
            glDeleteBuffers(vbo); vbo = 0
        }
        initialized = false
    }
}
