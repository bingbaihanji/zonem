package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

/** 屏幕空间反射（SSR）：通过深度缓冲光线步进实现反射效果。 */
class SSREffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("ssr") }
    private var inited = false

    fun init() {
        ScreenQuad.init()
        inited = true
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings) {
        // Use the 6-parameter overload — this is only called by the pipeline special-case
    }

    fun apply(
        sourceTexture: Int,
        depthTexture: Int,
        projectionMatrix: FloatArray,
        viewMatrix: FloatArray,
        targetFBO: Int,
        width: Int,
        height: Int,
        settings: RenderSettings,
    ) {
        if (!inited) init()

        val cfg = settings.postProcess

        shader.use()
        shader.setInt("sceneTex", 0)
        shader.setInt("depthTex", 1)
        shader.setMat4("projection", projectionMatrix)

        val invProj = FloatArray(16)
        Matrix4f().set(projectionMatrix).invert().get(invProj)
        shader.setMat4("invProjection", invProj)
        shader.setMat4("view", viewMatrix)

        shader.setFloat("maxDistance", cfg.ssrMaxDistance)
        shader.setFloat("stepSize", cfg.ssrStepSize)
        shader.setFloat("thickness", cfg.ssrThickness)
        shader.setInt("maxSteps", cfg.ssrMaxSteps)
        shader.setFloat("fadeEdge", cfg.ssrFadeEdge)

        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, depthTexture)

        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        glDisable(GL_DEPTH_TEST)
        ScreenQuad.draw()
        glEnable(GL_DEPTH_TEST)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() {}
}
