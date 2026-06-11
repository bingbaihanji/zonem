package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File
import kotlin.math.max
import kotlin.math.min

private val logger = LoggerFactory.getLogger(ObjLoader::class.java)


/**
 * OBJ 模型加载器。
 *
 * 支持：
 * - 顶点 v
 * - 法线 vn
 * - 纹理坐标 vt
 * - 面 f
 * - 材质库 mtllib
 * - 材质切换 usemtl
 *
 * 说明：
 * OBJ 文件中的面可能是三角形、四边形或多边形，
 * 这里统一采用“扇形三角化”处理。
 */
class ObjLoader : ModelLoader {

    override val extensions: List<String> = listOf(".obj")

    override fun load(path: String): Model {
        val file = File(path)
        if (!file.exists()) {
            throw ModelLoadException("OBJ file not found: $path")
        }

        return try {
            val lines = file.readLines()
            val objDir = file.absoluteFile.parentFile ?: File(".")

            // 1. 解析 OBJ 中引用的材质库
            val mtlFiles = extractMtlFiles(lines)

            // 2. 解析所有材质库
            val materials = mutableListOf<Material>()
            for (mtlFile in mtlFiles) {
                val mtlPath = resolveRelativePath(objDir, mtlFile)
                logger.debug("Loading MTL: {}", mtlPath)
                materials += parseMtl(File(mtlPath))
            }

            if (materials.isEmpty()) {
                // 至少给一个默认材质，避免后续 mesh.materialIndex 无法映射
                materials.add(Material(name = "default"))
            }

            // 3. 解析 OBJ 并构建模型
            val parser = ObjParser(lines)
            parser.toModel(file.nameWithoutExtension, materials)
        } catch (e: Exception) {
            throw ModelLoadException("Failed to load OBJ file: $path", e)
        }
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        if (!file.exists()) {
            throw ModelLoadException("OBJ file not found: $path")
        }

        return try {
            val lines = file.readLines()

            var vertexCount = 0
            var triangleCount = 0
            var hasNormals = false
            var hasTexCoords = false

            // 仅做快速扫描，不构建完整模型
            for (line in lines) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("v ") -> vertexCount++
                    trimmed.startsWith("vn ") -> hasNormals = true
                    trimmed.startsWith("vt ") -> hasTexCoords = true
                    trimmed.startsWith("f ") -> {
                        // 面顶点数量 >= 3，扇形三角化后数量 = n - 2
                        val faceVertexCount = trimmed.split("\\s+".toRegex()).size - 1
                        if (faceVertexCount >= 3) {
                            triangleCount += faceVertexCount - 2
                        }
                    }
                }
            }

