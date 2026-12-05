package com.bingbaihanji.fxgl3d.draw.opengl.post

import com.bingbaihanji.fxgl3d.draw.opengl.ShaderManager
import com.bingbaihanji.fxgl3d.api.structure.RenderSettings
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.ScreenQuad
import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger(PostProcessPipeline::class.java)

/** 后处理管线，管理双帧缓冲器乒乓切换与特效链的按序执行。 */
class PostProcessPipeline(private var width: Int, private var height: Int) : Disposable {
    private var fboA = 0
    private var texA = 0
    private var fboB = 0
    private var texB = 0
    private var depthTexA = 0
    private val effects = mutableListOf<PostProcessEffect>()
    var enabled: Boolean = true
    var projectionMatrix: FloatArray = FloatArray(16)
    var viewMatrix: FloatArray = FloatArray(16)
    private var finalOutputLinear: Boolean = true

    private var _msaaFBO = 0
    private var msaaColorRBO = 0
    private var msaaDepthRBO = 0
    private var builtSamples = 0  // 当前 MSAA FBO 实际使用的采样数
    private var msaaSamples = 4   // 来自 RenderFrame.settings.pipeline

    /** When msaaSamples > 0, returns MSAA FBO for scene rendering; otherwise returns sceneFBO */
    val msaaFBO: Int get() = if (_msaaFBO != 0) _msaaFBO else fboA

    val sceneFBO: Int get() = fboA
    val sceneTexture: Int get() = texA
    val sceneDepth: Int get() = depthTexA

    /** 初始化屏幕四边形及双 FBO 资源。 */
    fun init(settings: RenderSettings) {
        ScreenQuad.init()
        createResources()
        msaaSamples = settings.pipeline.msaaSamples
        if (msaaSamples > 0) buildMsaaFbo(width, height, msaaSamples)
    }

    /** 向后处理链末尾添加一个特效。 */
    fun addEffect(effect: PostProcessEffect) {
        effects.add(effect)
    }

    /** 调整所有帧缓冲器尺寸以匹配视口变化。 */
    fun resize(w: Int, h: Int, settings: RenderSettings) {
        val samples = settings.pipeline.msaaSamples
        // 尺寸、MSAA 开关、MSAA 采样数任一变化都需要重建
        if (w == width && h == height && samples == builtSamples && samples == msaaSamples) return
        msaaSamples = samples
        width = w; height = h
        disposeResources()
        createResources()
        if (samples > 0) buildMsaaFbo(w, h, samples) else builtSamples = 0
    }

