package com.bingbaihanji.fxgl3d.draw.opengl.graphics

import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.opengl.EXTTextureFilterAnisotropic
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL14.GL_TEXTURE_LOD_BIAS
import org.lwjgl.opengl.GL30.*
import org.lwjgl.stb.STBImage.*
import org.lwjgl.system.MemoryStack
import java.nio.ByteBuffer

/** CPU 端纹理数据，用于异步解码后上传至 GPU */
data class TextureData(
    val buffer: ByteBuffer,
    val width: Int,
    val height: Int,
)

/** OpenGL 2D 纹理：封装纹理 ID 和尺寸，支持从文件或内存加载 */
class Texture(val id: Int, val width: Int, val height: Int) : Disposable {

    /** 将纹理绑定到指定纹理单元（默认单元 0） */
    fun bind(unit: Int = 0) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, id)
    }

    /** 解绑当前 2D 纹理 */
    fun unbind() {
        glBindTexture(GL_TEXTURE_2D, 0)
    }

    override fun dispose() {
        glDeleteTextures(id)
    }

    companion object {
        private const val MAX_TEXTURE_ANISOTROPY = 16f
        private const val TEXTURE_LOD_BIAS = 0.35f

        /** 从文件路径加载纹理图片并生成 OpenGL 纹理对象（sRGB 色彩空间，用于颜色贴图） */
        fun loadFromFile(path: String): Texture {
            val stack = MemoryStack.stackPush()
            return try {
                val widthBuf = stack.mallocInt(1)
                val heightBuf = stack.mallocInt(1)
                val channelsBuf = stack.mallocInt(1)

                stbi_set_flip_vertically_on_load(true)
                val imageData = stbi_load(path, widthBuf, heightBuf, channelsBuf, 4)
                    ?: throw RuntimeException("Failed to load texture: $path - ${stbi_failure_reason()}")

                val w = widthBuf[0]
                val h = heightBuf[0]
                val texture = createTexture(imageData, w, h, GL_SRGB8_ALPHA8)
                stbi_image_free(imageData)
                texture
            } finally {
                stack.close()
            }
        }

        /** 从文件路径加载线性数据纹理（用于法线、粗糙度、AO 等非颜色贴图） */
        fun loadFromFileLinear(path: String): Texture {
            val stack = MemoryStack.stackPush()
            return try {
                val widthBuf = stack.mallocInt(1)
                val heightBuf = stack.mallocInt(1)
                val channelsBuf = stack.mallocInt(1)

                stbi_set_flip_vertically_on_load(true)
                val imageData = stbi_load(path, widthBuf, heightBuf, channelsBuf, 4)
                    ?: throw RuntimeException("Failed to load texture: $path - ${stbi_failure_reason()}")

                val w = widthBuf[0]
                val h = heightBuf[0]
                val texture = createTexture(imageData, w, h, GL_RGBA8)
                stbi_image_free(imageData)
                texture
            } finally {
                stack.close()
            }
        }

        /** 从内存 ByteBuffer 加载纹理图片并生成 OpenGL 纹理对象 */
        fun loadFromMemory(data: ByteBuffer): Texture {
            val stack = MemoryStack.stackPush()
            return stack.use { stack ->
                val widthBuf = stack.mallocInt(1)
                val heightBuf = stack.mallocInt(1)
                val channelsBuf = stack.mallocInt(1)

                stbi_set_flip_vertically_on_load(true)
                val imageData = stbi_load_from_memory(data, widthBuf, heightBuf, channelsBuf, 4)
                    ?: throw RuntimeException("Failed to load texture from memory: ${stbi_failure_reason()}")

                val w = widthBuf[0]
                val h = heightBuf[0]
                val texture = createTexture(imageData, w, h, GL_SRGB8_ALPHA8)
                stbi_image_free(imageData)
                texture
            }
        }

        /** 仅在 CPU 端解码纹理文件，返回原始数据（不创建 GL 纹理） */
        fun decodeFromFile(path: String): TextureData {
            val stack = MemoryStack.stackPush()
            return stack.use { stack ->
                val widthBuf = stack.mallocInt(1)
                val heightBuf = stack.mallocInt(1)
                val channelsBuf = stack.mallocInt(1)

                stbi_set_flip_vertically_on_load(true)
                val imageData = stbi_load(path, widthBuf, heightBuf, channelsBuf, 4)
                    ?: throw RuntimeException("Failed to load texture: $path - ${stbi_failure_reason()}")

                val w = widthBuf[0]
                val h = heightBuf[0]

                val copy = java.nio.ByteBuffer.allocateDirect(w * h * 4)
                copy.put(imageData)
                copy.flip()

                stbi_image_free(imageData)
                TextureData(copy, w, h)
            }
        }

        /** 从 CPU 端数据创建 GL 纹理（必须在 GL 线程调用） */
        fun createFromData(data: TextureData, sRGB: Boolean = true): Texture {
            val internalFormat = if (sRGB) GL_SRGB8_ALPHA8 else GL_RGBA8
            val textureId = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, textureId)
            configureSampling()
            glTexImage2D(
                GL_TEXTURE_2D,
                0,
                internalFormat,
                data.width,
                data.height,
                0,
                GL_RGBA,
                GL_UNSIGNED_BYTE,
                data.buffer
            )
            glGenerateMipmap(GL_TEXTURE_2D)
            glBindTexture(GL_TEXTURE_2D, 0)
            return Texture(textureId, data.width, data.height)
        }

        private fun createTexture(imageData: ByteBuffer, width: Int, height: Int, internalFormat: Int): Texture {
            val textureId = glGenTextures()
            glBindTexture(GL_TEXTURE_2D, textureId)
            configureSampling()
            glTexImage2D(GL_TEXTURE_2D, 0, internalFormat, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, imageData)
            glGenerateMipmap(GL_TEXTURE_2D)
            glBindTexture(GL_TEXTURE_2D, 0)
            return Texture(textureId, width, height)
        }

        private fun configureSampling() {
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_LOD_BIAS, TEXTURE_LOD_BIAS)

            val capabilities = GL.getCapabilities()
            if (capabilities.GL_EXT_texture_filter_anisotropic) {
                val maxAniso = glGetFloat(EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT)
                val targetAniso = maxAniso.coerceIn(1f, MAX_TEXTURE_ANISOTROPY)
                glTexParameterf(
                    GL_TEXTURE_2D,
                    EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT,
                    targetAniso,
                )
            }
        }
    }
}
