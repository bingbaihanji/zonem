package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.structure.Bounds3
import com.bingbaihanji.fxgl3d.api.loader.LoadedModel
import com.bingbaihanji.fxgl3d.api.loader.ModelInfo
import com.bingbaihanji.fxgl3d.api.loader.ModelLoadException
import com.bingbaihanji.fxgl3d.api.loader.ModelLoader
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlin.math.min

/** PCD 点云加载器：解析 Point Cloud Data 格式（ASCII 和二进制），支持 RGB 颜色 */
class PcdLoader : ModelLoader {

    override fun getExtensions(): List<String> = listOf(".pcd")

    override fun load(path: String): LoadedModel {
        val file = File(path)
        val header = parseHeader(file)
        val vertices = when (header.dataType) {
            PcdDataType.ASCII -> parseAscii(file, header)
            PcdDataType.BINARY -> parseBinary(file, header)
        }

        val mesh = Mesh(
            vertices = vertices,
            indices = vertices.indices.toList(),
            renderMode = RenderMode.POINTS,
        )
        return LoadedModel.of(
            Model(
                name = file.nameWithoutExtension,
                meshes = listOf(mesh),
                boundingBox = Model.computeAABB(listOf(mesh)),
            )
        )
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        val header = parseHeader(file)
        val hasColor = header.fields.any { it.equals("rgb", ignoreCase = true) || it.equals("rgba", ignoreCase = true) }
        return ModelInfo(
            header.pointCount,
            0,
            header.fields.any { it.startsWith("normal_") },
            false,
            hasColor,
            Bounds3.of(Vector3f(), Vector3f()),
        )
    }

    private enum class PcdDataType { ASCII, BINARY }

    private data class PcdHeader(
        val fields: List<String>,
        val sizes: List<Int>,
        val types: List<Char>,
        val counts: List<Int>,
        val width: Int,
        val height: Int,
        val pointCount: Int,
        val dataType: PcdDataType,
        val headerEndOffset: Long,
    )

    private fun parseHeader(file: File): PcdHeader {
        var fields = emptyList<String>()
        var sizes = emptyList<Int>()
        var types = emptyList<Char>()
        var counts = emptyList<Int>()
        var width = 0
        var height = 0
        var pointCount = 0
        var dataType = PcdDataType.ASCII

        RandomAccessFile(file, "r").use { raf ->
            while (true) {
                val lineBytes = mutableListOf<Byte>()
                var b = raf.read()
                if (b == -1) throw ModelLoadException("PCD header incomplete")
                while (b != '\n'.code && b != '\r'.code && b != -1) {
                    lineBytes.add(b.toByte())
                    b = raf.read()
                }
                // Consume optional \r after \n
                if (b == '\r'.code) {
                    raf.read() // skip \n
                }
                val line = String(lineBytes.toByteArray(), Charsets.US_ASCII).trim()
                if (line.isEmpty()) continue

                when {
                    line.startsWith("VERSION") -> { /* skip */
                    }

                    line.startsWith("FIELDS") -> {
                        fields = line.split("\\s+".toRegex()).drop(1)
                    }

                    line.startsWith("SIZE") -> {
                        sizes = line.split("\\s+".toRegex()).drop(1).map { it.toInt() }
                    }

                    line.startsWith("TYPE") -> {
                        types = line.split("\\s+".toRegex()).drop(1).map { it[0] }
                    }

                    line.startsWith("COUNT") -> {
                        counts = line.split("\\s+".toRegex()).drop(1).map { it.toInt() }
                    }

                    line.startsWith("WIDTH") -> {
                        width = line.split("\\s+".toRegex())[1].toInt()
                    }

                    line.startsWith("HEIGHT") -> {
                        height = line.split("\\s+".toRegex())[1].toInt()
                    }

                    line.startsWith("POINTS") -> {
                        pointCount = line.split("\\s+".toRegex())[1].toInt()
                    }

                    line.startsWith("DATA") -> {
                        val dataStr = line.split("\\s+".toRegex())[1]
                        dataType = when (dataStr.lowercase()) {
                            "ascii" -> PcdDataType.ASCII
                            "binary" -> PcdDataType.BINARY
                            else -> throw ModelLoadException("Unsupported PCD data type: $dataStr")
                        }
                        // After DATA header, everything else is data
                        return PcdHeader(
                            fields = fields,
                            sizes = sizes,
                            types = types,
                            counts = counts,
                            width = width,
                            height = height,
                            pointCount = if (pointCount > 0) pointCount else width * height,
                            dataType = dataType,
                            headerEndOffset = raf.filePointer,
                        )
                    }
                }
            }
        }
    }

