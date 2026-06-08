package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** STL 模型加载器：支持 ASCII 和二进制格式的立体光刻文件解析 */
class StlLoader : ModelLoader {

    override val extensions: List<String> = listOf(".stl")

    override fun load(path: String): Model {
        val file = File(path)
        return if (isAsciiStl(file)) {
            parseAscii(file)
        } else {
            parseBinary(file)
        }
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
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()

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
                val triVerts = mutableListOf<Vertex>()
                while (triVerts.size < 3 && i + 1 < lines.size) {
                    i++
                    val nextLine = lines[i].trim()
                    val vMatch = vertexPattern.find(nextLine)
                    if (vMatch != null) {
                        val vx = vMatch.groupValues[1].toFloat()
                        val vy = vMatch.groupValues[2].toFloat()
                        val vz = vMatch.groupValues[3].toFloat()
                        triVerts.add(Vertex(position = Vector3f(vx, vy, vz), normal = normal))
                    }
                }

                for (v in triVerts) {
                    val idx = vertices.size
                    vertices.add(v)
                    indices.add(idx)
                }
            }
            i++
        }

        val mesh = Mesh(vertices = vertices, indices = indices)
        return Model(
            name = file.nameWithoutExtension,
            meshes = listOf(mesh),
            boundingBox = Model.computeAABB(listOf(mesh)),
        )
    }

    private fun parseBinary(file: File): Model {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // Skip 80-byte header
        buffer.position(80)

        val triangleCount = buffer.getInt()
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()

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
                val vertex = Vertex(position = Vector3f(vx, vy, vz), normal = normal)
                val idx = vertices.size
                vertices.add(vertex)
                indices.add(idx)
            }

            // Skip 2-byte attribute byte count
            buffer.getShort()
        }

        val mesh = Mesh(vertices = vertices, indices = indices)
        return Model(
            name = file.nameWithoutExtension,
            meshes = listOf(mesh),
            boundingBox = Model.computeAABB(listOf(mesh)),
        )
    }

    private fun probeAscii(file: File): ModelInfo {
        val text = file.readText(Charsets.US_ASCII)
        val vertexCount = text.split("\n").count { it.trimStart().startsWith("vertex") }
        val triangleCount = text.split("\n").count { it.trimStart().startsWith("facet") }
        return ModelInfo(
            vertexCount = vertexCount,
            triangleCount = triangleCount,
            hasNormals = true,
            hasTexCoords = false,
            hasColors = false,
        )
    }

    private fun probeBinary(file: File): ModelInfo {
        val bytes = file.readBytes()
        if (bytes.size < 84) {
            return ModelInfo(0, 0, false, false, false)
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(80)
        val triangleCount = buffer.getInt()
        return ModelInfo(
            vertexCount = triangleCount * 3,
            triangleCount = triangleCount,
            hasNormals = true,
            hasTexCoords = false,
            hasColors = false,
        )
    }
}