            // 这里没有做精确包围盒扫描，因为 probe 的设计目标是轻量
            ModelInfo(
                vertexCount = vertexCount,
                triangleCount = triangleCount,
                hasNormals = hasNormals,
                hasTexCoords = hasTexCoords,
                hasColors = false,
                boundingBox = AABB(Vector3f(), Vector3f()),
            )
        } catch (e: Exception) {
            throw ModelLoadException("Failed to probe OBJ file: $path", e)
        }
    }

    /**
     * 从 OBJ 文本中提取 mtllib 指令引用的材质文件名。
     */
    private fun extractMtlFiles(lines: List<String>): List<String> {
        val mtlFiles = linkedSetOf<String>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            if (trimmed.lowercase().startsWith("mtllib ")) {
                // mtllib 后面可能有多个文件名，这里按空白切分全部收集
                val parts = trimmed.split("\\s+".toRegex()).drop(1)
                for (name in parts) {
                    if (name.isNotBlank()) {
                        mtlFiles.add(name)
                    }
                }
            }
        }

        logger.debug("Found mtllib count={}", mtlFiles.size)
        return mtlFiles.toList()
    }

    /**
     * 解析 MTL 文件，返回材质列表。
     *
     * 约定：
     * - newmtl 定义一个新材质
     * - map_Kd 读取漫反射贴图
     * - map_Bump / bump 读取法线贴图
     */
    private fun parseMtl(mtlFile: File): List<Material> {
        if (!mtlFile.exists()) {
            logger.warn("MTL file not found: {}", mtlFile.absolutePath)
            return emptyList()
        }

        val materials = mutableListOf<Material>()
        val mtlDir = mtlFile.absoluteFile.parentFile ?: File(".")

        var currentName = "default"
        var diffusePath: String? = null
        var normalPath: String? = null

        fun flushCurrentMaterial() {
            // 只有当前材质有意义时才加入，避免重复塞入空对象
            materials.add(
                Material(
                    name = currentName.ifBlank { "default" },
                    diffuseTexturePath = diffusePath,
                    normalTexturePath = normalPath,
                )
            )
        }

        try {
            val lines = mtlFile.readLines()

            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

                val lower = trimmed.lowercase()

                when {
                    lower.startsWith("newmtl ") -> {
                        // 切换到新材质前，先把上一个材质写入列表
                        flushCurrentMaterial()

                        currentName = trimmed.substringAfter(" ").trim()
                        diffusePath = null
                        normalPath = null
                    }

                    lower.startsWith("map_kd ") -> {
                        // 漫反射贴图
                        val tex = extractTexturePath(trimmed)
                        diffusePath = resolveRelativePath(mtlDir, tex)
                        logger.debug("MTL map_Kd: {}", diffusePath)
                    }

                    lower.startsWith("map_bump ") || lower.startsWith("bump ") -> {
                        // 法线贴图
                        val tex = extractTexturePath(trimmed)
                        normalPath = resolveRelativePath(mtlDir, tex)
                        logger.debug("MTL bump: {}", normalPath)
                    }

                    lower.startsWith("map_kn ") -> {
                        // 某些模型会用 map_Kn 表示法线/凹凸贴图
                        if (normalPath == null) {
                            val tex = extractTexturePath(trimmed)
                            normalPath = resolveRelativePath(mtlDir, tex)
                            logger.debug("MTL map_Kn: {}", normalPath)
                        }
                    }
                }
            }

            // 文件结束后，把最后一个材质写入列表
            flushCurrentMaterial()
        } catch (e: Exception) {
            logger.warn("Failed to parse MTL: {} - {}", mtlFile.absolutePath, e.message)
        }

        logger.debug("Parsed MTL materials={}", materials.size)
        return materials
    }

    /**
     * 提取纹理路径。
     *
     * 说明：
     * MTL 的贴图行后面可能带参数，例如：
     * map_Kd -s 1 1 1 texture.png
     * 这里只取最后一个非空 token，作为文件路径。
     */
    private fun extractTexturePath(line: String): String {
        val parts = line.split("\\s+".toRegex()).filter { it.isNotBlank() }
        return parts.lastOrNull().orEmpty().replace("\\", "/")
    }

    /**
     * 将相对路径解析为绝对路径字符串。
     */
    private fun resolveRelativePath(baseDir: File, relativePath: String): String {
        if (relativePath.isBlank()) return relativePath
        val normalized = relativePath.replace("\\", "/")
        return File(baseDir, normalized).absolutePath.replace("\\", "/")
    }
}

/**
 * OBJ 解析器。
 *
 * 解析结果按材质分组，最终构建为多个 Mesh。
 */
internal class ObjParser(private val lines: List<String>) {

    /** 顶点位置列表，OBJ 的 v */
    private val positions = mutableListOf<Vector3f>()

    /** 法线列表，OBJ 的 vn */
    private val normals = mutableListOf<Vector3f>()

    /** 纹理坐标列表，OBJ 的 vt */
    private val texCoords = mutableListOf<FloatArray>()

    /**
     * 材质名 -> 该材质下的三角面列表
     *
     * 每一个面先扇形三角化，再存入这里。
     */
    private val materialGroups = linkedMapOf<String, MutableList<List<FaceVertex>>>()

    /** 当前使用的材质名 */
    private var currentMaterial = "default"

    /**
     * 面顶点。
     * posIdx / texIdx / normIdx 都是 OBJ 索引，允许负数索引。
     */
    data class FaceVertex(
        val posIdx: Int,
        val texIdx: Int?,
        val normIdx: Int?
    )

    /**
     * 解析并构建模型。
     */
    fun toModel(name: String, materials: List<Material> = listOf(Material(name = "default"))): Model {
        parse()

        // 材质名 -> 材质表索引
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }

        val meshes = materialGroups.mapNotNull { (matName, faceGroups) ->
            val triVertices = faceGroups.flatten()
            if (triVertices.isEmpty()) return@mapNotNull null

            val materialIndex = matNameToIndex[matName] ?: 0
            buildMesh(triVertices, materialIndex)
        }

        val finalMeshes = if (meshes.isEmpty()) {
            listOf(buildMesh(emptyList(), 0))
        } else {
            meshes
        }

