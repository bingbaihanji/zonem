package com.bingbaihanji.fxgl3d.loader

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

/** PLY 模型加载器：解析 Stanford PLY 格式（ASCII 和二进制），支持顶点/面/点云模式 */
class PlyLoader : ModelLoader {

    override val extensions: List<String> = listOf(".ply")

    override fun load(path: String): Model {
        val file = File(path)
        val header = parseHeader(file)
        return when (header.format) {
            PlyFormat.ASCII -> parseAscii(file, header)
            PlyFormat.BINARY_LE -> parseBinary(file, header, ByteOrder.LITTLE_ENDIAN)
            PlyFormat.BINARY_BE -> parseBinary(file, header, ByteOrder.BIG_ENDIAN)
        }
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        val header = parseHeader(file)
        val vertEl = header.elements.find { it.name == "vertex" }
        val faceEl = header.elements.find { it.name == "face" }
        val vertexCount = vertEl?.count ?: 0
        val faceCount = faceEl?.count ?: 0
        return ModelInfo(
            vertexCount = vertexCount,
            triangleCount = faceCount,
            hasNormals = vertEl?.properties?.any { it.name == "nx" } ?: false,
            hasTexCoords = vertEl?.properties?.any { it.name in listOf("s", "t", "u", "v") } ?: false,
            hasColors = vertEl?.properties?.any { it.name in listOf("red", "green", "blue", "diffuse_red") } ?: false,
        )
    }

    private enum class PlyFormat { ASCII, BINARY_LE, BINARY_BE }

    private data class PlyProperty(
        val name: String,
        val type: String,
        val isList: Boolean = false,
        val listSizeType: String = "",
        val listValueType: String = "",
    )

    private data class PlyElement(val name: String, val count: Int, val properties: List<PlyProperty>)

    private data class PlyHeader(
        val format: PlyFormat,
        val elements: List<PlyElement>,
        val headerEndOffset: Long,
    )

    private fun parseHeader(file: File): PlyHeader {
        RandomAccessFile(file, "r").use { raf ->
            val firstLine = raf.readLine()?.trim { it <= ' ' } ?: throw ModelLoadException("Empty PLY file")
            if (firstLine != "ply") throw ModelLoadException("Not a PLY file: missing 'ply' magic")

            var format: PlyFormat? = null
            val elements = mutableListOf<PlyElement>()
            var currentElement: PlyElement? = null
            var currentProps = mutableListOf<PlyProperty>()

            while (true) {
                // Read line bytes manually to get accurate position tracking
                val lineBytes = mutableListOf<Byte>()
                var b = raf.read()
                if (b == -1) throw ModelLoadException("PLY header incomplete")
                while (b != '\n'.code && b != '\r'.code && b != -1) {
                    lineBytes.add(b.toByte())
                    b = raf.read()
                }
                // Consume optional \r after \n
                if (b == '\r'.code) {
                    raf.read() // skip \n
                }
                val line = String(lineBytes.toByteArray(), Charsets.US_ASCII)
                val trimmed = line.trim()

                when {
                    trimmed.startsWith("comment") || trimmed.startsWith("obj_info") -> continue

                    trimmed.startsWith("format ") -> {
                        val fmtPart = trimmed.removePrefix("format ").trim()
                        format = when {
                            fmtPart.startsWith("ascii") -> PlyFormat.ASCII
                            fmtPart.startsWith("binary_little_endian") -> PlyFormat.BINARY_LE
                            fmtPart.startsWith("binary_big_endian") -> PlyFormat.BINARY_BE
                            else -> throw ModelLoadException("Unsupported PLY format: $fmtPart")
                        }
                    }

                    trimmed.startsWith("element ") -> {
                        if (currentElement != null) {
                            elements.add(currentElement.copy(properties = currentProps.toList()))
                        }
                        val parts = trimmed.split("\\s+".toRegex())
                        if (parts.size >= 3) {
                            currentElement = PlyElement(parts[1], parts[2].toInt(), emptyList())
                            currentProps = mutableListOf()
                        }
                    }

                    trimmed.startsWith("property ") -> {
                        val parts = trimmed.split("\\s+".toRegex())
                        if (parts.size >= 3) {
                            val prop = if (parts[1] == "list") {
                                PlyProperty(
                                    name = parts[4],
                                    type = parts[3],
                                    isList = true,
                                    listSizeType = parts[2],
                                    listValueType = parts[3],
                                )
                            } else {
                                PlyProperty(name = parts.last(), type = parts[1])
                            }
                            currentProps.add(prop)
                        }
                    }

                    trimmed == "end_header" -> {
                        if (currentElement != null) {
                            elements.add(currentElement.copy(properties = currentProps.toList()))
                        }
                        return PlyHeader(
                            format = format ?: throw ModelLoadException("PLY format not specified"),
                            elements = elements,
                            headerEndOffset = raf.filePointer,
                        )
                    }
                }
            }
        }
    }

