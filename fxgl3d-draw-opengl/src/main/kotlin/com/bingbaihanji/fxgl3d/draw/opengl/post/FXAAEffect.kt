package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import org.lwjgl.opengl.GL30.*

/** 快速近似抗锯齿（FXAA）后处理特效。 */
class FXAAEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("fxaa") }

    fun init() {
        ScreenQuad.init()
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings) {
        shader.use()
        shader.setInt("source", 0)
        val texelX = 1f / width
        val texelY = 1f / height
        glUniform2f(shader.getUniform("texelSize"), texelX, texelY)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        ScreenQuad.draw()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() {}
}
