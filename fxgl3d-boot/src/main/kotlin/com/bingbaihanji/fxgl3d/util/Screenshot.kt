package com.bingbaihanji.fxgl3d.util

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.lwjgl.stb.STBImageWrite.stbi_write_png
import java.nio.file.Files
import java.nio.file.Paths

data class ScreenshotRequestEvent(val path: String)

/** 屏幕截图工具，使用 OpenGL 读取像素并保存为 PNG */
object Screenshot {
    /** 截图当前 OpenGL 帧缓冲区到指定 PNG 文件 */
    fun capture(width: Int, height: Int, outputPath: String) {
        val pixels = BufferUtils.createByteBuffer(width * height * 4)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)

        // Flip vertically (OpenGL origin is bottom-left)
        val flipped = BufferUtils.createByteBuffer(width * height * 4)
        val rowSize = width * 4
        val row = ByteArray(rowSize)
        for (y in height - 1 downTo 0) {
            pixels.position(y * rowSize)
            pixels.get(row, 0, rowSize)
            flipped.put(row)
        }
        flipped.flip()

        val path = Paths.get(outputPath)
        Files.createDirectories(path.parent)
        stbi_write_png(outputPath, width, height, 4, flipped, width * 4)
    }
}
