package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 共享的单位立方体线框代理：叠加层/遮挡剔除按 RenderItem.bounds 变换绘制包围盒。 */
object BboxWireframe {
    private var vao = 0

    private val unitCube = floatArrayOf(
        // 前 (-1 z)
        -1f, -1f, -1f, 1f, -1f, -1f,
        1f, -1f, -1f, 1f, 1f, -1f,
        1f, 1f, -1f, -1f, 1f, -1f,
        -1f, 1f, -1f, -1f, -1f, -1f,
        // 后 (+1 z)
        -1f, -1f, 1f, 1f, -1f, 1f,
        1f, -1f, 1f, 1f, 1f, 1f,
        1f, 1f, 1f, -1f, 1f, 1f,
        -1f, 1f, 1f, -1f, -1f, 1f,
        // 侧边连接
        -1f, -1f, -1f, -1f, -1f, 1f,
        1f, -1f, -1f, 1f, -1f, 1f,
        1f, 1f, -1f, 1f, 1f, 1f,
        -1f, 1f, -1f, -1f, 1f, 1f,
    )

    fun ensure() {
        if (vao != 0) return
        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, unitCube, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 3 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glBindVertexArray(0)
    }

    /** 计算把单位立方体映射到 item 局部包围盒的模型矩阵：model × T(center) × S(halfExtent)。 */
    fun modelMatrix(item: RenderItem, dest: Matrix4f): Matrix4f {
        val b = item.bounds
        if (b.isEmpty()) {
            return dest.set(item.modelMatrix).translate(0f, 0f, 0f).scale(1e-4f, 1e-4f, 1e-4f)
        }
        val cx = (b.minX + b.maxX) * 0.5f
        val cy = (b.minY + b.maxY) * 0.5f
        val cz = (b.minZ + b.maxZ) * 0.5f
        val hx = (b.maxX - b.minX) * 0.5f
        val hy = (b.maxY - b.minY) * 0.5f
        val hz = (b.maxZ - b.minZ) * 0.5f
        return dest.set(item.modelMatrix).translate(cx, cy, cz).scale(hx, hy, hz)
    }

    fun draw() {
        ensure()
        glBindVertexArray(vao)
        glDrawArrays(GL_LINES, 0, 24)
        glBindVertexArray(0)
    }

    fun dispose() {
        if (vao != 0) {
            glDeleteVertexArrays(vao)
            vao = 0
        }
    }
}
