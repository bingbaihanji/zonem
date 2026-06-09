package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

/** 方向光阴影映射，使用 2048x2048 深度纹理实现阴影渲染。 */
class ShadowMap(private val width: Int = 2048, private val height: Int = 2048) : Disposable {
    var depthMap = 0
        private set
    private var depthMapFBO = 0
    private val shader by lazy { ShaderManager.get("shadow") }
    val lightSpaceMatrix = Matrix4f()

    /** 创建深度纹理与帧缓冲区，配置 CLAMP_TO_BORDER 使外部区域为全白（无阴影）。 */
    fun init() {
        depthMap = glGenTextures()
        depthMapFBO = glGenFramebuffers()

        glBindTexture(GL_TEXTURE_2D, depthMap)
        glTexImage2D(
            GL_TEXTURE_2D,
            0,
            GL_DEPTH_COMPONENT,
            width,
            height,
            0,
            GL_DEPTH_COMPONENT,
            GL_FLOAT,
            null as java.nio.FloatBuffer?
        )
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_BORDER)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_BORDER)
        val borderColor = floatArrayOf(1f, 1f, 1f, 1f)
        glTexParameterfv(GL_TEXTURE_2D, GL_TEXTURE_BORDER_COLOR, borderColor)

        glBindFramebuffer(GL_FRAMEBUFFER, depthMapFBO)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthMap, 0)
        glDrawBuffer(GL_NONE)
        glReadBuffer(GL_NONE)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    /** 从光源视角渲染场景深度图到阴影贴图。 */
    fun renderDepthMap(objects: List<SceneObject>, lightDir: Vector3f, cameraTarget: Vector3f) {
        val shadowSize = 15f
        val lightPos = Vector3f(cameraTarget).add(Vector3f(lightDir).normalize().mul(20f))
        val lightView = Matrix4f().lookAt(lightPos, cameraTarget, Vector3f(0f, 1f, 0f))
        val lightProj = Matrix4f().ortho(-shadowSize, shadowSize, -shadowSize, shadowSize, 0.1f, 50f)
        lightProj.mul(lightView, lightSpaceMatrix)

        // Save current framebuffer (GLCanvas may use non-zero internal FBO)
        val prevFBO = glGetInteger(GL_FRAMEBUFFER_BINDING)
        val prevVp = org.lwjgl.BufferUtils.createIntBuffer(4)
        glGetIntegerv(GL_VIEWPORT, prevVp)
        val pvX = prevVp[0];
        val pvY = prevVp[1];
        val pvW = prevVp[2];
        val pvH = prevVp[3]

        glViewport(0, 0, width, height)
        glBindFramebuffer(GL_FRAMEBUFFER, depthMapFBO)
        glClear(GL_DEPTH_BUFFER_BIT)
        glCullFace(GL_FRONT)

        shader.use()
        shader.setMat4("lightSpaceMatrix", lightSpaceMatrix.toFloatArray())
        for (obj in objects) {
            if (!obj.visible) continue
            shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
            for (entry in obj.entries) {
                val gpuBuf = entry.buffer
                gpuBuf.draw()
            }
        }

        glCullFace(GL_BACK)
        // Restore original framebuffer and viewport
        glBindFramebuffer(GL_FRAMEBUFFER, prevFBO)
        glViewport(pvX, pvY, pvW, pvH)
    }

    /** 将阴影深度纹理绑定到指定纹理单元。 */
    fun bind(unit: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, depthMap)
    }

    /** 删除深度纹理与帧缓冲区对象。 */
    override fun dispose() {
        glDeleteTextures(depthMap)
        glDeleteFramebuffers(depthMapFBO)
    }
}
