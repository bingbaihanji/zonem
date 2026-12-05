package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 天空盒渲染器：使用立方体贴图在几何体之前绘制无限远天空背景。 */
class SkyboxRenderer : Disposable {
    private val cubemapShader by lazy { ShaderManager.get("skybox") }
    private val equirectShader by lazy { ShaderManager.get("skybox_equirect") }
    private val proceduralShader by lazy { ShaderManager.get("skybox_procedural") }
    private var vao = 0
    private var vbo = 0
    private var ebo = 0
    private var indexCount = 0
    private var initialized = false

    fun init() {
        if (initialized) return
        val verts = floatArrayOf(
            -1f, -1f, -1f, 1f, -1f, -1f, 1f, 1f, -1f, -1f, 1f, -1f,
            -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f,
        )
        val indices = intArrayOf(
            1, 5, 6, 6, 2, 1,
            4, 0, 3, 3, 7, 4,
            3, 2, 6, 6, 7, 3,
            4, 5, 1, 1, 0, 4,
            5, 4, 7, 7, 6, 5,
            0, 1, 2, 2, 3, 0,
        )
        vao = glGenVertexArrays()
        vbo = glGenBuffers()
        ebo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glEnableVertexAttribArray(0)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indices, GL_STATIC_DRAW)
        glBindVertexArray(0)
        indexCount = 36
        initialized = true
    }

    fun render(
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        cubemapId: Int,
        equirectTexId: Int,
        mode: Int,
        orthoScale: Float = 1f
    ) {
        init()
        glDepthMask(false)
        glDepthFunc(GL_LEQUAL)

        if (mode == 1 && equirectTexId != 0) {
            // Direct equirect 2D texture sampling (bypasses cubemap conversion)
            equirectShader.use()
            equirectShader.setInt("equirectMap", 0)
            equirectShader.setFloat("scale", orthoScale)
            equirectShader.setMat4("view", viewMatrix.toFloatArray())
            equirectShader.setMat4("projection", projMatrix.toFloatArray())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, equirectTexId)
        } else if (mode == 1 && cubemapId != 0) {
            cubemapShader.use()
            cubemapShader.setInt("skybox", 0)
            cubemapShader.setFloat("scale", orthoScale)
            cubemapShader.setMat4("view", viewMatrix.toFloatArray())
            cubemapShader.setMat4("projection", projMatrix.toFloatArray())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapId)
        } else {
            proceduralShader.use()
            proceduralShader.setVec3("sunDir", 0.3f, 0.7f, 0.5f)
            proceduralShader.setFloat("scale", orthoScale)
            proceduralShader.setMat4("view", viewMatrix.toFloatArray())
            proceduralShader.setMat4("projection", projMatrix.toFloatArray())
        }

        glBindVertexArray(vao)
        glDrawElements(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, 0)
        glBindVertexArray(0)

        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, 0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, 0) // also unbind cubemap target
        glDepthMask(true)
        glDepthFunc(GL_LESS)
    }

    override fun dispose() {
        if (vbo != 0) {
            glDeleteBuffers(vbo); vbo = 0
        }
        if (ebo != 0) {
            glDeleteBuffers(ebo); ebo = 0
        }
        if (vao != 0) {
            glDeleteVertexArrays(vao); vao = 0
        }
        initialized = false
    }
}
