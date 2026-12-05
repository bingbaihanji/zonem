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

/** PLY 模型加载器：解析 Stanford PLY 格式（ASCII 和二进制），支持顶点/面/点云模式 */
class PlyLoader : ModelLoader {

    override fun getExtensions(): List<String> = listOf(".ply")

    override fun load(path: String): LoadedModel {
        val file = File(path)
        val header = parseHeader(file)
        val model = when (header.format) {
            PlyFormat.ASCII -> parseAscii(file, header)
            PlyFormat.BINARY_LE -> parseBinary(file, header, ByteOrder.LITTLE_ENDIAN)
            PlyFormat.BINARY_BE -> parseBinary(file, header, ByteOrder.BIG_ENDIAN)
        }
        return LoadedModel.of(model)
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        val header = parseHeader(file)
        val vertEl = header.elements.find { it.name == "vertex" }
        val faceEl = header.elements.find { it.name == "face" }
        val vertexCount = vertEl?.count ?: 0
        val faceCount = faceEl?.count ?: 0
        return ModelInfo(
            vertexCount,
            faceCount,
            vertEl?.properties?.any { it.name == "nx" } ?: false,
            vertEl?.properties?.any { it.name in listOf("s", "t", "u", "v") } ?: false,
            vertEl?.properties?.any { it.name in listOf("red", "green", "blue", "diffuse_red") } ?: false,
            Bounds3.of(Vector3f(), Vector3f()),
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
                        if (parts.size >= 2 && parts[1] == "list") {
                            // "property list <size_type> <value_type> <name>"
                            if (parts.size >= 5) {
                                currentProps.add(
                                    PlyProperty(
                                        name = parts[4],
                                        type = parts[3],
                                        isList = true,
                                        listSizeType = parts[2],
                                        listValueType = parts[3],
                                    )
                                )
                            }
                        } else if (parts.size >= 3) {
                            currentProps.add(PlyProperty(name = parts.last(), type = parts[1]))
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
        val allLines = file.readLines(Charsets.US_ASCII)
        val headerLineCount = allLines.indexOfFirst { it.trim() == "end_header" }
        val dataLines = allLines.drop(headerLineCount + 1)

        // 按 header 中元素的声明顺序遍历：vertex/face 之外的数据段也要正确跳过，
        // 否则多元素 PLY（含 camera、edge 等）会发生数据错位
        var vertices: List<Vertex> = emptyList()
        var indices: List<Int>? = null
        var offset = 0
        for (el in header.elements) {
            val slice = dataLines.drop(offset).take(el.count)
            offset += el.count
            when (el.name) {
                "vertex" -> vertices = parseAsciiVertices(slice, el)
                "face" -> indices = parseAsciiFaces(slice)
                else -> Unit // 按行数跳过
            }
        }

        val hasFaces = indices != null
        val renderMode = if (hasFaces) RenderMode.TRIANGLES else RenderMode.POINTS
        val meshIndices = indices ?: vertices.indices.toList()
        val mesh = Mesh(vertices = vertices, indices = meshIndices, renderMode = renderMode)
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

    private fun parseAsciiFaces(lines: List<String>): List<Int> {
        val indices = mutableListOf<Int>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split("\\s+".toRegex())
            val faceSize = parts[0].toIntOrNull() ?: continue
            if (faceSize < 3) continue
            val faceIndices = parts.drop(1).take(faceSize).mapNotNull { it.toIntOrNull() }
            if (faceIndices.size < 3) continue

            // Fan triangulation
            for (i in 1 until faceIndices.size - 1) {
                indices.add(faceIndices[0])
                indices.add(faceIndices[i])
                indices.add(faceIndices[i + 1])
            }
        }

        return indices
    }

    private fun parseBinary(file: File, header: PlyHeader, order: ByteOrder): Model {
        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            val buffer = channel.map(
                FileChannel.MapMode.READ_ONLY,
                header.headerEndOffset,
                file.length() - header.headerEndOffset,
            )
            buffer.order(order)

            // 按元素声明顺序遍历，未知元素按属性定义逐条跳过
            var vertices: List<Vertex> = emptyList()
            var indices: List<Int>? = null
            for (el in header.elements) {
                when (el.name) {
                    "vertex" -> vertices = parseBinaryVertices(buffer, el)
                    "face" -> indices = parseBinaryFaces(buffer, el)
                    else -> skipBinaryElement(buffer, el)
                }
            }

            val hasFaces = indices != null
            val renderMode = if (hasFaces) RenderMode.TRIANGLES else RenderMode.POINTS
            val meshIndices = indices ?: vertices.indices.toList()
            val mesh = Mesh(vertices = vertices, indices = meshIndices, renderMode = renderMode)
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
                if (prop.isList) {
                    // 顶点元素携带 list 属性很罕见，读出并丢弃以保持对齐
                    val n = readBinaryProperty(buffer, prop.listSizeType).toInt()
                    repeat(n.coerceAtLeast(0)) { readBinaryProperty(buffer, prop.listValueType) }
                } else {
                    props[prop.name] = readBinaryProperty(buffer, prop.type)
                }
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

    private fun parseBinaryFaces(buffer: ByteBuffer, element: PlyElement): List<Int> {
        val indices = mutableListOf<Int>()

        for (i in 0 until element.count) {
            // 按属性声明顺序读取；第一个 list 属性视为顶点索引，标量属性跳过
            var faceIndices: List<Int>? = null
            for (prop in element.properties) {
                if (prop.isList) {
                    val faceSize = readBinaryProperty(buffer, prop.listSizeType).toInt()
                    val list = ArrayList<Int>(faceSize.coerceAtLeast(0))
                    for (j in 0 until faceSize) {
                        list.add(readBinaryProperty(buffer, prop.listValueType).toInt())
                    }
                    if (faceIndices == null) faceIndices = list
                } else {
                    readBinaryProperty(buffer, prop.type)
                }
            }
            val fi = faceIndices ?: continue
            if (fi.size < 3) continue

            // Fan triangulation
            for (j in 1 until fi.size - 1) {
                indices.add(fi[0])
                indices.add(fi[j])
                indices.add(fi[j + 1])
            }
        }

        return indices
    }

    /** 跳过不关心的元素段（如 camera、edge），保持 buffer 读位置与文件布局同步 */
    private fun skipBinaryElement(buffer: ByteBuffer, element: PlyElement) {
        for (i in 0 until element.count) {
            for (prop in element.properties) {
                if (prop.isList) {
                    val n = readBinaryProperty(buffer, prop.listSizeType).toInt()
                    repeat(n.coerceAtLeast(0)) { readBinaryProperty(buffer, prop.listValueType) }
                } else {
                    readBinaryProperty(buffer, prop.type)
                }
            }
        }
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