    /** 依次应用所有已注册的后处理特效，使用双 FBO 乒乓传递纹理。 */
    fun apply(settings: RenderSettings) {
        if (!enabled || effects.isEmpty()) return
        finalOutputLinear = true
        var srcTex = texA
        var dstFBO = fboB
        var effectCount = 0
        val post = settings.postProcess
        for (effect in effects) {
            // Check config flags
            val skip = when (effect) {
                // SSAO needs depthTexA populated; with MSAA active only color is resolved, depth is not
                is SSAOEffect -> !post.ssaoEnabled || _msaaFBO != 0
                is SSREffect -> !post.ssrEnabled || _msaaFBO != 0
                is BloomEffect -> !post.bloomEnabled
                is FXAAEffect -> !post.fxaaEnabled
                is ACESToneMapEffect -> !post.tonemapEnabled
                else -> false
            }
            if (skip) continue

            if (effect is SSAOEffect) {
                effect.apply(srcTex, depthTexA, projectionMatrix, dstFBO, width, height, settings)
            } else if (effect is SSREffect) {
                effect.apply(srcTex, depthTexA, projectionMatrix, viewMatrix, dstFBO, width, height, settings)
            } else {
                effect.apply(srcTex, dstFBO, width, height, settings)
            }
            if (effect is ACESToneMapEffect) {
                finalOutputLinear = false
            }
            effectCount++
            // Ping-pong: result is in dstFBO, make it the source for next effect
            srcTex = if (dstFBO == fboB) texB else texA
            dstFBO = if (dstFBO == fboB) fboA else fboB
        }
        // After odd number of effects, result is in fboB — blit it back to fboA
        if (effectCount % 2 == 1) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fboB)
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fboA)
            glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }
    }

    private val blitShader by lazy { ShaderManager.get("blit") }

    /** 将最终渲染结果从 texA 着色器绘制到目标帧缓冲。 */
    fun blitToScreen(targetFBO: Int, settings: RenderSettings) {
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        glDisable(GL_DEPTH_TEST)
        glDisable(GL_CULL_FACE)
        // Use NEAREST to avoid bilinear blur on 1:1 copy
        glBindTexture(GL_TEXTURE_2D, texA)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        blitShader.use()
        blitShader.setInt("source", 0)
        blitShader.setInt("sourceLinear", if (finalOutputLinear) 1 else 0)
        glActiveTexture(GL_TEXTURE0)
        ScreenQuad.draw()
        glBindTexture(GL_TEXTURE_2D, 0)
        // texA 是乒乓复用的场景纹理，恢复默认过滤参数，避免污染后续 effect 的采样
        glBindTexture(GL_TEXTURE_2D, texA)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glBindTexture(GL_TEXTURE_2D, 0)
        glEnable(GL_DEPTH_TEST)
        if (settings.pipeline.cullFace) glEnable(GL_CULL_FACE)
    }

    /** 绑定屏幕四边形用于全屏纹理绘制。 */
    fun bindQuad() {
        ScreenQuad.draw()
    }

    private fun buildMsaaFbo(w: Int, h: Int, samples: Int) {
        disposeMsaaResources()
        _msaaFBO = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, _msaaFBO)

        msaaColorRBO = glGenRenderbuffers()
        glBindRenderbuffer(GL_RENDERBUFFER, msaaColorRBO)
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA16F, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, msaaColorRBO)

        msaaDepthRBO = glGenRenderbuffers()
        glBindRenderbuffer(GL_RENDERBUFFER, msaaDepthRBO)
        // Use GL_DEPTH_COMPONENT24 to match fboA's depth texture format — required for glBlitFramebuffer
        glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH_COMPONENT24, w, h)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, msaaDepthRBO)

        val status = glCheckFramebufferStatus(GL_FRAMEBUFFER)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            logger.warn("MSAA FBO incomplete (0x{}), falling back to no MSAA", status.toString(16))
            disposeMsaaResources()  // _msaaFBO → 0, msaaFBO getter falls back to fboA
            builtSamples = 0
        } else {
            builtSamples = samples
        }
    }

    fun resolveToSceneFbo(w: Int, h: Int) {
        if (_msaaFBO == 0) return  // MSAA not active; scene already in fboA, nothing to resolve
        glBindFramebuffer(GL_READ_FRAMEBUFFER, _msaaFBO)
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fboA)
        // Color-only blit: OpenGL spec §4.3.2 prohibits depth blit from multisampled → non-multisampled FBO
        glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL_COLOR_BUFFER_BIT, GL_NEAREST)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun disposeMsaaResources() {
        if (_msaaFBO != 0) {
            glDeleteFramebuffers(_msaaFBO); _msaaFBO = 0
        }
        if (msaaColorRBO != 0) {
            glDeleteRenderbuffers(msaaColorRBO); msaaColorRBO = 0
        }
        if (msaaDepthRBO != 0) {
            glDeleteRenderbuffers(msaaDepthRBO); msaaDepthRBO = 0
        }
    }

    private fun createResources() {
        fboA = glGenFramebuffers()
        texA = createColorTexture()
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texA, 0)

        fboB = glGenFramebuffers()
        texB = createColorTexture()
        glBindFramebuffer(GL_FRAMEBUFFER, fboB)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texB, 0)

        depthTexA = createDepthTexture()
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTexA, 0)

        // Verify FBO completeness
        glBindFramebuffer(GL_FRAMEBUFFER, fboA)
        val statusA = glCheckFramebufferStatus(GL_FRAMEBUFFER)
        if (statusA != GL_FRAMEBUFFER_COMPLETE) {
            logger.error("PostProcessPipeline: fboA incomplete, status=0x{}", statusA.toString(16))
        }
        glBindFramebuffer(GL_FRAMEBUFFER, fboB)
        val statusB = glCheckFramebufferStatus(GL_FRAMEBUFFER)
        if (statusB != GL_FRAMEBUFFER_COMPLETE) {
            logger.error("PostProcessPipeline: fboB incomplete, status=0x{}", statusB.toString(16))
        }

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun createDepthTexture(): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(
            GL_TEXTURE_2D,
            0,
            GL_DEPTH_COMPONENT24,
            width,
            height,
            0,
            GL_DEPTH_COMPONENT,
            GL_FLOAT,
            null as java.nio.FloatBuffer?
        )
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    private fun createColorTexture(): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, width, height, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    private fun disposeResources() {
        if (fboA != 0) {
            glDeleteFramebuffers(fboA); fboA = 0
        }
        if (texA != 0) {
            glDeleteTextures(texA); texA = 0
        }
        if (fboB != 0) {
            glDeleteFramebuffers(fboB); fboB = 0
        }
        if (texB != 0) {
            glDeleteTextures(texB); texB = 0
        }
        if (depthTexA != 0) {
            glDeleteTextures(depthTexA); depthTexA = 0
        }
    }

    /** 释放所有特效及帧缓冲器资源。 */
    override fun dispose() {
        effects.forEach { it.dispose() }; effects.clear()
        disposeMsaaResources()
        disposeResources()
    }
}
