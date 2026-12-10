package com.bingbaihanji.zonem.draw.opengl.graphics

import com.bingbaihanji.zonem.api.draw.MeshHandle
import com.bingbaihanji.zonem.util.Disposable
import org.lwjgl.opengl.GL30.*
import java.nio.FloatBuffer
import java.nio.IntBuffer

/** OpenGL GPU 缓冲区：封装 VAO/VBO/EBO，管理顶点和索引数据的上传与渲染。
 * [sharedVbo] >= 0 时不创建自己的 VBO，而是引用外部（主缓冲区）的 VBO，
 * 用于点云 LOD 等只换索引不换顶点数据的场景；dispose 时不会删除共享 VBO。 */
class GPUBuffer(
    val vertexCount: Int,
    val indexCount: Int,
    val renderMode: Int = GL_TRIANGLES,
    sharedVbo: Int = -1,
) : MeshHandle, Disposable {
    val vao: Int = glGenVertexArrays()
    val vbo: Int = if (sharedVbo >= 0) sharedVbo else glGenBuffers()
    private val ownsVbo = sharedVbo < 0
    val ebo: Int = glGenBuffers()
    private var disposed = false

    /** 上传顶点数据到 VBO，并按 VertexLayout 配置顶点属性指针 */
    fun uploadVertexData(data: FloatBuffer, layout: VertexLayout) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        layout.apply()
        glBindVertexArray(0)
    }

    /** 不重新上传数据，仅把共享 VBO 按 [layout] 挂到本 VAO 的属性指针上 */
    fun attachSharedVertexData(layout: VertexLayout) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        layout.apply()
        glBindVertexArray(0)
    }

    /** 上传索引数据到 EBO */
    fun uploadIndexData(data: IntBuffer) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, data, GL_STATIC_DRAW)
        glBindVertexArray(0)
    }

    /** 绑定 VAO 准备渲染 */
    fun bind() = glBindVertexArray(vao)

    /** 解绑当前 VAO */
    fun unbind() = glBindVertexArray(0)

    /**
     * 执行绘制调用（索引绘制或数组绘制）。
     * [modeOverride] 用于场景模式切换(如把三角形网格强制按 GL_POINTS 绘制)。
     */
    fun draw(modeOverride: Int? = null) {
        val mode = modeOverride ?: renderMode
        bind()
        if (indexCount > 0) glDrawElements(mode, indexCount, GL_UNSIGNED_INT, 0)
        else glDrawArrays(mode, 0, vertexCount)
        unbind()
    }

    override fun dispose() {
        if (!disposed) {
            glDeleteVertexArrays(vao)
            if (ownsVbo) glDeleteBuffers(vbo)
            glDeleteBuffers(ebo)
            disposed = true
        }
    }
}

/** 顶点属性布局：定义顶点数据的 stride 和每个属性的位置/大小 */
class VertexLayout {
    private data class Attr(val location: Int, val size: Int, val type: Int, val stride: Int, val offset: Long)

    private val attrs = mutableListOf<Attr>()
    private var offset = 0
    private var stride = 0

    /** 设置顶点步长（一个顶点占用的 float 数量） */
    fun withStride(s: Int): VertexLayout {
        stride = s
        return this
    }

    /** 添加一个顶点属性（location 对应 shader layout，size 为分量数） */
    fun addAttribute(location: Int, size: Int): VertexLayout {
        attrs.add(Attr(location, size, GL_FLOAT, stride, (offset * Float.SIZE_BYTES).toLong()))
        offset += size
        return this
    }


    /** 将已配置的属性布局应用到当前绑定的 VAO */
    fun apply() {
        attrs.forEach { attr ->
            glVertexAttribPointer(attr.location, attr.size, attr.type, false, stride * Float.SIZE_BYTES, attr.offset)
            glEnableVertexAttribArray(attr.location)
        }
    }
}
