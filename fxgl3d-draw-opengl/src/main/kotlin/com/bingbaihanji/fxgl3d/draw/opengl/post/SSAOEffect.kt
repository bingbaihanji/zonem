package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import kotlin.random.Random

/** SSAO 后处理效果：屏幕空间环境光遮蔽，增强角落和缝隙的立体感。
 *  支持半分辨率渲染、可配置采样数/半径/强度、以及模糊去噪。 */
class SSAOEffect : PostProcessEffect {
    private val shader by lazy { ShaderManager.get("ssao") }
    private val blurShader by lazy { ShaderManager.get("ssao_blur") }
    private var noiseTex = 0
    private val sampleKernel = mutableListOf<Vector3f>()
    private var aoFBO = 0
    private var aoTex = 0
    private var currentHalfW = 0
    private var currentHalfH = 0

    fun init() {
        ScreenQuad.init()
        generateSampleKernel()
        noiseTex = generateNoiseTexture()
    }

    private fun generateSampleKernel() {
        val rand = Random(42)
        for (i in 0 until 64) {
            val sample = Vector3f(
                rand.nextFloat() * 2f - 1f,
                rand.nextFloat() * 2f - 1f,
                rand.nextFloat()
            ).normalize()
            sample.mul(rand.nextFloat())
            val scale = i.toFloat() / 64f
            sample.mul(0.1f + scale * scale * 0.9f)
            sampleKernel.add(sample)
        }
    }

    private fun generateNoiseTexture(): Int {
        val rand = Random(7)
        val noise = FloatArray(16 * 3)
        for (i in 0 until 16) {
            noise[i * 3] = rand.nextFloat() * 2f - 1f
            noise[i * 3 + 1] = rand.nextFloat() * 2f - 1f
            noise[i * 3 + 2] = 0f
        }
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, 4, 4, 0, GL_RGB, GL_FLOAT, noise)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
        return tex
    }

    /** Standard PostProcessEffect.apply — not used directly; pipeline calls the overload below. */
    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int, settings: RenderSettings) {
        // No-op: SSAO requires depth texture + projection matrix, use the 6-param overload
    }

    /** Ensure half-resolution AO FBO and texture exist for the given dimensions. */
    private fun ensureAoResources(w: Int, h: Int) {
        if (w == currentHalfW && h == currentHalfH && aoFBO != 0) return
        disposeAoResources()
        currentHalfW = w
        currentHalfH = h

        aoFBO = glGenFramebuffers()
        aoTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, aoTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

        glBindFramebuffer(GL_FRAMEBUFFER, aoFBO)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, aoTex, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    /** Apply SSAO: read depthTex + scene color, write AO-multiplied scene to targetFBO.
     *  Uses half-resolution rendering + box-blur + configurable params from Config.render. */
    fun apply(
        sourceTexture: Int,
        depthTexture: Int,
        projectionMatrix: FloatArray,
        targetFBO: Int,
        width: Int,
        height: Int,
        settings: RenderSettings,
    ) {
        val hw = (width / 2).coerceAtLeast(1)
        val hh = (height / 2).coerceAtLeast(1)

        val cfg = settings.postProcess
        val sampleCount = cfg.ssaoSamples.coerceIn(1, 64)

        // Ensure half-resolution AO resources
        ensureAoResources(hw, hh)

        // === SSAO pass → aoFBO (half-res) ===
        shader.use()
        shader.setInt("depthTex", 0)
        shader.setInt("sceneTex", 1)
        shader.setInt("noiseTex", 2)
        glUniform2f(shader.getUniform("noiseScale"), hw / 4f, hh / 4f)
        shader.setFloat("radius", cfg.ssaoRadius)
        shader.setFloat("bias", 0.025f)
        shader.setFloat("intensity", cfg.ssaoIntensity)
        glUniform1i(shader.getUniform("sampleCount"), sampleCount)

        // Upload sample kernel (use configurable number of samples)
        val buf = BufferUtils.createFloatBuffer(sampleCount * 3)
        for (i in 0 until sampleCount) {
            val s = sampleKernel[i]
            buf.put(s.x).put(s.y).put(s.z)
        }
        buf.flip()
        glUniform3fv(shader.getUniform("samples[0]"), buf)

        // Use passed projection matrix (no longer hardcoded)
        glUniformMatrix4fv(shader.getUniform("projection"), false, projectionMatrix)

        // Bind textures: depth on unit 0, scene color on unit 1, noise on unit 2
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, depthTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D, noiseTex)

        glBindFramebuffer(GL_FRAMEBUFFER, aoFBO)
        glViewport(0, 0, hw, hh)
        ScreenQuad.draw()

        // === Blur+composite pass → targetFBO (full-res, blends AO mask with scene) ===
        blurShader.use()
        blurShader.setInt("aoTex", 0)
        blurShader.setInt("sceneTex", 1)
        blurShader.setFloat("intensity", cfg.ssaoIntensity)

        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, aoTex)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)

        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        ScreenQuad.draw()

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun disposeAoResources() {
        if (aoFBO != 0) {
            glDeleteFramebuffers(aoFBO); aoFBO = 0
        }
        if (aoTex != 0) {
            glDeleteTextures(aoTex); aoTex = 0
        }
    }

    override fun dispose() {
        if (noiseTex != 0) glDeleteTextures(noiseTex)
        disposeAoResources()
    }
}
