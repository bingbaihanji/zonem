package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Material
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File

/** 完整 MTL 解析器，覆盖 OBJ/MTL 常见关键字及 PBR 扩展 */
object MtlParser {
    private val logger = LoggerFactory.getLogger(MtlParser::class.java)

    fun parse(mtlFile: File): List<Material> {
        val result = mutableListOf<Material>()
        val mtlDir = mtlFile.absoluteFile.parentFile ?: File(".")

        var builder: MaterialBuilder? = null

        fun flush() {
            builder?.let { result.add(it.build()) }
        }

        try {
            mtlFile.bufferedReader(Charsets.UTF_8).useLines { seq ->
                for (raw in seq) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("#")) continue

                    val tokens = MtlTokenizer.split(line)
                    if (tokens.isEmpty()) continue

                    val key = tokens[0].lowercase()
                    val args = tokens.drop(1)

                    when (key) {
                        "newmtl" -> {
                            flush()
                            builder = MaterialBuilder(args.joinToString(" ").ifBlank { "default" })
                        }
                        // 标量颜色
                        "ka" -> builder?.ambientColor = parseVec3(args)
                        "kd" -> builder?.diffuseColor = parseVec3(args)
                        "ks" -> builder?.specularColor = parseVec3(args)
                        "ke" -> builder?.emissiveFactor = parseVec3(args)
                        "ns" -> builder?.shininess = args.getOrNull(0)?.toFloatOrNull() ?: 32f
                        "d" -> builder?.opacity = args.getOrNull(0)?.toFloatOrNull() ?: 1f
                        "tr" -> builder?.opacity = 1f - (args.getOrNull(0)?.toFloatOrNull() ?: 0f)
                        "ni" -> { /* 折射率，记录但不使用 */
                        }

                        "illum" -> builder?.illumModel = args.getOrNull(0)?.toIntOrNull() ?: 2

                        // PBR 扩展（标量）
                        "pr" -> builder?.roughness = args.getOrNull(0)?.toFloatOrNull() ?: 0.5f
                        "pm" -> builder?.metallic = args.getOrNull(0)?.toFloatOrNull() ?: 0.0f
                        "ps" -> { /* sheen，记录但不使用 */
                        }

                        "pc", "pcr" -> { /* clearcoat，记录但不使用 */
                        }

                        "aniso", "anisor" -> { /* 各向异性 */
                        }

                        // 贴图
                        "map_kd" -> builder?.diffuseTexturePath = resolveTex(mtlDir, args)
                        "map_ka" -> { /* 环境光贴图：少用，跳过 */
                        }

                        "map_ks" -> builder?.specularTexturePath = resolveTex(mtlDir, args)
                        "map_ns" -> builder?.shininessTexturePath = resolveTex(mtlDir, args)
                        "map_ke" -> builder?.emissiveTexturePath = resolveTex(mtlDir, args)
                        "map_d" -> builder?.opacityTexturePath = resolveTex(mtlDir, args)
                        "map_bump", "bump", "norm" -> {
                            builder?.normalTexturePath = resolveTex(mtlDir, args)
                            builder?.normalBumpMultiplier = MtlTokenizer.extractBumpMultiplier(args)
                        }

                        "map_kn" -> {
                            if (builder?.normalTexturePath == null) {
                                builder?.normalTexturePath = resolveTex(mtlDir, args)
                            }
                        }

                        "map_pr" -> builder?.roughnessTexturePath = resolveTex(mtlDir, args)
                        "map_pm" -> builder?.metallicTexturePath = resolveTex(mtlDir, args)
                        "map_ao", "map_ambient_occlusion" -> builder?.aoTexturePath = resolveTex(mtlDir, args)
                        "disp" -> builder?.displacementTexturePath = resolveTex(mtlDir, args)
                        "decal", "refl" -> { /* 反射/贴花，记录但不渲染 */
                        }

                        else -> { /* 未知关键字静默忽略 */
                        }
                    }
                }
            }
            flush()
        } catch (e: Exception) {
            logger.warn("Failed to parse MTL '{}': {}", mtlFile.absolutePath, e.message)
        }

        if (result.isEmpty()) {
            logger.warn("MTL '{}' produced no materials", mtlFile.absolutePath)
        }
        return result
    }

    private fun parseVec3(args: List<String>): Vector3f {
        val r = args.getOrNull(0)?.toFloatOrNull() ?: 0f
        val g = args.getOrNull(1)?.toFloatOrNull() ?: r
        val b = args.getOrNull(2)?.toFloatOrNull() ?: r
        return Vector3f(r, g, b)
    }

    private fun resolveTex(baseDir: File, args: List<String>): String? {
        val rel = MtlTokenizer.extractTexturePath(args) ?: return null
        if (rel.isBlank()) return null
        return File(baseDir, rel).absolutePath.replace('\\', '/')
    }

    private class MaterialBuilder(val name: String) {
        var ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f)
        var diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f)
        var specularColor: Vector3f = Vector3f(1f, 1f, 1f)
        var shininess: Float = 32f
        var emissiveFactor: Vector3f = Vector3f(0f, 0f, 0f)
        var opacity: Float = 1f
        var illumModel: Int = 2

        var metallic: Float = 0.0f
        var roughness: Float = 0.5f
        var ao: Float = 1.0f

        var diffuseTexturePath: String? = null
        var specularTexturePath: String? = null
        var shininessTexturePath: String? = null
        var emissiveTexturePath: String? = null
        var opacityTexturePath: String? = null
        var normalTexturePath: String? = null
        var normalBumpMultiplier: Float = 1.0f
        var roughnessTexturePath: String? = null
        var metallicTexturePath: String? = null
        var metallicRoughnessTexturePath: String? = null
        var aoTexturePath: String? = null
        var displacementTexturePath: String? = null

        fun build(): Material = Material(
            name = name,
            diffuseColor = diffuseColor,
            ambientColor = ambientColor,
            specularColor = specularColor,
            shininess = shininess,
            diffuseTexturePath = diffuseTexturePath,
            metallic = metallic,
            roughness = roughness,
            ao = ao,
            metallicRoughnessTexturePath = metallicRoughnessTexturePath,
            normalTexturePath = normalTexturePath,
            aoTexturePath = aoTexturePath,
            emissiveTexturePath = emissiveTexturePath,
            emissiveFactor = emissiveFactor,
            opacity = opacity,
            illumModel = illumModel,
            specularTexturePath = specularTexturePath,
            shininessTexturePath = shininessTexturePath,
            opacityTexturePath = opacityTexturePath,
            roughnessTexturePath = roughnessTexturePath,
            metallicTexturePath = metallicTexturePath,
            displacementTexturePath = displacementTexturePath,
            normalBumpMultiplier = normalBumpMultiplier,
        )
    }
}
