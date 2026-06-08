package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.graphics.ScreenQuad
import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.lwjgl.opengl.GL30.*

class BloomEffect(
    private val threshold: Float = 1.0f,
    private val intensity: Float = 0.5f,
) : PostProcessEffect {
    private val extractShader by lazy { ShaderManager.get("bloom_extract") }
    private val compositeShader by lazy { ShaderManager.get("bloom_composite") }
    private var bloomTex = 0
    private var extractFBO = 0
    private var currentW = 0
    private var currentH = 0

    fun init(w: Int = 800, h: Int = 600) {
        ScreenQuad.init()
        resize(w, h)
    }

    private fun resize(w: Int, h: Int) {
        if (w == currentW && h == currentH) return
        disposeResources()
        currentW = w; currentH = h

        bloomTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, bloomTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

        extractFBO = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, extractFBO)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bloomTex, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        resize(width, height)

        // Extract bright pixels to bloomTex
        glBindFramebuffer(GL_FRAMEBUFFER, extractFBO)
        glViewport(0, 0, width, height)
        extractShader.use()
        extractShader.setInt("source", 0)
        extractShader.setFloat("threshold", threshold)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        ScreenQuad.draw()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)

        // Composite scene + bloom to target FBO
        compositeShader.use()
        compositeShader.setInt("scene", 0)
        compositeShader.setInt("bloom", 1)
        compositeShader.setFloat("intensity", intensity)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, bloomTex)

        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        ScreenQuad.draw()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun disposeResources() {
        if (bloomTex != 0) { glDeleteTextures(bloomTex); bloomTex = 0 }
        if (extractFBO != 0) { glDeleteFramebuffers(extractFBO); extractFBO = 0 }
    }

    override fun dispose() { disposeResources() }
}