    private fun parseAscii(file: File, header: PcdHeader): List<Vertex> {
        val xIdx = header.fields.indexOfFirst { it.equals("x", ignoreCase = true) }
        val yIdx = header.fields.indexOfFirst { it.equals("y", ignoreCase = true) }
        val zIdx = header.fields.indexOfFirst { it.equals("z", ignoreCase = true) }
        val rgbIdx =
            header.fields.indexOfFirst { it.equals("rgb", ignoreCase = true) || it.equals("rgba", ignoreCase = true) }

        val lines = file.readLines(Charsets.US_ASCII)
        val headerLineCount = lines.indexOfFirst { it.trimStart().startsWith("DATA") }
        val dataLines = lines.drop(headerLineCount + 1).filter { it.isNotBlank() }
            .take(header.pointCount)

        return dataLines.map { line ->
            val parts = line.trim().split("\\s+".toRegex())

            val pos = Vector3f(
                parts.getOrElse(xIdx) { "0" }.toFloat(),
                parts.getOrElse(yIdx) { "0" }.toFloat(),
                parts.getOrElse(zIdx) { "0" }.toFloat(),
            )
            val color = if (rgbIdx >= 0) {
                val rawStr = parts.getOrElse(rgbIdx) { "0" }
                unpackRgb(parsePackedRgb(rawStr))
            } else {
                null
            }
            Vertex(position = pos, color = color)
        }
    }

    private fun parseBinary(file: File, header: PcdHeader): List<Vertex> {
        val xIdx = header.fields.indexOfFirst { it.equals("x", ignoreCase = true) }
        val yIdx = header.fields.indexOfFirst { it.equals("y", ignoreCase = true) }
        val zIdx = header.fields.indexOfFirst { it.equals("z", ignoreCase = true) }
        val rgbIdx =
            header.fields.indexOfFirst { it.equals("rgb", ignoreCase = true) || it.equals("rgba", ignoreCase = true) }

        // Calculate stride: sum of (size * count) for each field
        val strides = header.fields.indices.map { i ->
            val size = header.sizes.getOrElse(i) { 4 }
            val count = header.counts.getOrElse(i) { 1 }
            size * count
        }
        val stride = strides.sum()

        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            val buffer = channel.map(
                FileChannel.MapMode.READ_ONLY,
                header.headerEndOffset,
                file.length() - header.headerEndOffset,
            )
            buffer.order(ByteOrder.LITTLE_ENDIAN)

            val vertices = mutableListOf<Vertex>()
            val count = min(header.pointCount, buffer.remaining() / stride)

            for (i in 0 until count) {
                val startPos = buffer.position()
                val pos = if (xIdx >= 0) {
                    Vector3f(
                        readField(buffer, header.sizes.getOrElse(xIdx) { 4 }, header.types.getOrElse(xIdx) { 'F' }),
                        readField(buffer, header.sizes.getOrElse(yIdx) { 4 }, header.types.getOrElse(yIdx) { 'F' }),
                        readField(buffer, header.sizes.getOrElse(zIdx) { 4 }, header.types.getOrElse(zIdx) { 'F' }),
                    )
                } else {
                    Vector3f()
                }

                val color = if (rgbIdx >= 0) {
                    // Seek to rgb field position
                    val offset = strides.take(rgbIdx).sum()
                    buffer.position(startPos + offset)
                    val raw = readField(buffer, 4, 'I').toInt()
                    buffer.position(startPos + stride)
                    unpackRgb(raw)
                } else {
                    buffer.position(startPos + stride)
                    null
                }

                vertices.add(Vertex(position = pos, color = color))
            }

            return vertices
        }
    }

    private fun readField(buffer: ByteBuffer, size: Int, type: Char): Float {
        return when (type.uppercaseChar()) {
            'F' -> when (size) {
                4 -> buffer.getFloat(); 8 -> buffer.getDouble().toFloat(); else -> buffer.getFloat()
            }

            'I', 'U' -> when (size) {
                1 -> (buffer.get().toInt() and 0xFF).toFloat(); 2 -> buffer.getShort().toFloat(); 4 -> buffer.getInt()
                    .toFloat(); else -> buffer.getInt().toFloat()
            }

            else -> buffer.getFloat()
        }
    }

    /**
     * 解析 PCD 中打包的 rgb/rgba 字段。
     * ASCII PCD 通常把打包的 uint32 按 float 位模式写出（如 "4.2108e+06"），
     * 部分工具直接写十进制整数，两者都兼容。
     */
    private fun parsePackedRgb(rawStr: String): Int {
        return if (rawStr.any { it == '.' || it == 'e' || it == 'E' }) {
            java.lang.Float.floatToRawIntBits(rawStr.toFloat())
        } else {
            rawStr.toLong().toInt()
        }
    }

    /** PCD 打包格式为 (r << 16) | (g << 8) | b */
    private fun unpackRgb(rgb: Int): FloatArray {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        return floatArrayOf(r, g, b, 1f)
    }
}
