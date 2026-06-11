package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File

private val logger = LoggerFactory.getLogger(ObjLoader::class.java)

/** OBJ 模型加载器：解析 .obj 文件及关联的 .mtl 材质库 */
class ObjLoader : ModelLoader {

    override val extensions: List<String> = listOf(".obj")

    override fun load(path: String): Model {
        val file = File(path)
        val lines = file.readLines()
        val baseDir = file.absoluteFile.parent ?: ""
        val parser = ObjParser(lines)

        // Find MTL file reference
        val mtlLibs = mutableListOf<String>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.lowercase().startsWith("mtllib ")) {
                val mtlFile = trimmed.substringAfter(" ").trim()
                mtlLibs.add(mtlFile)
                logger.debug("Found mtllib={}", mtlFile)
            }
        }
        logger.debug("mtlLibs={} baseDir={}", mtlLibs.size, baseDir)

        // Parse material libraries to find textures
        val materials = mutableListOf<Material>()
        for (mtlFile in mtlLibs) {
            val mtlPath = if (baseDir.isEmpty()) mtlFile else "$baseDir/$mtlFile".replace("\\", "/")
            logger.debug("Loading MTL: {}", mtlPath)
            val mtlMaterials = parseMtl(mtlPath, baseDir)
            logger.debug("MTL parsed: {} materials", mtlMaterials.size)
            materials.addAll(mtlMaterials)
        }
        if (materials.isEmpty()) materials.add(Material())
        logger.debug("Total materials={}", materials.size)

        return parser.toModel(file.nameWithoutExtension, materials)
    }

    private fun parseMtl(mtlPath: String, baseDir: String): List<Material> {
        val materials = mutableListOf<Material>()
        var currentName = "default"
        var diffusePath: String? = null
        var normalPath: String? = null
        var specularPath: String? = null

        fun resolvePath(texFile: String) =
            if (baseDir.isEmpty()) texFile else "$baseDir/$texFile".replace("\\", "/")

        try {
            val lines = File(mtlPath).readLines()
            for (line in lines) {
                val trimmed = line.trim()
                val lower = trimmed.lowercase()
                when {
                    lower.startsWith("newmtl ") -> {
                        if (currentName.isNotEmpty()) {
                            materials.add(Material(
                                name = currentName,
                                diffuseTexturePath = diffusePath,
                                normalTexturePath = normalPath,
                            ))
                        }
                        currentName = trimmed.substringAfter(" ").trim()
                        diffusePath = null; normalPath = null; specularPath = null
                    }

                    lower.startsWith("map_kd ") -> {
                        diffusePath = resolvePath(trimmed.substringAfter(" ").trim().replace("\\", "/"))
                        logger.debug("MTL map_Kd: path={}", diffusePath)
                    }

                    lower.startsWith("map_bump ") || lower.startsWith("bump ") -> {
                        normalPath = resolvePath(trimmed.substringAfter(" ").trim().replace("\\", "/"))
                        logger.debug("MTL map_Bump: path={}", normalPath)
                    }

                    lower.startsWith("map_kn ") -> {
                        if (normalPath == null) {
                            normalPath = resolvePath(trimmed.substringAfter(" ").trim().replace("\\", "/"))
                            logger.debug("MTL map_Kn: path={}", normalPath)
                        }
                    }
                }
            }
            materials.add(Material(
                name = currentName,
                diffuseTexturePath = diffusePath,
                normalTexturePath = normalPath,
            ))
            logger.debug("MTL material: name={} diffuse={} normal={}", currentName, diffusePath, normalPath)
        } catch (e: Exception) {
            logger.warn("Failed to parse MTL: {} - {}", mtlPath, e.message)
        }
        logger.debug("MTL total materials={}", materials.size)
        return materials
    }

    override fun probe(path: String): ModelInfo {
        val lines = File(path).readLines()
        var vertexCount = 0
        var faceCount = 0
        val hasNormals = lines.any { it.trimStart().startsWith("vn ") }
        val hasTexCoords = lines.any { it.trimStart().startsWith("vt ") }
        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("v ") -> vertexCount++
                trimmed.startsWith("f ") -> faceCount++
            }
        }
        return ModelInfo(
            vertexCount = vertexCount,
            triangleCount = faceCount,
            hasNormals = hasNormals,
            hasTexCoords = hasTexCoords,
            hasColors = false,
            boundingBox = AABB(Vector3f(), Vector3f()),
        )
    }
}

internal class ObjParser(private val lines: List<String>) {

    private val positions = mutableListOf<Vector3f>()
    private val normals = mutableListOf<Vector3f>()
    private val texCoords = mutableListOf<FloatArray>()

