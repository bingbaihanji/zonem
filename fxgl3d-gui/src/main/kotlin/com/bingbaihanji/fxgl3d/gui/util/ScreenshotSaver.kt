package com.bingbaihanji.fxgl3d.gui.util

import com.bingbaihanji.fxgl3d.api.draw.ImageData
import com.bingbaihanji.fxgl3d.core.StatusMessageEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * 截图编码保存器（boot 侧桥接，M8 迁入 gui）。
 * core 只返回 [ImageData] 原始像素，PNG 编码依赖 java.awt/javax.imageio，留在界面侧。
 */
object ScreenshotSaver {

    /** 将 RGBA8 像素编码为 PNG 写入 [path]，失败时发布状态事件并返回 false。 */
    fun save(image: ImageData, path: String): Boolean = try {
        val buffered = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        val rgba = image.rgba
        val rowSize = image.width * 4
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val i = y * rowSize + x * 4
                val r = rgba.get(i).toInt() and 0xFF
                val g = rgba.get(i + 1).toInt() and 0xFF
                val b = rgba.get(i + 2).toInt() and 0xFF
                val a = rgba.get(i + 3).toInt() and 0xFF
                buffered.setRGB(x, y, (a shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
        File(path).parentFile?.mkdirs()
        ImageIO.write(buffered, "png", File(path))
    } catch (e: Exception) {
        EventBus.publish(StatusMessageEvent("截图保存失败: ${e.message}"))
        false
    }
}