        return Model(
            name = name,
            meshes = finalMeshes,
            materials = materials,
            boundingBox = Model.computeAABB(finalMeshes),
        )
    }

    /**
     * 主解析过程。
     */
    private fun parse() {
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

            when {
                trimmed.startsWith("v ") -> parsePosition(trimmed)
                trimmed.startsWith("vn ") -> parseNormal(trimmed)
                trimmed.startsWith("vt ") -> parseTexCoord(trimmed)
                trimmed.lowercase().startsWith("usemtl ") -> {
                    currentMaterial = trimmed.substringAfter(" ").trim().ifBlank { "default" }
                    materialGroups.getOrPut(currentMaterial) { mutableListOf() }
                }
                trimmed.startsWith("f ") -> parseFace(trimmed)
            }
        }
    }

    /**
     * 解析顶点位置：v x y z
     */
    private fun parsePosition(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size < 3) return

        positions.add(
            Vector3f(
                parts[0].toFloatOrNull() ?: 0f,
                parts[1].toFloatOrNull() ?: 0f,
                parts[2].toFloatOrNull() ?: 0f,
            )
        )
    }

    /**
     * 解析法线：vn x y z
     */
    private fun parseNormal(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size < 3) return

        normals.add(
            Vector3f(
                parts[0].toFloatOrNull() ?: 0f,
                parts[1].toFloatOrNull() ?: 0f,
                parts[2].toFloatOrNull() ?: 0f,
            )
        )
    }

    /**
     * 解析纹理坐标：vt u v
     */
    private fun parseTexCoord(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size < 2) return

        texCoords.add(
            floatArrayOf(
                parts[0].toFloatOrNull() ?: 0f,
                parts[1].toFloatOrNull() ?: 0f
            )
        )
    }

    /**
     * 解析面：f v1 v2 v3 ...
     *
     * 支持格式：
     * - v
     * - v/vt
     * - v//vn
     * - v/vt/vn
     *
     * 多边形会通过扇形三角化拆分：
     * (0,1,2), (0,2,3), (0,3,4) ...
     */
    private fun parseFace(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size < 3) return

        val vertices = parts.map { parseFaceVertex(it) }

        // 扇形三角化
        val triangles = mutableListOf<FaceVertex>()
        for (i in 1 until vertices.size - 1) {
            triangles.add(vertices[0])
            triangles.add(vertices[i])
            triangles.add(vertices[i + 1])
        }

        materialGroups.getOrPut(currentMaterial.ifBlank { "default" }) { mutableListOf() }
            .add(triangles)
    }

    /**
     * 解析单个面顶点 token。
     *
     * token 可能是：
     * - 1
     * - 1/2
     * - 1//3
     * - 1/2/3
     */
    private fun parseFaceVertex(token: String): FaceVertex {
        val parts = token.split("/")

        val posIdx = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val texIdx = parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.toIntOrNull()
        val normIdx = parts.getOrNull(2)?.takeIf { it.isNotBlank() }?.toIntOrNull()

        return FaceVertex(
            posIdx = posIdx,
            texIdx = texIdx,
            normIdx = normIdx
        )
    }

    /**
     * 根据解析出的三角面构建 Mesh。
     *
     * 为了减少重复顶点，这里使用 Vertex 作为 key 做去重。
     */
    private fun buildMesh(faceVertices: List<FaceVertex>, materialIndex: Int): Mesh {
        val vertexMap = mutableMapOf<Vertex, Int>()
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()

        for (fv in faceVertices) {
            val position = positions.getObjIndex(fv.posIdx)
            val normal = fv.normIdx?.let { normals.getObjIndex(it) } ?: Vector3f(0f, 1f, 0f)
            val texCoord = fv.texIdx?.let { texCoords.getObjIndex(it) } ?: floatArrayOf(0f, 0f)

            val vertex = Vertex(
                position = position,
                normal = normal,
                texCoords = texCoord
            )

            val existingIndex = vertexMap[vertex]
            if (existingIndex != null) {
                indices.add(existingIndex)
            } else {
                val newIndex = vertices.size
                vertices.add(vertex)
                vertexMap[vertex] = newIndex
                indices.add(newIndex)
            }
        }

        return Mesh(
            vertices = vertices,
            indices = indices,
            materialIndex = materialIndex
        )
    }

    /**
     * OBJ 索引转换：
     * - 正数：1-based 索引
     * - 负数：从末尾倒数
     *
     * 例如：
     * - 1 表示第一个元素
     * - -1 表示最后一个元素
     */
    private fun <T> List<T>.getObjIndex(index: Int): T {
        require(this.isNotEmpty()) { "OBJ index access on empty list." }

        val realIndex = if (index > 0) {
            index - 1
        } else {
            this.size + index
        }

        require(realIndex in this.indices) {
            "OBJ index out of bounds: $index, list size=${this.size}"
        }

        return this[realIndex]
    }
}