    // Material group name → list of face triangles
    private val materialGroups = linkedMapOf<String, MutableList<List<FaceVertex>>>()
    private var currentMaterial = ""

    data class FaceVertex(val posIdx: Int, val texIdx: Int?, val normIdx: Int?)

    fun toModel(name: String, materials: List<Material> = listOf(Material())): Model {
        parse()
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }
        logger.debug("matNameToIndex keys: {}", matNameToIndex.keys.take(10))

        val meshes = materialGroups.mapNotNull { (matName, faceGroups) ->
            val matIdx = matNameToIndex[matName] ?: 0
            logger.debug("mesh group={} matIdx={} faces={}", matName, matIdx, faceGroups.size)
            val triangles = faceGroups.flatten()
            if (triangles.isEmpty()) return@mapNotNull null
            buildMesh(triangles, matIdx)
        }

        if (meshes.isEmpty()) return Model(
            name = name,
            meshes = listOf(buildMesh(emptyList(), 0)),
            materials = materials
        )

        return Model(
            name = name,
            meshes = meshes,
            materials = materials,
            boundingBox = Model.computeAABB(meshes),
        )
    }

    private fun parse() {
        for (line in lines) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("v ") -> parsePosition(trimmed)
                trimmed.startsWith("vn ") -> parseNormal(trimmed)
                trimmed.startsWith("vt ") -> parseTexCoord(trimmed)
                trimmed.lowercase().startsWith("usemtl ") -> {
                    currentMaterial = trimmed.substringAfter(" ").trim()
                    materialGroups.getOrPut(currentMaterial) { mutableListOf() }
                }

                trimmed.startsWith("f ") -> parseFace(trimmed)
            }
        }
    }

    private fun parsePosition(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size >= 3) {
            positions.add(
                Vector3f(
                    parts[0].toFloat(),
                    parts[1].toFloat(),
                    parts[2].toFloat(),
                )
            )
        }
    }

    private fun parseNormal(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size >= 3) {
            normals.add(
                Vector3f(
                    parts[0].toFloat(),
                    parts[1].toFloat(),
                    parts[2].toFloat(),
                )
            )
        }
    }

    private fun parseTexCoord(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size >= 2) {
            texCoords.add(floatArrayOf(parts[0].toFloat(), parts[1].toFloat()))
        }
    }

    private fun parseFace(line: String) {
        val parts = line.split("\\s+".toRegex()).drop(1)
        if (parts.size < 3) return

        val vertices = parts.map { parseFaceVertex(it) }

        // Fan triangulation for n-gons
        val triangles = mutableListOf<FaceVertex>()
        for (i in 1 until vertices.size - 1) {
            triangles.add(vertices[0])
            triangles.add(vertices[i])
            triangles.add(vertices[i + 1])
        }
        // Ensure current material group exists
        if (currentMaterial.isEmpty()) currentMaterial = "default"
        materialGroups.getOrPut(currentMaterial) { mutableListOf() }.add(triangles)
    }

    private fun parseFaceVertex(token: String): FaceVertex {
        val parts = token.split("/")
        val posIdx = parts[0].toInt()
        val texIdx = if (parts.size > 1 && parts[1].isNotEmpty()) parts[1].toInt() else null
        val normIdx = if (parts.size > 2 && parts[2].isNotEmpty()) parts[2].toInt() else null
        return FaceVertex(posIdx, texIdx, normIdx)
    }

    private fun buildMesh(faceTriangles: List<FaceVertex>, materialIndex: Int): Mesh {
        val vertexMap = mutableMapOf<Vertex, Int>()
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()

        for (fv in faceTriangles) {
            val position = positions.getIdx(fv.posIdx)
            val normal = fv.normIdx?.let { normals.getIdx(it) } ?: Vector3f(0f, 1f, 0f)
            val texCoord = fv.texIdx?.let { texCoords.getIdx(it) } ?: floatArrayOf(0f, 0f)

            val vertex = Vertex(position = position, normal = normal, texCoords = texCoord)
            val existing = vertexMap[vertex]
            if (existing != null) {
                indices.add(existing)
            } else {
                val newIdx = vertices.size
                vertexMap[vertex] = newIdx
                vertices.add(vertex)
                indices.add(newIdx)
            }
        }

        return Mesh(vertices = vertices, indices = indices, materialIndex = materialIndex)
    }

    private fun List<Vector3f>.getIdx(index: Int): Vector3f {
        return if (index > 0) this[index - 1] else this[this.size + index]
    }

    private fun List<FloatArray>.getIdx(index: Int): FloatArray {
        return if (index > 0) this[index - 1] else this[this.size + index]
    }
}
