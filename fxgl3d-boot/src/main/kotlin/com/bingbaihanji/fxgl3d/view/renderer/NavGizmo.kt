package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*
import kotlin.math.*

/** 视口导航指示器，在角落显示方向轴，仅跟踪旋转不跟踪位置。 */
class NavGizmo : Disposable {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private var lineVao = 0
    private var lineCount = 0
    private var coneVao = 0
    private var coneCount = 0

    /** 创建导航轴（线段 + 锥形箭头）的 VAO/VBO。 */
    fun init() {
        // -- Axis lines: positive side (thick) + negative side (dim) --
        val lineVerts = mutableListOf<Float>()
        // X+ (bright red)
        lineVerts.addAll(listOf(0f, 0f, 0f, 1.0f, 0.2f, 0.2f))
        lineVerts.addAll(listOf(1f, 0f, 0f, 1.0f, 0.2f, 0.2f))
        // X- (dim red)
        lineVerts.addAll(listOf(0f, 0f, 0f, 0.5f, 0.15f, 0.15f))
        lineVerts.addAll(listOf(-0.3f, 0f, 0f, 0.5f, 0.15f, 0.15f))
        // Y+ (bright green)
        lineVerts.addAll(listOf(0f, 0f, 0f, 0.2f, 1.0f, 0.2f))
        lineVerts.addAll(listOf(0f, 1f, 0f, 0.2f, 1.0f, 0.2f))
        // Y- (dim green)
        lineVerts.addAll(listOf(0f, 0f, 0f, 0.15f, 0.5f, 0.15f))
        lineVerts.addAll(listOf(0f, -0.3f, 0f, 0.15f, 0.5f, 0.15f))
        // Z+ (bright blue)
        lineVerts.addAll(listOf(0f, 0f, 0f, 0.2f, 0.3f, 1.0f))
        lineVerts.addAll(listOf(0f, 0f, 1f, 0.2f, 0.3f, 1.0f))
        // Z- (dim blue)
        lineVerts.addAll(listOf(0f, 0f, 0f, 0.15f, 0.2f, 0.5f))
        lineVerts.addAll(listOf(0f, 0f, -0.3f, 0.15f, 0.2f, 0.5f))

        lineCount = lineVerts.size / 6
        val lineData = lineVerts.toFloatArray()
        lineVao = glGenVertexArrays()
        val lineVbo = glGenBuffers()
        glBindVertexArray(lineVao)
        glBindBuffer(GL_ARRAY_BUFFER, lineVbo)
        glBufferData(GL_ARRAY_BUFFER, lineData, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)

        // -- Cone tips (arrowheads) --
        val coneVerts = mutableListOf<Float>()
        val tips = listOf(
            Triple(1.0f, 0f, 0f) to floatArrayOf(1.0f, 0.25f, 0.25f),  // X+ red
            Triple(0f, 1.0f, 0f) to floatArrayOf(0.25f, 1.0f, 0.25f),  // Y+ green
            Triple(0f, 0f, 1.0f) to floatArrayOf(0.25f, 0.35f, 1.0f),  // Z+ blue
        )
        val coneRadius = 0.15f
        val coneLength = 0.25f
        val coneSegs = 8

        for ((axisDir, color) in tips) {
            val (ax, ay, az) = axisDir
            val tip = floatArrayOf(ax + coneLength * ax, ay + coneLength * ay, az + coneLength * az)
            val baseCenter = floatArrayOf(ax, ay, az)

            // Compute two perpendicular vectors to the axis for the base circle
            val u: FloatArray
            val v: FloatArray
            if (abs(ax) < 0.9f) {
                u = floatArrayOf(0f, -az, ay) // cross with (1,0,0)
                val len = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
                u[0] /= len; u[1] /= len; u[2] /= len
            } else {
                u = floatArrayOf(-az, 0f, ax) // cross with (0,1,0)
                val len = sqrt(u[0] * u[0] + u[1] * u[1] + u[2] * u[2])
                u[0] /= len; u[1] /= len; u[2] /= len
            }
            // v = axis × u
            v = floatArrayOf(
                ay * u[2] - az * u[1],
                az * u[0] - ax * u[2],
                ax * u[1] - ay * u[0],
            )

            for (i in 0 until coneSegs) {
                val angle1 = 2.0 * PI * i / coneSegs
                val angle2 = 2.0 * PI * (i + 1) / coneSegs

                val bx1 = baseCenter[0] + coneRadius * (u[0] * cos(angle1) + v[0] * sin(angle1)).toFloat()
                val by1 = baseCenter[1] + coneRadius * (u[1] * cos(angle1) + v[1] * sin(angle1)).toFloat()
                val bz1 = baseCenter[2] + coneRadius * (u[2] * cos(angle1) + v[2] * sin(angle1)).toFloat()

                val bx2 = baseCenter[0] + coneRadius * (u[0] * cos(angle2) + v[0] * sin(angle2)).toFloat()
                val by2 = baseCenter[1] + coneRadius * (u[1] * cos(angle2) + v[1] * sin(angle2)).toFloat()
                val bz2 = baseCenter[2] + coneRadius * (u[2] * cos(angle2) + v[2] * sin(angle2)).toFloat()

                // Triangle: tip → b1 → b2
                coneVerts.addAll(listOf(tip[0], tip[1], tip[2], color[0], color[1], color[2]))
                coneVerts.addAll(listOf(bx1, by1, bz1, color[0], color[1], color[2]))
                coneVerts.addAll(listOf(bx2, by2, bz2, color[0], color[1], color[2]))
            }
        }

        coneCount = coneVerts.size / 6
        if (coneCount > 0) {
            val coneData = coneVerts.toFloatArray()
            coneVao = glGenVertexArrays()
            val coneVbo = glGenBuffers()
            glBindVertexArray(coneVao)
            glBindBuffer(GL_ARRAY_BUFFER, coneVbo)
            glBufferData(GL_ARRAY_BUFFER, coneData, GL_STATIC_DRAW)
            glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
            glEnableVertexAttribArray(0)
            glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
            glEnableVertexAttribArray(1)
            glBindVertexArray(0)
        }

        glBindVertexArray(0)
    }

    /** 在视口右下角渲染导航小工具。 */
    fun render(rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int) {
        val gizmoSize = 110
        val x = viewportW - gizmoSize - 8
        val y = viewportH - gizmoSize - 8

        glViewport(x, y, gizmoSize, gizmoSize)
        glClear(GL_DEPTH_BUFFER_BIT)

        shader.use()
        val proj = Matrix4f().ortho(-1.5f, 1.5f, -1.5f, 1.5f, 0.1f, 10f)
        shader.setMat4("view", rotationViewMatrix.toFloatArray())
        shader.setMat4("projection", proj.toFloatArray())
        shader.setMat4("model", Matrix4f().toFloatArray())

        // Draw axis lines
        glLineWidth(2.5f)
        glBindVertexArray(lineVao)
        glDrawArrays(GL_LINES, 0, lineCount)
        glLineWidth(1f)

        // Draw cone tips
        if (coneCount > 0) {
            glBindVertexArray(coneVao)
            glDrawArrays(GL_TRIANGLES, 0, coneCount)
        }

        glBindVertexArray(0)
    }

    /** 删除线段与锥体的 VAO。 */
    override fun dispose() {
        if (lineVao != 0) glDeleteVertexArrays(lineVao)
        if (coneVao != 0) glDeleteVertexArrays(coneVao)
    }
}
