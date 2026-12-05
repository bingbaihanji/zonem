package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import org.lwjgl.opengl.GL30.*

/** Dual Kawase Bloom：亮度提取 → 4 级降采样链 → 4 级升采样链 → 合成。
 *  参数（threshold / intensity）从 Config.render 实时读取。 */
class BloomEffect(
    private val filterRadius: Float = 1.0f,
) : PostProcessEffect {
    private val extractShader by lazy { ShaderManager.get("bloom_extract") }
    private val downsampleShader by lazy { ShaderManager.get("bloom_downsample") }
    private val upsampleShader by lazy { ShaderManager.get("bloom_upsample") }
    private val compositeShader by lazy { ShaderManager.get("bloom_composite") }

    private val NUM_LEVELS = 4

    private val mipFBOs = IntArray(NUM_LEVELS)
    private val mipTexs = IntArray(NUM_LEVELS)
    private val mipW = IntArray(NUM_LEVELS)
    private val mipH = IntArray(NUM_LEVELS)

    private var extractFBO = 0
    private var extractTex = 0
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

        extractTex = createColorTex(w, h)
        extractFBO = createFBO(extractTex)

        var mw = w / 2;
        var mh = h / 2
        for (i in 0 until NUM_LEVELS) {
            mw = maxOf(mw, 1); mh = maxOf(mh, 1)
            mipW[i] = mw; mipH[i] = mh
            mipTexs[i] = createColorTex(mw, mh)
            mipFBOs[i] = createFBO(mipTexs[i])
            mw /= 2; mh /= 2
        }
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings) {
        resize(width, height)
        glDisable(GL_DEPTH_TEST)

        val cfg = settings.postProcess
        val threshold = cfg.bloomThreshold
        val intensity = cfg.bloomIntensity

        // 1. Extract bright pixels → extractFBO
        glBindFramebuffer(GL_FRAMEBUFFER, extractFBO)
        glViewport(0, 0, currentW, currentH)
        extractShader.use()
        extractShader.setInt("source", 0)
        extractShader.setFloat("threshold", threshold)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        ScreenQuad.draw()

        // 2. Downsample chain
        downsampleShader.use()
        downsampleShader.setInt("srcTexture", 0)
        var prevTex = extractTex
        var prevW = currentW;
        var prevH = currentH
        for (i in 0 until NUM_LEVELS) {
            glBindFramebuffer(GL_FRAMEBUFFER, mipFBOs[i])
            glViewport(0, 0, mipW[i], mipH[i])
            glUniform2f(downsampleShader.getUniform("srcTexelSize"), 1f / prevW.toFloat(), 1f / prevH.toFloat())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, prevTex)
            ScreenQuad.draw()
            prevTex = mipTexs[i]; prevW = mipW[i]; prevH = mipH[i]
        }

        // 3. Upsample chain with additive blending
        upsampleShader.use()
        upsampleShader.setInt("srcTexture", 0)
        upsampleShader.setFloat("filterRadius", filterRadius)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        for (i in NUM_LEVELS - 1 downTo 1) {
            glBindFramebuffer(GL_FRAMEBUFFER, mipFBOs[i - 1])
            glViewport(0, 0, mipW[i - 1], mipH[i - 1])
            glUniform2f(upsampleShader.getUniform("srcTexelSize"), 1f / mipW[i].toFloat(), 1f / mipH[i].toFloat())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, mipTexs[i])
            ScreenQuad.draw()
        }
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_BLEND)

        // 4. Composite: source + mip[0] → targetFBO
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        compositeShader.use()
        compositeShader.setInt("scene", 0)
        compositeShader.setInt("bloom", 1)
        compositeShader.setFloat("intensity", intensity)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, mipTexs[0])
        ScreenQuad.draw()

        glEnable(GL_DEPTH_TEST)
        glActiveTexture(GL_TEXTURE0)
    }

    private fun createColorTex(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    private fun createFBO(tex: Int): Int {
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        return fbo
    }

    private fun disposeResources() {
        if (extractFBO != 0) {
            glDeleteFramebuffers(extractFBO); extractFBO = 0
        }
        if (extractTex != 0) {
            glDeleteTextures(extractTex); extractTex = 0
        }
        for (i in 0 until NUM_LEVELS) {
            if (mipFBOs[i] != 0) {
                glDeleteFramebuffers(mipFBOs[i]); mipFBOs[i] = 0
            }
            if (mipTexs[i] != 0) {
                glDeleteTextures(mipTexs[i]); mipTexs[i] = 0
            }
        }
        currentW = 0; currentH = 0
    }

    override fun dispose() {
        disposeResources()
    }
}
