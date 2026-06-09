package com.bingbaihanji.fxgl3d.graphics

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.lwjgl.stb.STBImage.*
import org.lwjgl.system.MemoryStack
import org.slf4j.LoggerFactory

class EnvironmentMap : Disposable {
    var hdrEquirectTex = 0; private set
    var irradianceMap = 0; private set
    var prefilterMap = 0; private set
    var brdfLUT = 0; private set
    var cubemapTex = 0; private set
    var hdrTexWidth = 0; private set
    var hdrTexHeight = 0; private set

    val isLoaded: Boolean get() = irradianceMap != 0

    @Volatile
    private var pendingHDRPath: String? = null

    companion object {
        private val logger = LoggerFactory.getLogger(EnvironmentMap::class.java)
    }

    fun requestLoadHDR(path: String) {
        pendingHDRPath = path
    }

    fun processPendingLoad() {
        val path = pendingHDRPath ?: return
        pendingHDRPath = null
        logger.info("EnvMap: loading HDR on GL thread: {}", path)
        val ok = loadFromHDR(path)
        if (ok) {
            logger.info("EnvMap: generating IBL pipeline...")
            generateIBLPipeline()
            logger.info("EnvMap: IBL pipeline complete")
        }
    }

    fun loadFromHDR(hdrPath: String): Boolean = when (hdrPath.substringAfterLast('.', "").lowercase()) {
        "exr" -> loadEXR(hdrPath)
        else -> loadHDR(hdrPath)
    }

    private fun loadHDR(hdrPath: String): Boolean {
        MemoryStack.stackPush().use { stack ->
            val w = stack.mallocInt(1);
            val h = stack.mallocInt(1);
            val c = stack.mallocInt(1)
            stbi_set_flip_vertically_on_load(true)
            val data = stbi_loadf(hdrPath, w, h, c, 3) ?: return false
            uploadEquirectTexture(data, w[0], h[0])
            stbi_image_free(data)
            logger.info("EnvMap: HDR loaded {}x{}", w[0], h[0])
            return true
        }
    }

    private fun loadEXR(path: String): Boolean {
        return try {
            val pdata = org.lwjgl.PointerBuffer.allocateDirect(1)
            val pw = BufferUtils.createIntBuffer(1);
            val ph = BufferUtils.createIntBuffer(1)
            val perr = org.lwjgl.PointerBuffer.allocateDirect(1)
            val ret = org.lwjgl.util.tinyexr.TinyEXR.LoadEXRWithLayer(pdata, pw, ph, path, "", perr)
            if (ret != 0) {
                val ep = perr[0]
                val msg = if (ep != 0L) org.lwjgl.system.MemoryUtil.memUTF8(ep) else "code=$ret"
                logger.error("EnvMap: EXR load failed: {}", msg)
                return false
            }
            val w = pw[0];
            val h = ph[0];
            val ptr = pdata[0]
            val rgba = org.lwjgl.system.MemoryUtil.memFloatBuffer(ptr, w * h * 4)
            val rgb = BufferUtils.createFloatBuffer(w * h * 3)
            for (row in (h - 1) downTo 0)
                for (col in 0 until w) {
                    val off = (row * w + col) * 4
                    rgb.put(rgba.get(off)).put(rgba.get(off + 1)).put(rgba.get(off + 2))
                }
            rgb.flip()
            uploadEquirectTexture(rgb, w, h)
            org.lwjgl.system.MemoryUtil.nmemFree(ptr)
            logger.info("EnvMap: EXR uploaded {}x{}", w, h)
            true
        } catch (e: Exception) {
            logger.error("EnvMap: EXR error: {}", e.message)
            false
        }
    }

