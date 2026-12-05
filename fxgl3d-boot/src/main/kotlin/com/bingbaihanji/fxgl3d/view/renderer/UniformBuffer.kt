package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.GL31
import org.lwjgl.opengl.GL31.*
import java.nio.FloatBuffer

/** 封装 OpenGL 统一缓冲区对象（UBO），用于向着色器传递批量数据。 */
class UniformBuffer(private val bindingPoint: Int) : Disposable {
    private val uboId: Int = glGenBuffers()

    /** 分配指定字节大小的 GPU 缓冲区并绑定到绑定点。 */
    fun allocate(bytes: Int) {
        glBindBuffer(GL_UNIFORM_BUFFER, uboId)
        glBufferData(GL_UNIFORM_BUFFER, bytes.toLong(), GL_DYNAMIC_DRAW)
        glBindBuffer(GL_UNIFORM_BUFFER, 0)
        GL31.glBindBufferRange(GL_UNIFORM_BUFFER, bindingPoint, uboId, 0, bytes.toLong())
    }

    /** 将 FloatBuffer 数据上传到 GPU 缓冲区。 */
    fun update(data: FloatBuffer) {
        glBindBuffer(GL_UNIFORM_BUFFER, uboId)
        glBufferSubData(GL_UNIFORM_BUFFER, 0, data)
        glBindBuffer(GL_UNIFORM_BUFFER, 0)
    }

    /** 将着色器的 uniform 块绑定到当前 UBO 绑定点。 */
    fun bindShader(shaderProgram: Int, blockName: String) {
        val index = GL31.glGetUniformBlockIndex(shaderProgram, blockName)
        if (index != GL_INVALID_INDEX) {
            GL31.glUniformBlockBinding(shaderProgram, index, bindingPoint)
        }
    }

    /** 删除 GPU 缓冲区对象。 */
    override fun dispose() {
        glDeleteBuffers(uboId)
    }
}
