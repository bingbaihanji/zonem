package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import org.lwjgl.opengl.GL30.*

/** ACES 色调映射后处理特效，将 HDR 颜色映射到 LDR 显示范围。 */
class ACESToneMapEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("tonemap") }

    fun init() {
        ScreenQuad.init()
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings) {
        shader.use()
        shader.setInt("source", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        ScreenQuad.draw()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    override fun dispose() {}
}