    private fun parseAscii(file: File, header: PlyHeader): Model {
        val vertEl = header.elements.find { it.name == "vertex" }
        val faceEl = header.elements.find { it.name == "face" }

        val allLines = file.readLines(Charsets.US_ASCII)
        val headerLineCount = allLines.indexOfFirst { it.trim() == "end_header" }
        val dataLines = allLines.drop(headerLineCount + 1)

        val vertices = if (vertEl != null) {
            parseAsciiVertices(dataLines.take(vertEl.count), vertEl)
        } else {
            emptyList()
        }

        val (meshVertices, meshIndices) = if (faceEl != null) {
            val faceDataStart = vertEl?.count ?: 0
            parseAsciiFaces(dataLines.drop(faceDataStart).take(faceEl.count), vertices)
        } else {
            vertices to vertices.indices.toList()
        }

        val renderMode = if (faceEl != null) RenderMode.TRIANGLES else RenderMode.POINTS
        val mesh = Mesh(vertices = meshVertices, indices = meshIndices, renderMode = renderMode)
        return Model(
            name = file.nameWithoutExtension,
            meshes = listOf(mesh),
            boundingBox = Model.computeAABB(listOf(mesh)),
        )
    }

    private fun parseAsciiVertices(lines: List<String>, element: PlyElement): List<Vertex> {
        val xIdx = element.properties.indexOfFirst { it.name == "x" }
        val yIdx = element.properties.indexOfFirst { it.name == "y" }
        val zIdx = element.properties.indexOfFirst { it.name == "z" }
        val nxIdx = element.properties.indexOfFirst { it.name == "nx" }
        val nyIdx = element.properties.indexOfFirst { it.name == "ny" }
        val nzIdx = element.properties.indexOfFirst { it.name == "nz" }

        return lines.map { line ->
            val parts = line.trim().split("\\s+".toRegex())
            val pos = Vector3f(
                parts.getOrElse(xIdx) { "0" }.toFloat(),
                parts.getOrElse(yIdx) { "0" }.toFloat(),
                parts.getOrElse(zIdx) { "0" }.toFloat(),
            )
            val normal = if (nxIdx >= 0 && nyIdx >= 0 && nzIdx >= 0) {
                Vector3f(
                    parts.getOrElse(nxIdx) { "0" }.toFloat(),
                    parts.getOrElse(nyIdx) { "0" }.toFloat(),
                    parts.getOrElse(nzIdx) { "0" }.toFloat(),
                )
            } else {
                Vector3f(0f, 1f, 0f)
            }
            Vertex(position = pos, normal = normal)
        }
    }

    private fun parseAsciiFaces(lines: List<String>, vertices: List<Vertex>): Pair<List<Vertex>, List<Int>> {
        val indices = mutableListOf<Int>()

        for (line in lines) {
            val parts = line.trim().split("\\s+".toRegex())
            val faceSize = parts[0].toInt()
            val faceIndices = parts.drop(1).take(faceSize).map { it.toInt() }

            // Fan triangulation
            for (i in 1 until faceIndices.size - 1) {
                indices.add(faceIndices[0])
                indices.add(faceIndices[i])
                indices.add(faceIndices[i + 1])
            }
        }

        return vertices to indices
    }

