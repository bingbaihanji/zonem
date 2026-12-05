package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.structure.Bounds3
import com.bingbaihanji.fxgl3d.api.loader.LoadedModel
import com.bingbaihanji.fxgl3d.api.loader.ModelInfo
import com.bingbaihanji.fxgl3d.api.loader.ModelLoadException
import com.bingbaihanji.fxgl3d.api.loader.ModelLoader
import com.bingbaihanji.fxgl3d.loader.internal.MtlParser
import com.bingbaihanji.fxgl3d.loader.internal.ObjParserCore
import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.util.TangentGenerator
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File

private val logger = LoggerFactory.getLogger(ObjLoader::class.java)

/** OBJ 模型加载器：协调 ObjParserCore + MtlParser + TangentGenerator 完成 OBJ 加载 */
class ObjLoader : ModelLoader {

    override fun getExtensions(): List<String> = listOf(".obj")

    override fun load(path: String): LoadedModel {
        val file = File(path)
        if (!file.exists()) throw ModelLoadException("OBJ file not found: $path")

        return try {
            val text = file.readText(Charsets.UTF_8)
            val objDir = file.absoluteFile.parentFile ?: File(".")

            // 1) 解析 OBJ 几何
            val parser = ObjParserCore()
            parser.parse(text)

            // 2) 解析所有引用的 MTL
            val materials = mutableListOf<Material>()
            for (mtlRelPath in parser.mtllibFiles) {
                val mtlFile = File(objDir, mtlRelPath.replace('\\', '/'))
                if (!mtlFile.exists()) {
                    logger.warn("MTL not found: {}", mtlFile.absolutePath)
                    continue
                }
                materials += MtlParser.parse(mtlFile)
            }

            // 3) 为 OBJ 中引用的 usemtl 名字补占位材质（避免索引错位）
            val materialByName = materials.associateBy { it.name }.toMutableMap()
            for (name in parser.referencedMaterialNames) {
                materialByName.getOrPut(name) {
                    logger.warn("usemtl '{}' has no MTL entry, using default", name)
                    Material(name = name)
                }
            }
            val finalMaterials = materialByName.values.toList().ifEmpty {
                listOf(Material(name = "default"))
            }

            // 4) 组装 Mesh
            val meshes = parser.assemble(finalMaterials)

            // 5) 切线生成
            val meshesWithTangents = meshes.map { TangentGenerator.fillTangents(it) }

            LoadedModel.of(
                Model(
                    name = file.nameWithoutExtension,
                    meshes = meshesWithTangents,
                    materials = finalMaterials,
                    boundingBox = Model.computeAABB(meshesWithTangents),
                )
            )
        } catch (e: ModelLoadException) {
            throw e
        } catch (e: Exception) {
            throw ModelLoadException("Failed to load OBJ file: $path", e)
        }
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        if (!file.exists()) throw ModelLoadException("OBJ file not found: $path")

        val lines = file.readLines()
        var vertexCount = 0
        var triangleCount = 0
        var hasNormals = false
        var hasTexCoords = false

        for (line in lines) {
            val t = line.trim()
            when {
                t.startsWith("v ") -> vertexCount++
                t.startsWith("vn ") -> hasNormals = true
                t.startsWith("vt ") -> hasTexCoords = true
                t.startsWith("f ") -> {
                    val n = countWhitespaceTokens(t) - 1
                    if (n >= 3) triangleCount += n - 2
                }
            }
        }
        return ModelInfo(
            vertexCount,
            triangleCount,
            hasNormals,
            hasTexCoords,
            false,
            Bounds3.of(Vector3f(), Vector3f()),
        )
    }

    private fun countWhitespaceTokens(s: String): Int {
        var count = 0
        var inToken = false
        for (c in s) {
            val ws = c == ' ' || c == '\t'
            if (!ws && !inToken) {
                count++; inToken = true
            } else if (ws) inToken = false
        }
        return count
    }
}
