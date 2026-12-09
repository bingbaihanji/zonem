package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderFrame
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.GPUBuffer
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(GpuPicker::class.java)

/**
 * GPU 拾取：通过渲染一帧对象 ID 颜色编码并读取像素来拾取对象。
 * 消费 [RenderFrame] 的 items，不依赖 core 场景类型；只返回 pickId，对象映射在 core。
 * 在 GL 线程上调用 [executePick]。
 */
class GpuPicker {
    private var fbo = 0
    private var colorTex = 0
    private var depthRbo = 0
    private var fbWidth = 0
    private var fbHeight = 0
    private val shader by lazy { ShaderManager.get("picking") }

    @Volatile
    var requestX: Float = -1f

    @Volatile
    var requestY: Float = -1f

    @Volatile
    var resultId: Int = -1
        private set

    /** 请求一次拾取（可从任意线程调用） */
    fun requestPick(screenX: Float, screenY: Float) {
        requestX = screenX; requestY = screenY; resultId = -1
    }

    /** 执行 GPU 拾取渲染（必须在 GL 线程调用）。返回 pickId，-1 表示无结果。 */
    fun executePick(frame: RenderFrame): Int {
        if (requestX < 0f || requestY < 0f) return -1
        val sx = requestX
        val sy = requestY
        requestX = -1f; requestY = -1f // consume the request

        val viewportW = frame.viewportWidth
        val viewportH = frame.viewportHeight
        if (viewportW <= 0 || viewportH <= 0) return -1
        ensureResources(viewportW, viewportH)

        // Save state
        val prevFBO = glGetInteger(GL_FRAMEBUFFER_BINDING)
        val prevVp = BufferUtils.createIntBuffer(4)
        glGetIntegerv(GL_VIEWPORT, prevVp)

        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, viewportW, viewportH)
        glClearColor(0f, 0f, 0f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        glDisable(GL_BLEND)

        shader.use()
        shader.setMat4("view", frame.viewMatrix.get(FloatArray(16)))
        shader.setMat4("projection", frame.projectionMatrix.get(FloatArray(16)))

        for (item in frame.items) {
            if (!item.isVisible) continue
            shader.setMat4("model", item.modelMatrix.get(FloatArray(16)))
            for (i in 0 until item.subMeshCount) {
                val sub = item.getSubMesh(i)
                val mesh = sub.baseMesh as? GPUBuffer ?: continue
                shader.setInt("pickId", if (sub.pickId > 0) sub.pickId else item.pickId)
                mesh.draw()
            }
        }

        // Read pixel at click position
        val pixel = BufferUtils.createFloatBuffer(4)
        glReadPixels(sx.toInt(), (viewportH - sy.toInt() - 1), 1, 1, GL_RGBA, GL_FLOAT, pixel)

        glEnable(GL_BLEND)
        glBindFramebuffer(GL_FRAMEBUFFER, prevFBO)
        glViewport(prevVp[0], prevVp[1], prevVp[2], prevVp[3])

        val r = (pixel[0] * 255f + 0.5f).toInt() and 0xFF
        val g = (pixel[1] * 255f + 0.5f).toInt() and 0xFF
        val b = (pixel[2] * 255f + 0.5f).toInt() and 0xFF
        val id = r or (g shl 8) or (b shl 16)

        resultId = if (id == 0) -1 else id
        return resultId
    }

    fun init() { /* lazy init on first use */ }

    private fun ensureResources(w: Int, h: Int) {
        if (fbo != 0 && w == fbWidth && h == fbHeight) return
        if (fbo != 0) {
            disposeResources(); // recreate to match size
        }
        fbWidth = w
        fbHeight = h
        fbo = glGenFramebuffers()
        colorTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, colorTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)

        depthRbo = glGenRenderbuffers()
        glBindRenderbuffer(GL_RENDERBUFFER, depthRbo)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, w, h)

        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorTex, 0)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depthRbo)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun disposeResources() {
        if (fbo != 0) {
            glDeleteFramebuffers(fbo); fbo = 0
        }
        if (colorTex != 0) {
            glDeleteTextures(colorTex); colorTex = 0
        }
        if (depthRbo != 0) {
            glDeleteRenderbuffers(depthRbo); depthRbo = 0
        }
        fbWidth = 0; fbHeight = 0
    }

    fun dispose() = disposeResources()
}