    private fun parseBinary(file: File, header: PlyHeader, order: ByteOrder): Model {
        val vertEl = header.elements.find { it.name == "vertex" }
        val faceEl = header.elements.find { it.name == "face" }

        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            val buffer = channel.map(
                FileChannel.MapMode.READ_ONLY,
                header.headerEndOffset,
                file.length() - header.headerEndOffset,
            )
            buffer.order(order)

            val vertices = if (vertEl != null) parseBinaryVertices(buffer, vertEl) else emptyList()
            val (meshVertices, meshIndices) = if (faceEl != null) {
                parseBinaryFaces(buffer, faceEl, vertices)
            } else {
                vertices to vertices.indices.toList()
            }

            val renderMode = if (faceEl != null) RenderMode.TRIANGLES else RenderMode.POINTS
            val mesh = Mesh(vertices = meshVertices, indices = meshIndices, renderMode = renderMode)
            return Model(
                name = file.nameWithoutExtension,
                meshes = listOf(mesh),
                boundingBox = Model.computeAABB(listOf(mesh)),
            )
        }
    }

    private fun parseBinaryVertices(buffer: ByteBuffer, element: PlyElement): List<Vertex> {
        val xIdx = element.properties.indexOfFirst { it.name == "x" }
        val yIdx = element.properties.indexOfFirst { it.name == "y" }
        val zIdx = element.properties.indexOfFirst { it.name == "z" }
        val nxIdx = element.properties.indexOfFirst { it.name == "nx" }
        val nyIdx = element.properties.indexOfFirst { it.name == "ny" }
        val nzIdx = element.properties.indexOfFirst { it.name == "nz" }

        val vertices = mutableListOf<Vertex>()
        for (i in 0 until element.count) {
            val props = mutableMapOf<String, Number>()
            for (prop in element.properties) {
                props[prop.name] = readBinaryProperty(buffer, prop.type)
            }
            val pos = Vector3f(
                (props["x"] ?: 0f).toFloat(),
                (props["y"] ?: 0f).toFloat(),
                (props["z"] ?: 0f).toFloat(),
            )
            val normal = if (nxIdx >= 0 && nyIdx >= 0 && nzIdx >= 0) {
                Vector3f(
                    (props["nx"] ?: 0f).toFloat(),
                    (props["ny"] ?: 0f).toFloat(),
                    (props["nz"] ?: 0f).toFloat(),
                )
            } else {
                Vector3f(0f, 1f, 0f)
            }
            vertices.add(Vertex(position = pos, normal = normal))
        }
        return vertices
    }

    private fun parseBinaryFaces(
        buffer: ByteBuffer,
        element: PlyElement,
        vertices: List<Vertex>,
    ): Pair<List<Vertex>, List<Int>> {
        val listProp = element.properties.find { it.isList }
        val indices = mutableListOf<Int>()

        for (i in 0 until element.count) {
            val faceSize = readBinaryProperty(buffer, listProp?.listSizeType ?: "uchar").toInt()
            val faceIndices = mutableListOf<Int>()
            for (j in 0 until faceSize) {
                faceIndices.add(readBinaryProperty(buffer, listProp?.listValueType ?: "int").toInt())
            }

            // Fan triangulation
            for (j in 1 until faceIndices.size - 1) {
                indices.add(faceIndices[0])
                indices.add(faceIndices[j])
                indices.add(faceIndices[j + 1])
            }
        }

        return vertices to indices
    }

    private fun readBinaryProperty(buffer: ByteBuffer, type: String): Number {
        return when (type) {
            "char", "int8" -> buffer.get().toInt()
            "uchar", "uint8" -> (buffer.get().toInt() and 0xFF)
            "short", "int16" -> buffer.getShort().toInt()
            "ushort", "uint16" -> (buffer.getShort().toInt() and 0xFFFF)
            "int", "int32" -> buffer.getInt()
            "uint", "uint32" -> buffer.getInt()
            "float", "float32" -> buffer.getFloat()
            "double", "float64" -> buffer.getDouble().toFloat()
            else -> throw ModelLoadException("Unknown PLY property type: $type")
        }
    }
}
