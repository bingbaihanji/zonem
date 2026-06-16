package com.bingbaihanji.fxgl3d.ui.panels.texture

import javafx.application.Platform
import javafx.scene.image.Image
import javafx.scene.image.PixelReader
import javafx.scene.image.PixelWriter
import javafx.scene.image.WritableImage
import javafx.scene.paint.Color
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executors

/** 后台线程加载贴图 + 通道分离 */
object TextureAsyncLoader {

    sealed class Result {
        data class Success(
            val image: Image,
            val channelImages: Map<TextureCanvas.Channel, Image>,
            val hasAlpha: Boolean,
        ) : Result()
        data class Failure(val error: String) : Result()
    }

    private val executor = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "TextureAsyncLoader").apply { isDaemon = true }
    }

    fun load(path: String, callback: (Result) -> Unit) {
        executor.submit {
            val result = doLoad(path)
            Platform.runLater { callback(result) }
        }
    }

    private fun doLoad(path: String): Result {
        return try {
            val file = File(path)
            if (!file.exists()) return Result.Failure("文件不存在: $path")

            val img = FileInputStream(file).use { Image(it) }
            if (img.isError) return Result.Failure(img.exception?.message ?: "未知错误")

            // 分通道生成 4 张 WritableImage
            val w = img.width.toInt()
            val h = img.height.toInt()
            val reader: PixelReader = img.pixelReader ?: return Result.Failure("无法读取像素")

            val rImg = WritableImage(w, h)
            val gImg = WritableImage(w, h)
            val bImg = WritableImage(w, h)
            val aImg = WritableImage(w, h)
            val rW = rImg.pixelWriter; val gW = gImg.pixelWriter
            val bW = bImg.pixelWriter; val aW = aImg.pixelWriter

            var hasAlpha = false
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val argb = reader.getArgb(x, y)
                    val a = (argb ushr 24) and 0xFF
                    val r = (argb ushr 16) and 0xFF
                    val g = (argb ushr 8) and 0xFF
                    val b = argb and 0xFF
                    if (a < 255) hasAlpha = true

                    rW.setColor(x, y, Color.rgb(r, r, r))
                    gW.setColor(x, y, Color.rgb(g, g, g))
                    bW.setColor(x, y, Color.rgb(b, b, b))
                    aW.setColor(x, y, Color.rgb(a, a, a))
                }
            }

            Result.Success(
                image = img,
                channelImages = mapOf(
                    TextureCanvas.Channel.R to rImg,
                    TextureCanvas.Channel.G to gImg,
                    TextureCanvas.Channel.B to bImg,
                    TextureCanvas.Channel.A to aImg,
                ),
                hasAlpha = hasAlpha,
            )
        } catch (e: Exception) {
            Result.Failure(e.message ?: e.javaClass.simpleName)
        }
    }
}
