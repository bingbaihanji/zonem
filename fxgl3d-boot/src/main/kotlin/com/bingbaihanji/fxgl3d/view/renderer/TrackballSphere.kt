package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.GL30.*

/** 轨迹球参考球体：用经纬线圆圈提供视觉旋转参考系 */
class TrackballSphere : Disposable {
    var vao = 0
    var vertexCount = 0
        private set

    /** Generate wireframe latitude/longitude circles for visual rotation reference.
     *  @param segments number of subdivisions per circle (higher = smoother) */
    fun init(segments: Int = 64) {
        val verts = mutableListOf<Float>()
        val radius = 1.0f

        // Generate circle vertices for multiple planes
        val axes = listOf(
            // XY plane (equator) — red-ish
            floatArrayOf(1f, 0f, 0f) to floatArrayOf(0f, 1f, 0f),
            // XZ plane — green-ish
            floatArrayOf(1f, 0f, 0f) to floatArrayOf(0f, 0f, 1f),
            // YZ plane — blue-ish
            floatArrayOf(0f, 1f, 0f) to floatArrayOf(0f, 0f, 1f),
        )
        val colors = listOf(
            floatArrayOf(0.9f, 0.3f, 0.3f), // red
            floatArrayOf(0.3f, 0.8f, 0.3f), // green
            floatArrayOf(0.3f, 0.4f, 0.9f), // blue
        )

        for (axisIdx in axes.indices) {
            val (u, v) = axes[axisIdx]
            val c = colors[axisIdx]
            for (i in 0 until segments) {
                val angle1 = (2.0 * Math.PI * i) / segments
                val angle2 = (2.0 * Math.PI * (i + 1)) / segments

                val x1 = (u[0] * Math.cos(angle1) + v[0] * Math.sin(angle1)).toFloat() * radius
                val y1 = (u[1] * Math.cos(angle1) + v[1] * Math.sin(angle1)).toFloat() * radius
                val z1 = (u[2] * Math.cos(angle1) + v[2] * Math.sin(angle1)).toFloat() * radius

                val x2 = (u[0] * Math.cos(angle2) + v[0] * Math.sin(angle2)).toFloat() * radius
                val y2 = (u[1] * Math.cos(angle2) + v[1] * Math.sin(angle2)).toFloat() * radius
                val z2 = (u[2] * Math.cos(angle2) + v[2] * Math.sin(angle2)).toFloat() * radius

                verts.addAll(listOf(x1, y1, z1, c[0], c[1], c[2]))
                verts.addAll(listOf(x2, y2, z2, c[0], c[1], c[2]))
            }
        }

        vertexCount = verts.size / 6
        val data = verts.toFloatArray()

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

    fun draw() {
        if (vao == 0) return
        glLineWidth(1.5f)
        glBindVertexArray(vao)
        glDrawArrays(GL_LINES, 0, vertexCount)
        glBindVertexArray(0)
        glLineWidth(1f)
    }

    override fun dispose() {
        if (vao != 0) glDeleteVertexArrays(vao)
    }
}