    private fun uploadEquirectTexture(data: java.nio.FloatBuffer, w: Int, h: Int) {
        // Clear stale IBL maps (equirect path doesn't generate them)
        if (irradianceMap != 0) {
            glDeleteTextures(irradianceMap); irradianceMap = 0
        }
        if (prefilterMap != 0) {
            glDeleteTextures(prefilterMap); prefilterMap = 0
        }
        if (brdfLUT != 0) {
            glDeleteTextures(brdfLUT); brdfLUT = 0
        }
        if (hdrEquirectTex != 0) glDeleteTextures(hdrEquirectTex)
        hdrEquirectTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, hdrEquirectTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, data)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        hdrTexWidth = w; hdrTexHeight = h
    }

    // --- IBL Pipeline ---

    private fun generateIBLPipeline() {
        if (hdrEquirectTex == 0) return
        generateCubemap()
        generateIrradiance()
        generatePrefilter()
        generateBRDFLUT()
    }

    private fun generateCubemap() {
        val size = 512
        if (cubemapTex != 0) glDeleteTextures(cubemapTex)
        cubemapTex = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)
        for (i in 0 until 6) {
            glTexImage2D(
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                0,
                GL_RGB16F,
                size,
                size,
                0,
                GL_RGB,
                GL_FLOAT,
                null as java.nio.FloatBuffer?
            )
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("equirect_to_cubemap")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("equirectangularMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, hdrEquirectTex)

        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, -1f, 0f, -1f, 0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        val projArray = FloatArray(16)
        captureProj.get(projArray)
        for (i in 0 until 6) {
            val viewArray = FloatArray(16)
            captureViews[i].get(viewArray)
            shader.setMat4("view", viewArray)
            shader.setMat4("projection", projArray)
            glFramebufferTexture2D(
                GL_FRAMEBUFFER,
                GL_COLOR_ATTACHMENT0,
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                cubemapTex,
                0
            )
            glViewport(0, 0, size, size)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            ScreenQuad.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)

        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)
        glGenerateMipmap(GL_TEXTURE_CUBE_MAP)
    }

    private fun generateIrradiance() {
        val size = 32
        if (irradianceMap != 0) glDeleteTextures(irradianceMap)
        irradianceMap = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, irradianceMap)
        for (i in 0 until 6) {
            glTexImage2D(
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                0,
                GL_RGB16F,
                size,
                size,
                0,
                GL_RGB,
                GL_FLOAT,
                null as java.nio.FloatBuffer?
            )
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("irradiance_convolution")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("environmentMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)

        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, -1f, 0f, -1f, 0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        val projArray = FloatArray(16)
        captureProj.get(projArray)
        for (i in 0 until 6) {
            val viewArray = FloatArray(16)
            captureViews[i].get(viewArray)
            shader.setMat4("view", viewArray)
            shader.setMat4("projection", projArray)
            glFramebufferTexture2D(
                GL_FRAMEBUFFER,
                GL_COLOR_ATTACHMENT0,
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                irradianceMap,
                0
            )
            glViewport(0, 0, size, size)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            ScreenQuad.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    private fun generatePrefilter() {
        val size = 128
        if (prefilterMap != 0) glDeleteTextures(prefilterMap)
        prefilterMap = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, prefilterMap)
        for (i in 0 until 6) {
            glTexImage2D(
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                0,
                GL_RGB16F,
                size,
                size,
                0,
                GL_RGB,
                GL_FLOAT,
                null as java.nio.FloatBuffer?
            )
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
        glGenerateMipmap(GL_TEXTURE_CUBE_MAP)

        val shader = ShaderManager.get("prefilter")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("environmentMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)

        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, -1f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 0f),
            org.joml.Matrix4f().lookAt(0f, 0f, 0f, 0f, 0f, -1f, 0f, -1f, 0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        val projArray = FloatArray(16)
        captureProj.get(projArray)
        val maxMipLevels = 5
        for (mip in 0 until maxMipLevels) {
            val mipSize = (size * Math.pow(0.5, mip.toDouble())).toInt()
            val roughness = mip.toFloat() / (maxMipLevels - 1).toFloat()
            shader.setFloat("roughness", roughness)
            for (i in 0 until 6) {
                val viewArray = FloatArray(16)
                captureViews[i].get(viewArray)
                shader.setMat4("view", viewArray)
                shader.setMat4("projection", projArray)
                glFramebufferTexture2D(
                    GL_FRAMEBUFFER,
                    GL_COLOR_ATTACHMENT0,
                    GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                    prefilterMap,
                    mip
                )
                glViewport(0, 0, mipSize, mipSize)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                ScreenQuad.draw()
            }
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    private fun generateBRDFLUT() {
        val size = 512
        if (brdfLUT != 0) glDeleteTextures(brdfLUT)
        brdfLUT = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, brdfLUT)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG16F, size, size, 0, GL_RG, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("brdf_lut")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, brdfLUT, 0)

        glViewport(0, 0, size, size)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        shader.use()
        ScreenQuad.draw()

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    override fun dispose() {
        if (hdrEquirectTex != 0) {
            glDeleteTextures(hdrEquirectTex); hdrEquirectTex = 0
        }
        if (cubemapTex != 0) {
            glDeleteTextures(cubemapTex); cubemapTex = 0
        }
        if (irradianceMap != 0) {
            glDeleteTextures(irradianceMap); irradianceMap = 0
        }
        if (prefilterMap != 0) {
            glDeleteTextures(prefilterMap); prefilterMap = 0
        }
        if (brdfLUT != 0) {
            glDeleteTextures(brdfLUT); brdfLUT = 0
        }
    }
}
