package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.structure.Bounds3
import com.bingbaihanji.fxgl3d.api.loader.LoadedModel
import com.bingbaihanji.fxgl3d.api.loader.ModelInfo
import com.bingbaihanji.fxgl3d.api.loader.ModelLoadException
import com.bingbaihanji.fxgl3d.api.loader.ModelLoader
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** STL 模型加载器：支持 ASCII 和二进制格式的立体光刻文件解析 */
class StlLoader : ModelLoader {

    override fun getExtensions(): List<String> = listOf(".stl")

    override fun load(path: String): LoadedModel {
        val file = File(path)
        val model = if (isAsciiStl(file)) {
            parseAscii(file)
        } else {
            parseBinary(file)
        }
        return LoadedModel.of(model)
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        return if (isAsciiStl(file)) {
            probeAscii(file)
        } else {
            probeBinary(file)
        }
    }

    private fun isAsciiStl(file: File): Boolean {
        return try {
            // Read first 200 bytes
            val bytes = if (file.length() < 200) file.readBytes() else {
                file.inputStream().use { it.readNBytes(200) }
            }

            // ASCII STL files never contain null bytes (0x00).
            // Binary STL headers may contain "solid" and "facet" text, but the
            // binary triangle count or padding bytes will include null bytes.
            if (bytes.any { it == 0.toByte() }) return false

            val header = bytes.toString(Charsets.US_ASCII)
            // ASCII STL: starts with "solid", and within first 200 bytes contains "facet"
            header.trimStart().startsWith("solid", ignoreCase = true) &&
                    header.contains("facet", ignoreCase = true)
        } catch (e: Exception) {
            false
        }
    }

    private fun parseAscii(file: File): Model {
        val text = file.readText(Charsets.US_ASCII)
        val welder = VertexWelder()

        val normalPattern = Regex("""facet\s+normal\s+([-\d.eE+]+)\s+([-\d.eE+]+)\s+([-\d.eE+]+)""")
        val vertexPattern = Regex("""vertex\s+([-\d.eE+]+)\s+([-\d.eE+]+)\s+([-\d.eE+]+)""")

        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val normalMatch = normalPattern.find(line)
            if (normalMatch != null) {
                val nx = normalMatch.groupValues[1].toFloat()
                val ny = normalMatch.groupValues[2].toFloat()
                val nz = normalMatch.groupValues[3].toFloat()
                val normal = Vector3f(nx, ny, nz)

                // Collect 3 vertices
                var collected = 0
                while (collected < 3 && i + 1 < lines.size) {
                    i++
                    val nextLine = lines[i].trim()
                    val vMatch = vertexPattern.find(nextLine)
                    if (vMatch != null) {
                        val vx = vMatch.groupValues[1].toFloat()
                        val vy = vMatch.groupValues[2].toFloat()
                        val vz = vMatch.groupValues[3].toFloat()
                        welder.add(Vector3f(vx, vy, vz), normal)
                        collected++
                    }
                }
            }
            i++
        }

        return welder.toModel(file.nameWithoutExtension)
    }

    private fun parseBinary(file: File): Model {
        val bytes = file.readBytes()
        if (bytes.size < 84) throw ModelLoadException("Invalid binary STL (too small): ${file.path}")
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // Skip 80-byte header
        buffer.position(80)

        val triangleCount = buffer.getInt()
        val welder = VertexWelder()

        for (t in 0 until triangleCount) {
            if (buffer.remaining() < 50) break // 12+36+2 = 50 bytes per triangle
            val nx = buffer.getFloat()
            val ny = buffer.getFloat()
            val nz = buffer.getFloat()
            val normal = Vector3f(nx, ny, nz)

            for (v in 0 until 3) {
                val vx = buffer.getFloat()
                val vy = buffer.getFloat()
                val vz = buffer.getFloat()
                welder.add(Vector3f(vx, vy, vz), normal)
            }

            // Skip 2-byte attribute byte count
            buffer.getShort()
        }

        return welder.toModel(file.nameWithoutExtension)
    }

    /**
     * STL 顶点焊接：按 (位置 + 法线) 去重，消除每三角形 3 个独立顶点的 3 倍内存浪费。
     * 法线参与 key，保持逐面法线的平直着色语义不变。
     */
    private class VertexWelder {
        private data class Key(val x: Int, val y: Int, val z: Int, val nx: Int, val ny: Int, val nz: Int)

        private val map = HashMap<Key, Int>()
        private val vertices = mutableListOf<Vertex>()
        private val indices = mutableListOf<Int>()

        fun add(pos: Vector3f, normal: Vector3f) {
            val key = Key(
                pos.x.toRawBits(), pos.y.toRawBits(), pos.z.toRawBits(),
                normal.x.toRawBits(), normal.y.toRawBits(), normal.z.toRawBits(),
            )
            val idx = map.getOrPut(key) {
                vertices.add(Vertex(position = pos, normal = normal))
                vertices.size - 1
            }
            indices.add(idx)
        }

        fun toModel(name: String): Model {
            val mesh = Mesh(vertices = vertices, indices = indices)
            return Model(
                name = name,
                meshes = listOf(mesh),
                boundingBox = Model.computeAABB(listOf(mesh)),
            )
        }
    }

    private fun probeAscii(file: File): ModelInfo {
        val text = file.readText(Charsets.US_ASCII)
        val vertexCount = text.split("\n").count { it.trimStart().startsWith("vertex") }
        val triangleCount = text.split("\n").count { it.trimStart().startsWith("facet") }
        return ModelInfo(
            vertexCount,
            triangleCount,
            true,
            false,
            false,
            Bounds3.of(Vector3f(), Vector3f()),
        )
    }

    private fun probeBinary(file: File): ModelInfo {
        val bytes = file.readBytes()
        if (bytes.size < 84) {
            return ModelInfo(0, 0, false, false, false, Bounds3.of(Vector3f(), Vector3f()))
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(80)
        val triangleCount = buffer.getInt()
        return ModelInfo(
            triangleCount * 3,
            triangleCount,
            true,
            false,
            false,
            Bounds3.of(Vector3f(), Vector3f()),
        )
    }
}
