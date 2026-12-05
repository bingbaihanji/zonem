package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

/** 3D 平移操纵杆，在选中物体上显示三轴拖拽手柄。 */
class TranslationGizmo : Disposable {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private var vao = 0
    private var indexCount = 0

    var axisXDirs = Pair(Vector3f(), Vector3f())
    var axisYDirs = Pair(Vector3f(), Vector3f())
    var axisZDirs = Pair(Vector3f(), Vector3f())

    /** 创建三轴线段的 VAO/VBO，每条轴使用对应的 RGB 颜色。 */
    fun init() {
        val length = 1.5f
        val verts = floatArrayOf(
            // X axis — red bar
            0f, 0f, 0f, 1f, 0f, 0f,
            length, 0f, 0f, 1f, 0f, 0f,
            // Y axis — green bar
            0f, 0f, 0f, 0f, 1f, 0f,
            0f, length, 0f, 0f, 1f, 0f,
            // Z axis — blue bar
            0f, 0f, 0f, 0f, 0f, 1f,
            0f, 0f, length, 0f, 0f, 1f,
        )
        indexCount = 6

        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    /** 在选中物体位置渲染三轴操纵杆，并缓存轴方向用于碰撞检测。 */
    fun render(obj: SceneObject, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        val center = Vector3f(obj.model.boundingBox.first).add(obj.model.boundingBox.second).mul(0.5f)
        val modelMatrix = Matrix4f().translate(obj.transform.position).translate(center)
        shader.setMat4("model", modelMatrix.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glLineWidth(3f)
        glBindVertexArray(vao)
        glDrawArrays(GL_LINES, 0, indexCount)
        glLineWidth(1f)
        glBindVertexArray(0)

        // Cache axis world-space directions for hit testing
        val origin = Vector3f(0f, 0f, 0f).mulPosition(modelMatrix)
        val xEnd = Vector3f(1.5f, 0f, 0f).mulPosition(modelMatrix)
        val yEnd = Vector3f(0f, 1.5f, 0f).mulPosition(modelMatrix)
        val zEnd = Vector3f(0f, 0f, 1.5f).mulPosition(modelMatrix)
        axisXDirs = origin to Vector3f(xEnd).sub(origin).normalize()
        axisYDirs = origin to Vector3f(yEnd).sub(origin).normalize()
        axisZDirs = origin to Vector3f(zEnd).sub(origin).normalize()
    }

    /** 删除 VAO 释放 GPU 资源。 */
    override fun dispose() {
        if (vao != 0) glDeleteVertexArrays(vao)
    }
}
