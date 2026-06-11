# OBJ 加载器与纹理查看器全面优化设计文档

**日期**：2026-06-11
**作者**：协作设计
**状态**：已定稿，待实现
**目标实现者**：DeepSeek 模型（或任何具备 Kotlin/JavaFX/OpenGL 能力的实现方）

---

## 0. 阅读指南

本文档面向**实现者**，目标是不依赖额外提问就能直接落地代码。结构如下：

| 章节 | 内容 |
|---|---|
| 1 | 背景与目标 |
| 2 | 范围（in/out scope） |
| 3 | 架构总览 |
| 4 | 区块 1：解析层重构 |
| 5 | 区块 2：数据模型 + 切线生成 |
| 6 | 区块 3：渲染层（Shader + Pass）改造 |
| 7 | 区块 4：TextureViewer 重写 |
| 8 | 测试策略 |
| 9 | 实现顺序与里程碑 |
| 10 | 兼容性与回滚 |
| 11 | 关键风险与规避 |
| A | 附录：OBJ/MTL 语法速查 |

**实现约定**：
- Kotlin 代码风格：`official`，JVM target 17
- 任何修改 `data class` 字段都要保持向后兼容（仅追加，不改名）
- 涉及 GL 调用的代码必须在 GL 线程执行（区分纯 CPU vs GL 操作）
- 单元测试用 JUnit 5（`kotlin.test`）
- 中文注释允许，但**类/方法名/标识符必须英文**

---

## 1. 背景与目标

### 1.1 现状问题（按影响严重度排序）

1. **切线缺失** —— `Vertex.tangent` 默认 `(1, 0, 0, 1)`，OBJ 加载器从未根据 UV/法线计算切线 → 任何 normal map 渲染都是错的（TBN 不正交、法线方向偏离）
2. **MTL 关键字覆盖率低** —— `ObjLoader.parseMtl` 只识别 `map_Kd` / `map_Bump` / `bump` / `map_Kn` 四种，常见的 `map_Ks`（高亮/镜面贴图）、`map_d`（不透明度）、`map_Ke`（自发光）、PBR 扩展 `Pr/Pm/map_Pr/map_Pm/map_Ao`、标量 `Kd/Ks/Ke/Ns/d` 全部丢失
3. **解析性能差** —— 每行用 `"\\s+".toRegex()` 切分（每行重新编译正则、产生大量字符串临时对象）；`Vertex` 作 HashMap key 时数组 hashCode 慢
4. **路径解析脆弱** —— `extractTexturePath` 简单取最后一个 token，遇到 MTL 选项参数（`-bm 1.0`、`-clamp on`、`-s 1 1 1`）会把 `1.0` 当文件名
5. **MTL 加载失败无回退** —— 当 OBJ 中 `usemtl Foo` 但 MTL 没有该条目时，`matNameToIndex[matName] ?: 0` 默默映射到第一个材质，画错也不报警
6. **TextureViewer 信息量不足** —— 只能切换看图，无法分辨 R/G/B/A 通道，没有文件/MTL 元信息，大图同步加载卡 UI

### 1.2 目标

- ✅ OBJ + MTL 完整解析常用关键字（含 PBR 扩展）
- ✅ 自动生成切线，让 normal map 渲染正确
- ✅ 解析性能至少提升 3×（大模型从 5s+ 降至 < 1.5s）
- ✅ TextureViewer 支持通道分离、信息面板、棋盘背景、Fit/100% 缩放、异步加载
- ✅ Phong 与 PBR 两种着色路径都正确处理新增贴图
- ✅ 透明度（map_d / d）自动检测并启用 alpha blending
- ✅ 完整单元测试覆盖（MTL 解析、切线生成、Material 字段映射）

### 1.3 非目标（明确不做）

- ❌ OBJ 中 `g` / `o` 分组拆成独立 Mesh（保持现状：按 `usemtl` 合并）
- ❌ MikkTSpace 标准切线算法（用简化均匀算法即可）
- ❌ OBJ 写出器扩展（`ObjWriter` 不动）
- ❌ Displacement / Parallax mapping 渲染（仅记录 `disp` 路径，不渲染）
- ❌ 用 Assimp 替代手写 OBJ 解析

---

## 2. 范围

### 2.1 涉及文件

**新建**：
```
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/MtlParser.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/ObjParserCore.kt   (从 ObjLoader.kt 拆出原 ObjParser，并改名以避免冲突)
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/TangentGenerator.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/MtlTokenizer.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureViewer.kt      (替代旧位置)
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureSlotList.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureCanvas.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureInfoPanel.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureSlot.kt
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/TextureAsyncLoader.kt

src/test/kotlin/com/bingbaihanji/fxgl3d/loader/MtlParserTest.kt
src/test/kotlin/com/bingbaihanji/fxgl3d/loader/TangentGeneratorTest.kt
src/test/resources/models/textured_cube.obj
src/test/resources/models/textured_cube.mtl
src/test/resources/models/pbr_sphere.mtl
```

**修改**：
```
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoader.kt              (大幅简化，转为协调器)
src/main/kotlin/com/bingbaihanji/fxgl3d/model/Material.kt                (新增字段)
src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt             (MeshEntry 新增槽位 + uploadToGPU)
src/main/kotlin/com/bingbaihanji/fxgl3d/scene/ModelImporter.kt           (自动检测透明)
src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt         (绑定新贴图 + 新 uniform)
src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt    (同上)
src/main/resources/shaders/pbr.frag                                       (新 uniform + 采样逻辑)
src/main/resources/shaders/phong_multi_light.frag                         (新 uniform + 采样逻辑)
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/MaterialPanel.kt        (调整 TextureViewer 引用，几乎无改动)
```

**删除**：
```
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/TextureViewer.kt        (移到 texture/ 子目录)
```

### 2.2 兼容矩阵

| 已有功能 | 受影响？ | 备注 |
|---|---|---|
| GLB / glTF 加载 | ❌ 不受影响 | Assimp 自带切线/材质 |
| STL / PLY / PCD | ❌ 不受影响 | 独立 Loader |
| ObjWriter | ❌ 不受影响 | 仅扩展数据模型，未删除字段 |
| ProjectFile (Gson 项目存档) | ⚠ 需测试 | Material 新增字段需要默认值 |
| MaterialPanel | ✅ 接口不变 | `TextureViewer.show(obj)` 静态签名保留 |
| Animation / Skinning | ❌ 不受影响 | Vertex.tangent 默认值即原值 |

---

## 3. 架构总览

### 3.1 分层视图（自上而下）

```
[App.kt]
   ↓
[MainWindow] → [MaterialPanel] → [TextureViewer]  (UI 层)
                                      ↓
                                 [TextureSlotList][TextureCanvas][TextureInfoPanel]
                                      ↓
                                 [TextureAsyncLoader]   (异步 JavaFX Image 解码)

[ModelImporter] → [LoaderRegistry] → [ObjLoader]      (业务层)
                                          ↓
                                    [ObjParserCore] [MtlParser] [TangentGenerator]
                                          ↓
                                    [MtlTokenizer]                (公共工具)

[Renderer] → [PBRPass / GeometryPass]                  (渲染层)
                       ↓
                  [SceneObject / MeshEntry]            (数据 + GPU)
                       ↑
                  [Texture / GPUBuffer]
```

### 3.2 关键数据流

**加载阶段（任意线程，纯 CPU）：**
```
.obj path
  → ObjLoader.load()
    → 读取文本
    → ObjParserCore.parse()  (返回 ParsedGeometry)
    → 收集 mtllib 引用
    → MtlParser.parse(mtl_path) 每个 mtl → List<Material>
    → 索引 Material 按 name
    → ObjParserCore.assemble()  (用 Material 索引构建 Mesh)
    → TangentGenerator.fillTangents(mesh)  (若有 UV+法线)
    → 返回 Model
```

**上传阶段（GL 线程）：**
```
SceneObject.uploadToGPU()
  → 释放旧 GPU 资源
  → 遍历 pendingMeshes
    → 创建 GPUBuffer，上传顶点/索引
    → 按路径加载 9 个纹理（sRGB or linear 由用途决定）
    → 填充 MeshEntry
  → 重建 boundingBoxVAO
```

**渲染阶段（GL 线程，每帧）：**
```
PBRPass.render()
  → 设置全局 uniform（光照、IBL、阴影、雾）
  → 遍历 SceneObject
    → 设置 model matrix
    → 遍历 MeshEntry
      → 绑定 9 个纹理到单元 0/6/7/8/9/10/11/12/13
      → 设置 hasXxx 标志 + 标量 uniform（opacityFactor、shininess、useSpecularWorkflow）
      → 若透明：开启 blend
      → gpuBuf.draw()
      → 若透明：关闭 blend
```

---

## 4. 区块 1：解析层重构

### 4.1 文件结构

```
src/main/kotlin/com/bingbaihanji/fxgl3d/loader/
├── ObjLoader.kt                       (~80 行：仅做协调)
└── internal/
    ├── ObjParserCore.kt               (~250 行：OBJ 几何解析)
    ├── MtlParser.kt                   (~180 行：MTL 解析)
    ├── MtlTokenizer.kt                (~80 行：分词工具)
    └── TangentGenerator.kt            (~100 行：切线计算，见区块 2)
```

### 4.2 `ObjLoader.kt` —— 简化为协调器

```kotlin
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.loader.internal.MtlParser
import com.bingbaihanji.fxgl3d.loader.internal.ObjParserCore
import com.bingbaihanji.fxgl3d.loader.internal.TangentGenerator
import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File

private val logger = LoggerFactory.getLogger(ObjLoader::class.java)

class ObjLoader : ModelLoader {

    override val extensions: List<String> = listOf(".obj")

    override fun load(path: String): Model {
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

            Model(
                name = file.nameWithoutExtension,
                meshes = meshesWithTangents,
                materials = finalMaterials,
                boundingBox = Model.computeAABB(meshesWithTangents),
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
            vertexCount = vertexCount,
            triangleCount = triangleCount,
            hasNormals = hasNormals,
            hasTexCoords = hasTexCoords,
            hasColors = false,
            boundingBox = AABB(Vector3f(), Vector3f()),
        )
    }

    private fun countWhitespaceTokens(s: String): Int {
        var count = 0
        var inToken = false
        for (c in s) {
            val ws = c == ' ' || c == '\t'
            if (!ws && !inToken) { count++; inToken = true }
            else if (ws) inToken = false
        }
        return count
    }
}
```

### 4.3 `MtlTokenizer.kt` —— 分词工具

```kotlin
package com.bingbaihanji.fxgl3d.loader.internal

internal object MtlTokenizer {
    /**
     * 把一行 MTL 切分为 token 列表，已去掉空白。
     * 注意：不处理引号转义，与官方 MTL 规范保持一致。
     */
    fun split(line: String): List<String> {
        val out = ArrayList<String>(8)
        var i = 0
        val n = line.length
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            out.add(line.substring(start, i))
        }
        return out
    }

    /**
     * 从 map_* 行的 token 列表中提取文件路径。
     * 跳过 MTL 选项参数（以 '-' 开头的标志及其值）。
     *
     * 已知 MTL 选项及参数数量：
     *  -blendu on|off     (1 参)
     *  -blendv on|off     (1 参)
     *  -boost x           (1 参)
     *  -mm base gain      (2 参)
     *  -o u v w           (3 参，w 可选)
     *  -s u v w           (3 参，w 可选)
     *  -t u v w           (3 参，w 可选)
     *  -texres x          (1 参)
     *  -clamp on|off      (1 参)
     *  -bm x              (1 参)  -- 凹凸/法线缩放
     *  -imfchan r|g|b|m|l|z (1 参) -- 通道选择
     *  -type cube_top|...  (1 参) -- 反射贴图类型
     *
     * 文件名是最后一个不被吸入选项参数的非空 token。
     * 关键字本身（map_Kd 等）已在调用方剥离，传入的 tokens 不含关键字。
     */
    fun extractTexturePath(tokens: List<String>): String? {
        if (tokens.isEmpty()) return null
        var i = 0
        var lastPath: String? = null
        while (i < tokens.size) {
            val tok = tokens[i]
            if (tok.startsWith("-")) {
                val argc = when (tok.lowercase()) {
                    "-blendu", "-blendv", "-boost", "-texres", "-clamp",
                    "-bm", "-imfchan", "-type" -> 1
                    "-mm" -> 2
                    "-o", "-s", "-t" -> 3
                    else -> 1
                }
                i += 1 + argc
            } else {
                lastPath = tok
                i++
            }
        }
        return lastPath?.replace('\\', '/')
    }

    /** 解析 "-bm 0.8 path.png" 这类，返回 bumpMultiplier；若无返回 1.0f */
    fun extractBumpMultiplier(tokens: List<String>): Float {
        var i = 0
        while (i < tokens.size - 1) {
            if (tokens[i].equals("-bm", ignoreCase = true)) {
                return tokens[i + 1].toFloatOrNull() ?: 1.0f
            }
            i++
        }
        return 1.0f
    }
}
```

### 4.4 `MtlParser.kt` —— 完整 MTL 解析

```kotlin
package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Material
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import java.io.File

internal object MtlParser {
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
                        "d"  -> builder?.opacity = args.getOrNull(0)?.toFloatOrNull() ?: 1f
                        "tr" -> builder?.opacity = 1f - (args.getOrNull(0)?.toFloatOrNull() ?: 0f)
                        "ni" -> { /* 折射率，记录但不使用 */ }
                        "illum" -> builder?.illumModel = args.getOrNull(0)?.toIntOrNull() ?: 2

                        // PBR 扩展（标量）
                        "pr" -> builder?.roughness = args.getOrNull(0)?.toFloatOrNull() ?: 0.5f
                        "pm" -> builder?.metallic = args.getOrNull(0)?.toFloatOrNull() ?: 0.0f
                        "ps" -> { /* sheen，记录但不使用 */ }
                        "pc", "pcr" -> { /* clearcoat，记录但不使用 */ }
                        "aniso", "anisor" -> { /* 各向异性 */ }

                        // 贴图
                        "map_kd" -> builder?.diffuseTexturePath = resolveTex(mtlDir, args)
                        "map_ka" -> { /* 环境光贴图：少用，跳过 */ }
                        "map_ks" -> builder?.specularTexturePath = resolveTex(mtlDir, args)
                        "map_ns" -> builder?.shininessTexturePath = resolveTex(mtlDir, args)
                        "map_ke" -> builder?.emissiveTexturePath = resolveTex(mtlDir, args)
                        "map_d"  -> builder?.opacityTexturePath = resolveTex(mtlDir, args)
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
                        "decal", "refl" -> { /* 反射/贴花，记录但不渲染 */ }

                        else -> { /* 未知关键字静默忽略 */ }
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
```

### 4.5 `ObjParserCore.kt` —— 几何解析（性能优化版）

**关键改动 vs 旧 ObjParser：**
1. 不再用 `Vertex` 作 HashMap key，改用三元组 `(posIdx, normIdx, texIdx)` 编码为 Long：`(posIdx.toLong() shl 42) or (normIdx.toLong() shl 21) or texIdx.toLong()`（21 位每段 = 2M 顶点上限，OBJ 实际罕见超过）
2. 自写 `splitFloats` / `splitFace` 避免正则
3. 用 `FloatArray`/`IntArray` 列表替代 `MutableList<Vector3f>`
4. 暴露 `mtllibFiles` 和 `referencedMaterialNames`，由 ObjLoader 用于占位材质

```kotlin
package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Material
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f

internal class ObjParserCore {

    // ---- 解析结果 ----

    /** 所有引用的 mtllib 文件（按出现顺序，去重） */
    val mtllibFiles: List<String> get() = _mtllibFiles.toList()

    /** 所有 usemtl 出现过的材质名（按出现顺序，去重） */
    val referencedMaterialNames: List<String> get() = _referencedMaterials.toList()

    private val _mtllibFiles = linkedSetOf<String>()
    private val _referencedMaterials = linkedSetOf<String>()

    // 顶点数据
    private val positions = ArrayList<Float>(4096 * 3)
    private val normals = ArrayList<Float>(4096 * 3)
    private val texCoords = ArrayList<Float>(4096 * 2)

    // 材质 -> 该材质下的面顶点引用（按出现顺序）
    private val materialGroups = linkedMapOf<String, FaceGroup>()

    private var currentMaterial = "default"

    private class FaceGroup {
        val posIdx = ArrayList<Int>()
        val texIdx = ArrayList<Int>()  // -1 表示无
        val normIdx = ArrayList<Int>() // -1 表示无
    }

    fun parse(text: String) {
        var p = 0
        val n = text.length
        while (p < n) {
            // 跳过行首空白
            while (p < n && (text[p] == ' ' || text[p] == '\t' || text[p] == '\r')) p++
            if (p >= n) break

            // 找到行尾
            var lineEnd = p
            while (lineEnd < n && text[lineEnd] != '\n') lineEnd++
            val line = text.substring(p, lineEnd).trimEnd('\r')
            p = lineEnd + 1

            if (line.isEmpty() || line[0] == '#') continue
            handleLine(line)
        }
        ensureGroupExists(currentMaterial)
    }

    private fun handleLine(line: String) {
        when {
            line.startsWith("v ")  -> parseVec3Into(line, 2, positions)
            line.startsWith("vn ") -> parseVec3Into(line, 3, normals)
            line.startsWith("vt ") -> parseVec2Into(line, 3, texCoords)
            line.startsWith("f ")  -> parseFace(line)
            line.startsWith("usemtl ") -> {
                currentMaterial = line.substring(7).trim().ifBlank { "default" }
                _referencedMaterials.add(currentMaterial)
                ensureGroupExists(currentMaterial)
            }
            line.length >= 7 && line.regionMatches(0, "mtllib ", 0, 7, true) -> {
                line.substring(7).trim().split(' ', '\t').forEach {
                    if (it.isNotBlank()) _mtllibFiles.add(it)
                }
            }
            line.startsWith("g ") || line.startsWith("o ") -> {
                /* 分组名记录可选；本期不消费 */
            }
            // s 平滑组、l 线、p 点 等暂不处理
        }
    }

    private fun parseVec3Into(line: String, offset: Int, sink: ArrayList<Float>) {
        var i = offset
        val n = line.length
        var count = 0
        while (i < n && count < 3) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val v = line.substring(start, i).toFloatOrNull() ?: 0f
            sink.add(v); count++
        }
        // 不足 3 的补 0
        while (count < 3) { sink.add(0f); count++ }
    }

    private fun parseVec2Into(line: String, offset: Int, sink: ArrayList<Float>) {
        var i = offset
        val n = line.length
        var count = 0
        while (i < n && count < 2) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val v = line.substring(start, i).toFloatOrNull() ?: 0f
            sink.add(v); count++
        }
        while (count < 2) { sink.add(0f); count++ }
    }

    /** "f 1/2/3 4/5/6 7/8/9 ..." 扇形三角化 */
    private fun parseFace(line: String) {
        val group = materialGroups.getOrPut(currentMaterial) { FaceGroup() }

        // 一次性收集本面的所有顶点
        val pIdxs = IntArray(16); val tIdxs = IntArray(16); val nIdxs = IntArray(16)
        var vCount = 0

        var i = 2
        val n = line.length
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            val start = i
            while (i < n && line[i] != ' ' && line[i] != '\t') i++
            val tok = line.substring(start, i)
            val (pi, ti, ni) = parseFaceToken(tok)
            if (vCount >= pIdxs.size) return  // 异常面，超过 16 顶点，直接放弃
            pIdxs[vCount] = pi; tIdxs[vCount] = ti; nIdxs[vCount] = ni
            vCount++
        }

        if (vCount < 3) return

        // 扇形三角化
        for (k in 1 until vCount - 1) {
            group.posIdx.add(pIdxs[0]); group.texIdx.add(tIdxs[0]); group.normIdx.add(nIdxs[0])
            group.posIdx.add(pIdxs[k]); group.texIdx.add(tIdxs[k]); group.normIdx.add(nIdxs[k])
            group.posIdx.add(pIdxs[k+1]); group.texIdx.add(tIdxs[k+1]); group.normIdx.add(nIdxs[k+1])
        }
    }

    private fun parseFaceToken(tok: String): Triple<Int, Int, Int> {
        val s1 = tok.indexOf('/')
        if (s1 < 0) return Triple(resolvePos(tok.toInt()), -1, -1)

        val s2 = tok.indexOf('/', s1 + 1)
        val pi = resolvePos(tok.substring(0, s1).toInt())
        if (s2 < 0) {
            val t = tok.substring(s1 + 1)
            val ti = if (t.isEmpty()) -1 else resolveTex(t.toInt())
            return Triple(pi, ti, -1)
        }
        val tPart = tok.substring(s1 + 1, s2)
        val nPart = tok.substring(s2 + 1)
        val ti = if (tPart.isEmpty()) -1 else resolveTex(tPart.toInt())
        val ni = if (nPart.isEmpty()) -1 else resolveNorm(nPart.toInt())
        return Triple(pi, ti, ni)
    }

    private fun resolvePos(idx: Int): Int =
        if (idx > 0) idx - 1 else positions.size / 3 + idx

    private fun resolveTex(idx: Int): Int =
        if (idx > 0) idx - 1 else texCoords.size / 2 + idx

    private fun resolveNorm(idx: Int): Int =
        if (idx > 0) idx - 1 else normals.size / 3 + idx

    private fun ensureGroupExists(name: String) {
        materialGroups.getOrPut(name) { FaceGroup() }
    }

    /**
     * 用给定材质列表组装 Mesh。
     * 每个 materialGroups 项 → 一个 Mesh，去重共享顶点。
     */
    fun assemble(materials: List<Material>): List<Mesh> {
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }
        val result = mutableListOf<Mesh>()

        for ((matName, group) in materialGroups) {
            if (group.posIdx.isEmpty()) continue
            val materialIndex = matNameToIndex[matName] ?: 0

            // 用 Long 编码的 (pos, tex, norm) 三元组去重
            // 21 位每段 → 2,097,152 上限，对 OBJ 已足够
            val keyToVertexIndex = HashMap<Long, Int>(group.posIdx.size / 2 + 1)
            val outVerts = ArrayList<Vertex>(group.posIdx.size / 2)
            val outIdx = ArrayList<Int>(group.posIdx.size)

            for (i in group.posIdx.indices) {
                val pi = group.posIdx[i]
                val ti = group.texIdx[i]
                val ni = group.normIdx[i]
                val key = encodeKey(pi, ti, ni)
                val existing = keyToVertexIndex[key]
                if (existing != null) {
                    outIdx.add(existing)
                } else {
                    val newIndex = outVerts.size
                    outVerts.add(makeVertex(pi, ti, ni))
                    keyToVertexIndex[key] = newIndex
                    outIdx.add(newIndex)
                }
            }

            result.add(Mesh(vertices = outVerts, indices = outIdx, materialIndex = materialIndex))
        }
        return result
    }

    private fun encodeKey(pi: Int, ti: Int, ni: Int): Long {
        // 用 22 位段（0..4194303 上限，含 -1 表示）
        val p = (pi + 1).toLong() and 0x3FFFFF
        val t = (ti + 1).toLong() and 0x3FFFFF
        val nm = (ni + 1).toLong() and 0x3FFFFF
        return (p shl 44) or (t shl 22) or nm
    }

    private fun makeVertex(pi: Int, ti: Int, ni: Int): Vertex {
        val pos = if (pi in 0 until positions.size / 3) {
            Vector3f(positions[pi * 3], positions[pi * 3 + 1], positions[pi * 3 + 2])
        } else Vector3f()
        val norm = if (ni >= 0 && ni < normals.size / 3) {
            Vector3f(normals[ni * 3], normals[ni * 3 + 1], normals[ni * 3 + 2])
        } else Vector3f(0f, 1f, 0f)
        val uv = if (ti >= 0 && ti < texCoords.size / 2) {
            floatArrayOf(texCoords[ti * 2], texCoords[ti * 2 + 1])
        } else floatArrayOf(0f, 0f)
        return Vertex(position = pos, normal = norm, texCoords = uv)
    }
}
```

---

## 5. 区块 2：数据模型 + 切线生成

### 5.1 `Material.kt` 完整新版本

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

/** 材质数据，包含颜色、纹理和 PBR 参数 */
data class Material(
    val name: String = "default",

    // ---- 经典 Phong 颜色参数 ----
    val diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f),
    val ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f),
    val specularColor: Vector3f = Vector3f(1f, 1f, 1f),
    val shininess: Float = 32f,

    // ---- 透明度 ----
    val opacity: Float = 1.0f,                            // MTL: d
    val illumModel: Int = 2,                              // MTL: illum

    // ---- PBR 标量 ----
    var metallic: Float = 0.0f,
    var roughness: Float = 0.5f,
    var ao: Float = 1.0f,

    // ---- 贴图路径（经典） ----
    val diffuseTexturePath: String? = null,               // map_Kd
    val specularTexturePath: String? = null,              // map_Ks  ← 新
    val shininessTexturePath: String? = null,             // map_Ns  ← 新
    val emissiveTexturePath: String? = null,              // map_Ke
    val opacityTexturePath: String? = null,               // map_d   ← 新
    val normalTexturePath: String? = null,                // map_Bump / bump / norm / map_Kn
    val normalBumpMultiplier: Float = 1.0f,               // -bm     ← 新

    // ---- 贴图路径（PBR） ----
    val metallicRoughnessTexturePath: String? = null,     // glTF 风格打包贴图
    val roughnessTexturePath: String? = null,             // map_Pr  ← 新
    val metallicTexturePath: String? = null,              // map_Pm  ← 新
    val aoTexturePath: String? = null,                    // map_Ao
    val displacementTexturePath: String? = null,          // disp    ← 新（仅记录）

    val emissiveFactor: Vector3f = Vector3f(1f, 1f, 1f),
)
```

### 5.2 `TangentGenerator.kt`

**算法说明：**
- 输入：`Mesh`（含 vertices + indices）
- 输出：新 `Mesh`，每个顶点 `tangent = (Tx, Ty, Tz, handedness)`
- 跳过条件：mesh 无 UV、无法线，或非三角形渲染模式
- 算法：经典 Lengyel 简化版（详见 *Computing Tangent Space Basis Vectors for an Arbitrary Mesh*）

```kotlin
package com.bingbaihanji.fxgl3d.loader.internal

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.sign

internal object TangentGenerator {

    /**
     * 为 mesh 生成切线，返回新 Mesh（vertex.tangent 被填充）。
     * 仅处理三角形 mesh 且需要有 UV 与法线。
     */
    fun fillTangents(mesh: Mesh): Mesh {
        if (mesh.renderMode != RenderMode.TRIANGLES) return mesh
        if (mesh.vertices.isEmpty() || mesh.indices.size < 3) return mesh
        if (!mesh.hasTexCoords) return mesh

        val n = mesh.vertices.size
        val tanAccum = FloatArray(n * 3)
        val bitAccum = FloatArray(n * 3)

        val idx = mesh.indices
        var k = 0
        while (k + 2 < idx.size) {
            val i0 = idx[k]; val i1 = idx[k + 1]; val i2 = idx[k + 2]
            k += 3

            val v0 = mesh.vertices[i0]
            val v1 = mesh.vertices[i1]
            val v2 = mesh.vertices[i2]

            val x1 = v1.position.x - v0.position.x
            val x2 = v2.position.x - v0.position.x
            val y1 = v1.position.y - v0.position.y
            val y2 = v2.position.y - v0.position.y
            val z1 = v1.position.z - v0.position.z
            val z2 = v2.position.z - v0.position.z

            val s1 = v1.texCoords[0] - v0.texCoords[0]
            val s2 = v2.texCoords[0] - v0.texCoords[0]
            val t1 = v1.texCoords[1] - v0.texCoords[1]
            val t2 = v2.texCoords[1] - v0.texCoords[1]

            val denom = s1 * t2 - s2 * t1
            val r = if (abs(denom) > 1e-8f) 1.0f / denom else 0f

            val tx = (t2 * x1 - t1 * x2) * r
            val ty = (t2 * y1 - t1 * y2) * r
            val tz = (t2 * z1 - t1 * z2) * r
            val bx = (s1 * x2 - s2 * x1) * r
            val by = (s1 * y2 - s2 * y1) * r
            val bz = (s1 * z2 - s2 * z1) * r

            for (ii in intArrayOf(i0, i1, i2)) {
                tanAccum[ii * 3]     += tx
                tanAccum[ii * 3 + 1] += ty
                tanAccum[ii * 3 + 2] += tz
                bitAccum[ii * 3]     += bx
                bitAccum[ii * 3 + 1] += by
                bitAccum[ii * 3 + 2] += bz
            }
        }

        val newVerts = ArrayList<Vertex>(n)
        val tmpT = Vector3f()
        val tmpB = Vector3f()
        val tmpC = Vector3f()
        for (i in 0 until n) {
            val v = mesh.vertices[i]
            val N = v.normal
            tmpT.set(tanAccum[i * 3], tanAccum[i * 3 + 1], tanAccum[i * 3 + 2])
            tmpB.set(bitAccum[i * 3], bitAccum[i * 3 + 1], bitAccum[i * 3 + 2])

            // Gram-Schmidt：T - (N·T)·N
            val nt = N.x * tmpT.x + N.y * tmpT.y + N.z * tmpT.z
            tmpT.x -= N.x * nt; tmpT.y -= N.y * nt; tmpT.z -= N.z * nt
            val tlen = tmpT.length()
            if (tlen > 1e-8f) tmpT.div(tlen) else tmpT.set(1f, 0f, 0f)

            // 手性 = sign(dot(cross(N, T), B))
            N.cross(tmpT, tmpC)
            val handedness = sign(tmpC.dot(tmpB)).let { if (it == 0f) 1f else it }

            newVerts.add(
                v.copy(
                    tangent = floatArrayOf(tmpT.x, tmpT.y, tmpT.z, handedness)
                )
            )
        }
        return mesh.copy(vertices = newVerts)
    }
}
```

### 5.3 `SceneObject.kt` / `MeshEntry` 改造

**新增 4 个纹理槽 + 路径 + 材质快照字段：**

```kotlin
class MeshEntry(
    val buffer: GPUBuffer,
    // 已有
    var diffuseTexture: Texture? = null,
    var normalTexture: Texture? = null,
    var metallicRoughnessTexture: Texture? = null,
    var aoTexture: Texture? = null,
    var emissiveTexture: Texture? = null,
    // 新增贴图
    var specularTexture: Texture? = null,
    var opacityTexture: Texture? = null,
    var roughnessTexture: Texture? = null,
    var metallicTexture: Texture? = null,
    // 路径
    var diffuseTexPath: String? = null,
    var normalTexPath: String? = null,
    var metallicRoughnessTexPath: String? = null,
    var aoTexPath: String? = null,
    var emissiveTexPath: String? = null,
    var specularTexPath: String? = null,
    var opacityTexPath: String? = null,
    var roughnessTexPath: String? = null,
    var metallicTexPath: String? = null,
    // 材质快照（用于 shader uniform / TextureViewer 信息面板）
    var materialName: String? = null,
    var opacity: Float = 1.0f,
    var shininess: Float = 32.0f,
    var normalBumpMultiplier: Float = 1.0f,
    var hasSpecularSourceMaterial: Boolean = false,  // 标记是否来自经典 Phong 工作流
)
```

**`PendingMesh` 同步新增字段，`prepareGPUData()` 从 material 复制：**

```kotlin
data class PendingMesh(
    val vertData: java.nio.FloatBuffer,
    val idxData: java.nio.IntBuffer,
    val renderMode: Int,
    val vertexCount: Int,
    val indexCount: Int,
    // 路径
    val texturePath: String?,
    val normalTexturePath: String?,
    val metallicRoughnessTexturePath: String?,
    val aoTexturePath: String?,
    val emissiveTexturePath: String?,
    val specularTexturePath: String?,
    val opacityTexturePath: String?,
    val roughnessTexturePath: String?,
    val metallicTexturePath: String?,
    // 材质标量快照
    val materialName: String?,
    val opacity: Float,
    val shininess: Float,
    val normalBumpMultiplier: Float,
    val hasSpecularSourceMaterial: Boolean,
)
```

**`prepareGPUData()` 修改：**

```kotlin
fun prepareGPUData() {
    pendingMeshes.clear()
    for (mesh in model.meshes) {
        if (mesh.vertices.isEmpty()) continue
        val vertexSize = 3 + 3 + 2 + 4 + 4
        val vertData = BufferUtils.createFloatBuffer(mesh.vertices.size * vertexSize)
        for (v in mesh.vertices) {
            vertData.put(v.position.x).put(v.position.y).put(v.position.z)
            vertData.put(v.normal.x).put(v.normal.y).put(v.normal.z)
            vertData.put(v.texCoords[0]).put(v.texCoords[1])
            val c = v.color ?: floatArrayOf(1f, 1f, 1f, 1f)
            vertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
            vertData.put(v.tangent[0]).put(v.tangent[1]).put(v.tangent[2]).put(v.tangent[3])
        }
        vertData.flip()

        val idxData = BufferUtils.createIntBuffer(mesh.indices.size)
        mesh.indices.forEach { idxData.put(it) }
        idxData.flip()

        val renderMode = when (mesh.renderMode) {
            RenderMode.POINTS -> GL_POINTS
            RenderMode.LINES -> GL_LINES
            else -> GL_TRIANGLES
        }

        val mat = if (mesh.materialIndex in model.materials.indices)
            model.materials[mesh.materialIndex] else null

        val hasSpecWorkflow = mat != null &&
            mat.specularTexturePath != null &&
            mat.roughnessTexturePath == null &&
            mat.metallicTexturePath == null &&
            mat.metallicRoughnessTexturePath == null

        pendingMeshes.add(PendingMesh(
            vertData, idxData, renderMode, mesh.vertices.size, mesh.indices.size,
            texturePath = mat?.diffuseTexturePath,
            normalTexturePath = mat?.normalTexturePath,
            metallicRoughnessTexturePath = mat?.metallicRoughnessTexturePath,
            aoTexturePath = mat?.aoTexturePath,
            emissiveTexturePath = mat?.emissiveTexturePath,
            specularTexturePath = mat?.specularTexturePath,
            opacityTexturePath = mat?.opacityTexturePath,
            roughnessTexturePath = mat?.roughnessTexturePath,
            metallicTexturePath = mat?.metallicTexturePath,
            materialName = mat?.name,
            opacity = mat?.opacity ?: 1.0f,
            shininess = mat?.shininess ?: 32.0f,
            normalBumpMultiplier = mat?.normalBumpMultiplier ?: 1.0f,
            hasSpecularSourceMaterial = hasSpecWorkflow,
        ))
    }
    needsGpuUpload = true
}
```

**`uploadToGPU()` 修改 —— 新增 4 个纹理的加载：**

```kotlin
fun uploadToGPU() {
    if (!needsGpuUpload) return
    meshEntries.forEach { e ->
        e.buffer.dispose()
        e.diffuseTexture?.dispose(); e.normalTexture?.dispose()
        e.metallicRoughnessTexture?.dispose(); e.aoTexture?.dispose(); e.emissiveTexture?.dispose()
        e.specularTexture?.dispose(); e.opacityTexture?.dispose()
        e.roughnessTexture?.dispose(); e.metallicTexture?.dispose()
    }
    meshEntries.clear()

    for (pm in pendingMeshes) {
        val buf = GPUBuffer(pm.vertexCount, pm.indexCount, pm.renderMode)
        val layout = VertexLayout().withStride(16)
            .addAttribute(0, 3).addAttribute(1, 3).addAttribute(2, 2)
            .addAttribute(3, 4).addAttribute(4, 4)
        buf.uploadVertexData(pm.vertData, layout)
        buf.uploadIndexData(pm.idxData)

        fun loadTex(path: String?): Texture? = if (!path.isNullOrBlank()) {
            try { Texture.loadFromFile(path) } catch (e: Exception) {
                logger.warn("Failed to load texture (sRGB): {} - {}", path, e.message); null
            }
        } else null

        fun loadLin(path: String?): Texture? = if (!path.isNullOrBlank()) {
            try { Texture.loadFromFileLinear(path) } catch (e: Exception) {
                logger.warn("Failed to load texture (linear): {} - {}", path, e.message); null
            }
        } else null

        val diffTex = loadTex(pm.texturePath)
        val normTex = loadLin(pm.normalTexturePath)
        val mrTex = loadLin(pm.metallicRoughnessTexturePath)
        val aoTex = loadLin(pm.aoTexturePath)
        val emisTex = loadTex(pm.emissiveTexturePath)
        val specTex = loadTex(pm.specularTexturePath)        // 镜面颜色 → sRGB
        val opacTex = loadLin(pm.opacityTexturePath)         // 灰度 → linear
        val rouTex  = loadLin(pm.roughnessTexturePath)
        val metTex  = loadLin(pm.metallicTexturePath)

        meshEntries.add(MeshEntry(
            buffer = buf,
            diffuseTexture = diffTex, normalTexture = normTex,
            metallicRoughnessTexture = mrTex, aoTexture = aoTex, emissiveTexture = emisTex,
            specularTexture = specTex, opacityTexture = opacTex,
            roughnessTexture = rouTex, metallicTexture = metTex,
            diffuseTexPath = if (diffTex != null) pm.texturePath else null,
            normalTexPath = if (normTex != null) pm.normalTexturePath else null,
            metallicRoughnessTexPath = if (mrTex != null) pm.metallicRoughnessTexturePath else null,
            aoTexPath = if (aoTex != null) pm.aoTexturePath else null,
            emissiveTexPath = if (emisTex != null) pm.emissiveTexturePath else null,
            specularTexPath = if (specTex != null) pm.specularTexturePath else null,
            opacityTexPath = if (opacTex != null) pm.opacityTexturePath else null,
            roughnessTexPath = if (rouTex != null) pm.roughnessTexturePath else null,
            metallicTexPath = if (metTex != null) pm.metallicTexturePath else null,
            materialName = pm.materialName,
            opacity = pm.opacity,
            shininess = pm.shininess,
            normalBumpMultiplier = pm.normalBumpMultiplier,
            hasSpecularSourceMaterial = pm.hasSpecularSourceMaterial,
        ))
    }
    pendingMeshes.clear()
    buildBoundingBoxVAO()
    needsGpuUpload = false
}
```

**`dispose()` 同步：**
```kotlin
override fun dispose() {
    meshEntries.forEach { e ->
        e.buffer.dispose()
        e.diffuseTexture?.dispose(); e.normalTexture?.dispose()
        e.metallicRoughnessTexture?.dispose(); e.aoTexture?.dispose(); e.emissiveTexture?.dispose()
        e.specularTexture?.dispose(); e.opacityTexture?.dispose()
        e.roughnessTexture?.dispose(); e.metallicTexture?.dispose()
    }
    meshEntries.clear()
    if (boundingBoxVao != 0) glDeleteVertexArrays(boundingBoxVao)
}
```

### 5.4 `ModelImporter.kt` 自动透明检测

在 `import()` 末尾、`return ModelImportResult` 之前插入：

```kotlin
val hasTransparency = model.materials.any { m ->
    m.opacity < 0.999f || m.opacityTexturePath != null
}
obj.isTransparent = hasTransparency
```

---

## 6. 区块 3：渲染层（Shader + Pass）改造

### 6.1 纹理单元映射

| 单元 | 用途 | 备注 |
|---|---|---|
| 0  | diffuse / albedo | 已有 |
| 1  | (skybox) | 保留 |
| 2  | shadow map array | 已有 |
| 3  | irradiance cubemap | 已有 |
| 4  | prefilter cubemap | 已有 |
| 5  | BRDF LUT | 已有 |
| 6  | normal | 已有 |
| 7  | metallicRoughness | 已有 |
| 8  | AO | 已有 |
| 9  | emissive | 已有 |
| **10** | **specular**（map_Ks） | 新 |
| **11** | **opacity**（map_d） | 新 |
| **12** | **roughness**（map_Pr） | 新 |
| **13** | **metallic**（map_Pm） | 新 |

### 6.2 `pbr.frag` 完整改动

**新增 uniform 块（追加到 PBR textures 段之后）：**

```glsl
uniform sampler2D specularMap;      uniform int hasSpecularMap;
uniform sampler2D opacityMap;       uniform int hasOpacityMap;
uniform sampler2D roughnessMap;     uniform int hasRoughnessMap;
uniform sampler2D metallicMap;      uniform int hasMetallicMap;

uniform float opacityFactor;        // MTL d，默认 1.0
uniform float shininess;            // MTL Ns（仅供回退用），默认 32.0
uniform int useSpecularWorkflow;    // 1 = 启用 map_Ks → PBR 近似
uniform float normalScale;          // MTL -bm，默认 1.0
```

**修改 main() 中 normal 采样段（已存在 hasNormalMap 分支）：**
```glsl
if (hasNormalMap != 0) {
    vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
    sampledN.xy *= normalScale;            // 新：bump 缩放
    N = normalize(mat3(tbnT, tbnB, tbnN) * sampledN);
} else {
    N = normalize(Normal);
}
```

**替换原本的 metallic/roughness 采样段（在 "// ---- MetallicRoughness ----" 之后）：**

```glsl
// 优先级：独立 map_Pr/map_Pm > 打包 metallicRoughnessMap > 标量
float mat_metallic;
float mat_roughness;

if (hasRoughnessMap != 0 && useMaterialOverride == 0) {
    mat_roughness = clamp(texture(roughnessMap, TexCoord).r, 0.001, 1.0);
} else if (hasMetallicRoughnessMap != 0 && useMaterialOverride == 0) {
    mat_roughness = clamp(texture(metallicRoughnessMap, TexCoord).g, 0.001, 1.0);
} else {
    mat_roughness = roughness;
}

if (hasMetallicMap != 0 && useMaterialOverride == 0) {
    mat_metallic = clamp(texture(metallicMap, TexCoord).r, 0.0, 1.0);
} else if (hasMetallicRoughnessMap != 0 && useMaterialOverride == 0) {
    mat_metallic = clamp(texture(metallicRoughnessMap, TexCoord).b, 0.0, 1.0);
} else {
    mat_metallic = metallic;
}

// OBJ Phong→PBR 近似：当材质带 map_Ks 且无 PBR 贴图时
vec3 specTint = vec3(1.0);
if (hasSpecularMap != 0 && useSpecularWorkflow == 1) {
    specTint = texture(specularMap, TexCoord).rgb;
    float specStrength = max(max(specTint.r, specTint.g), specTint.b);
    // 用 Ns 估算粗糙度的另一种方式：roughness ≈ sqrt(2 / (Ns + 2))
    float roughFromNs = sqrt(2.0 / (max(shininess, 1.0) + 2.0));
    mat_roughness = clamp(min(roughFromNs, 1.0 - specStrength * 0.75), 0.05, 1.0);
}
```

**修改 F0 计算（紧随其后）：**
```glsl
vec3 F0 = mix(vec3(0.04), albedo, mat_metallic);
if (hasSpecularMap != 0 && useSpecularWorkflow == 1) {
    F0 = mix(F0, specTint, 0.5);   // 部分混合，避免过亮
}
```

**修改最后的 FragColor 输出（替换原 `FragColor = vec4(color, 1.0);`）：**

```glsl
float alpha = 1.0;
if (hasOpacityMap != 0) alpha = texture(opacityMap, TexCoord).r;
alpha *= opacityFactor;

// 漫反射纹理的 alpha 通道也参与
if (useTexture == 1) {
    alpha *= texture(diffuseTexture, TexCoord).a;
}

FragColor = vec4(color, alpha);
```

### 6.3 `phong_multi_light.frag` 完整改动

**新增 uniform：**
```glsl
uniform sampler2D specularMap;   uniform int hasSpecularMap;
uniform sampler2D opacityMap;    uniform int hasOpacityMap;
uniform float opacityFactor;
uniform float shininessFactor;   // 替代硬编码的 64.0
uniform vec3 specularColor;      // MTL Ks
uniform float normalScale;
```

**修改 normal 段（同 pbr.frag）：**
```glsl
if (hasNormalMap != 0) {
    vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
    sampledN.xy *= normalScale;
    N = normalize(mat3(tbnT, tbnB, tbnN) * sampledN);
} else {
    N = normalize(Normal);
}
```

**替换 specular 计算（在两处光照循环里，原 `vec3 specular = vec3(0.5) * spec;`）：**
```glsl
vec3 specTint = specularColor;
if (hasSpecularMap != 0) specTint *= texture(specularMap, TexCoord).rgb;
float spec = pow(max(dot(N, H), 0.0), max(shininessFactor, 1.0));
vec3 specular = specTint * spec;
```

**修改最终 alpha 输出：**
```glsl
float fragAlpha = alpha;
if (hasOpacityMap != 0) fragAlpha *= texture(opacityMap, TexCoord).r;
fragAlpha *= opacityFactor;
FragColor = vec4(color, fragAlpha);
```

### 6.4 `PBRPass.kt` 改动

**新增 dummy 绑定（在 `ensureDummyTextures()` 不变，绑定时复用）：**

**在 entry 循环内新增（紧接现有的 emissive 单元 9 绑定之后）：**

```kotlin
// Specular (unit 10)
shader.setInt("hasSpecularMap", if (entry.specularTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE10)
glBindTexture(GL_TEXTURE_2D, entry.specularTexture?.id ?: dummyTex2D)
shader.setInt("specularMap", 10)

// Opacity (unit 11)
shader.setInt("hasOpacityMap", if (entry.opacityTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE11)
glBindTexture(GL_TEXTURE_2D, entry.opacityTexture?.id ?: dummyTex2D)
shader.setInt("opacityMap", 11)

// Roughness (unit 12)
shader.setInt("hasRoughnessMap", if (entry.roughnessTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE12)
glBindTexture(GL_TEXTURE_2D, entry.roughnessTexture?.id ?: dummyTex2D)
shader.setInt("roughnessMap", 12)

// Metallic (unit 13)
shader.setInt("hasMetallicMap", if (entry.metallicTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE13)
glBindTexture(GL_TEXTURE_2D, entry.metallicTexture?.id ?: dummyTex2D)
shader.setInt("metallicMap", 13)

// 材质标量
shader.setFloat("opacityFactor", entry.opacity)
shader.setFloat("shininess", entry.shininess)
shader.setFloat("normalScale", entry.normalBumpMultiplier)
shader.setInt("useSpecularWorkflow", if (entry.hasSpecularSourceMaterial) 1 else 0)
```

**透明绘制路径：**

`SceneManager` 已按 isTransparent 排序。`PBRPass.render()` 内部不直接管理 blend 状态——保持现状，**渲染管线统一在 `Renderer` 层管理 blend 切换**。

但是为了让单 mesh 内有 opacity texture 时也能正确混合：在 entry 循环顶部判断：

```kotlin
val needsBlend = entry.opacity < 0.999f || entry.opacityTexture != null
if (needsBlend) {
    glEnable(GL_BLEND)
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
    glDepthMask(false)
}
// ... 现有绑定 + draw ...
if (needsBlend) {
    glDepthMask(true)
    glDisable(GL_BLEND)
}
```

### 6.5 `GeometryPass.kt` 改动

同样增加 4 个纹理绑定 + 透明状态切换 + 新 uniform：

```kotlin
// 在 entry 循环里：
shader.setInt("hasSpecularMap", if (entry.specularTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE10)
glBindTexture(GL_TEXTURE_2D, entry.specularTexture?.id ?: dummyTex2D)
shader.setInt("specularMap", 10)

shader.setInt("hasOpacityMap", if (entry.opacityTexture != null) 1 else 0)
glActiveTexture(GL_TEXTURE11)
glBindTexture(GL_TEXTURE_2D, entry.opacityTexture?.id ?: dummyTex2D)
shader.setInt("opacityMap", 11)

val mat = obj.model.materials.firstOrNull()
shader.setFloat("opacityFactor", entry.opacity)
shader.setFloat("shininessFactor", entry.shininess)
shader.setVec3("specularColor",
    mat?.specularColor?.x ?: 1f,
    mat?.specularColor?.y ?: 1f,
    mat?.specularColor?.z ?: 1f
)
shader.setFloat("normalScale", entry.normalBumpMultiplier)

// 透明绘制处理同 PBRPass
```

---

## 7. 区块 4：TextureViewer 重写

### 7.1 文件结构

```
src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/
├── TextureSlot.kt                (~30 行)
├── TextureViewer.kt              (~120 行，主窗口装配)
├── TextureSlotList.kt            (~70 行)
├── TextureCanvas.kt              (~180 行，含棋盘 + 通道滤镜 + 缩放/平移)
├── TextureInfoPanel.kt           (~80 行)
└── TextureAsyncLoader.kt         (~80 行)
```

### 7.2 `TextureSlot.kt` —— 数据模型

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels.texture

import com.bingbaihanji.fxgl3d.graphics.Texture

/** 一个贴图槽位的元数据 */
data class TextureSlot(
    val label: String,        // "漫反射 [0]"
    val mtlField: String,     // "map_Kd"
    val path: String?,        // 绝对路径
    val materialName: String?,
    val gpuTexture: Texture?, // 已上传到 GPU 的纹理（用于显示 GPU id）
    val meshIndex: Int,
)
```

### 7.3 `TextureViewer.kt` —— 主窗口

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels.texture

import com.bingbaihanji.fxgl3d.scene.SceneObject
import javafx.scene.Scene
import javafx.scene.layout.BorderPane
import javafx.stage.Stage

/** 独立纹理查看器窗口 */
class TextureViewer private constructor(private val obj: SceneObject) {

    private val stage = Stage()
    private val canvas = TextureCanvas()
    private val infoPanel = TextureInfoPanel()
    private val slotList: TextureSlotList

    init {
        val slots = buildSlots(obj)
        slotList = TextureSlotList(slots) { slot ->
            loadSlot(slot)
        }

        val root = BorderPane().apply {
            style = "-fx-background-color: #2d2d2d;"
            top = canvas.toolbar
            left = slotList.view
            center = canvas.view
            right = infoPanel.view
        }

        stage.title = "纹理查看器 - ${obj.name}"
        stage.scene = Scene(root, 1100.0, 650.0)
        stage.show()

        if (slots.isEmpty()) {
            canvas.showMessage("该模型无贴图（可能为纯色材质或 GLB 内嵌纹理）")
        } else {
            slotList.selectFirst()
        }
    }

    private fun loadSlot(slot: TextureSlot) {
        canvas.showLoading()
        infoPanel.showSlot(slot)

        val path = slot.path
        if (path.isNullOrBlank()) {
            canvas.showMessage("无贴图路径"); return
        }
        if (path.startsWith("*")) {
            canvas.showMessage("GLB 内嵌纹理，暂不支持预览"); return
        }

        TextureAsyncLoader.load(path) { result ->
            when (result) {
                is TextureAsyncLoader.Result.Success -> {
                    canvas.showImage(result.image, result.channelImages)
                    infoPanel.showImageMeta(result)
                }
                is TextureAsyncLoader.Result.Failure -> {
                    canvas.showMessage("加载失败: ${result.error}")
                }
            }
        }
    }

    private fun buildSlots(obj: SceneObject): List<TextureSlot> {
        val out = mutableListOf<TextureSlot>()
        for ((mi, e) in obj.entries.withIndex()) {
            val suffix = if (obj.entries.size > 1) " [$mi]" else ""

            fun add(label: String, field: String, path: String?, tex: com.bingbaihanji.fxgl3d.graphics.Texture?) {
                if (!path.isNullOrBlank()) {
                    out.add(TextureSlot(
                        label = "$label$suffix",
                        mtlField = field,
                        path = path,
                        materialName = e.materialName,
                        gpuTexture = tex,
                        meshIndex = mi,
                    ))
                }
            }
            add("漫反射", "map_Kd", e.diffuseTexPath, e.diffuseTexture)
            add("法线",   "map_Bump", e.normalTexPath, e.normalTexture)
            add("高亮",   "map_Ks", e.specularTexPath, e.specularTexture)
            add("金属粗糙度", "map_MR", e.metallicRoughnessTexPath, e.metallicRoughnessTexture)
            add("粗糙度", "map_Pr", e.roughnessTexPath, e.roughnessTexture)
            add("金属度", "map_Pm", e.metallicTexPath, e.metallicTexture)
            add("AO",     "map_Ao", e.aoTexPath, e.aoTexture)
            add("自发光", "map_Ke", e.emissiveTexPath, e.emissiveTexture)
            add("透明度", "map_d",  e.opacityTexPath, e.opacityTexture)
        }
        return out
    }

    companion object {
        fun show(obj: SceneObject) { TextureViewer(obj) }
    }
}
```

### 7.4 `TextureSlotList.kt` —— 左侧列表

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels.texture

import javafx.collections.FXCollections
import javafx.scene.control.ListView
import javafx.scene.control.SelectionMode
import javafx.scene.layout.VBox

class TextureSlotList(
    private val slots: List<TextureSlot>,
    private val onSelect: (TextureSlot) -> Unit,
) {
    private val listView = ListView<String>().apply {
        items = FXCollections.observableArrayList(slots.map { it.label })
        selectionModel.selectionMode = SelectionMode.SINGLE
        prefWidth = 180.0
        style = "-fx-background-color: #252525; -fx-control-inner-background: #252525; -fx-text-fill: #ddd;"
        setCellFactory {
            object : javafx.scene.control.ListCell<String>() {
                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty) null else item
                    style = "-fx-text-fill: #ddd; -fx-background-color: transparent;"
                }
            }
        }
        selectionModel.selectedIndexProperty().addListener { _, _, newVal ->
            val idx = newVal.toInt()
            if (idx >= 0 && idx < slots.size) onSelect(slots[idx])
        }
    }

    val view: VBox = VBox(listView).apply {
        style = "-fx-padding: 4; -fx-background-color: #252525;"
    }

    fun selectFirst() {
        if (slots.isNotEmpty()) listView.selectionModel.select(0)
    }
}
```

### 7.5 `TextureCanvas.kt` —— 预览区（含棋盘 + 缩放 + 通道）

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels.texture

import javafx.geometry.Pos
import javafx.scene.canvas.Canvas
import javafx.scene.canvas.GraphicsContext
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.MouseButton
import javafx.scene.input.ScrollEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color

/** 预览区：棋盘背景 + ImageView + 工具栏（通道、Fit、100%、+、-） */
class TextureCanvas {

    enum class Channel { RGB, R, G, B, A }

    private var currentChannel = Channel.RGB
    private var originalImage: Image? = null
    private var channelImages: Map<Channel, Image> = emptyMap()
    private var zoom: Double = 1.0
    private var panX: Double = 0.0
    private var panY: Double = 0.0
    private var lastDragX: Double = 0.0
    private var lastDragY: Double = 0.0

    private val checkerCanvas = Canvas()
    private val imageView = ImageView().apply {
        isPreserveRatio = true
        isSmooth = false   // 像素艺术友好
    }
    private val messageLabel = Label().apply {
        style = "-fx-text-fill: #ddd; -fx-font-size: 13px;"
    }
    private val zoomLabel = Label("100%").apply {
        style = "-fx-text-fill: #ddd; -fx-padding: 0 8;"
    }

    private val stack = StackPane(checkerCanvas, imageView, messageLabel).apply {
        style = "-fx-background-color: #1a1a1a;"
        alignment = Pos.CENTER
        widthProperty().addListener { _, _, _ -> redrawChecker(); applyZoom() }
        heightProperty().addListener { _, _, _ -> redrawChecker(); applyZoom() }
    }

    val view: StackPane get() = stack

    // ---- Toolbar ----
    val toolbar: HBox

    init {
        // 通道切换按钮组
        val tg = ToggleGroup()
        val btnRGB = makeChannelBtn("RGB", Channel.RGB, tg, selected = true)
        val btnR   = makeChannelBtn("R", Channel.R, tg)
        val btnG   = makeChannelBtn("G", Channel.G, tg)
        val btnB   = makeChannelBtn("B", Channel.B, tg)
        val btnA   = makeChannelBtn("A", Channel.A, tg)

        val btnFit  = Button("Fit").apply  { setOnAction { zoomFit() } }
        val btnReal = Button("100%").apply { setOnAction { setZoom(1.0) } }
        val btnPlus = Button("+").apply    { setOnAction { setZoom(zoom * 1.25) } }
        val btnMinus= Button("-").apply    { setOnAction { setZoom(zoom / 1.25) } }

        toolbar = HBox(6.0,
            Label("通道:").apply { style = "-fx-text-fill: #ddd; -fx-padding: 0 4 0 8;" },
            btnRGB, btnR, btnG, btnB, btnA,
            Label("|").apply { style = "-fx-text-fill: #555; -fx-padding: 0 8;" },
            btnFit, btnReal, btnPlus, btnMinus,
            zoomLabel
        ).apply {
            alignment = Pos.CENTER_LEFT
            style = "-fx-padding: 6; -fx-background-color: #2d2d2d;"
        }

        // 鼠标交互
        stack.addEventFilter(ScrollEvent.SCROLL) { e ->
            if (e.isControlDown) {
                val delta = if (e.deltaY > 0) 1.1 else 0.9
                setZoom(zoom * delta)
                e.consume()
            }
        }
        stack.setOnMousePressed { e ->
            if (e.button == MouseButton.PRIMARY) {
                lastDragX = e.x; lastDragY = e.y
            }
        }
        stack.setOnMouseDragged { e ->
            if (e.isPrimaryButtonDown) {
                panX += e.x - lastDragX
                panY += e.y - lastDragY
                lastDragX = e.x; lastDragY = e.y
                applyZoom()
            }
        }
    }

    private fun makeChannelBtn(label: String, channel: Channel, tg: ToggleGroup, selected: Boolean = false): ToggleButton {
        return ToggleButton(label).apply {
            toggleGroup = tg
            isSelected = selected
            setOnAction {
                if (isSelected) {
                    currentChannel = channel
                    refreshImage()
                }
            }
        }
    }

    fun showImage(image: Image, channels: Map<Channel, Image>) {
        originalImage = image
        channelImages = channels
        messageLabel.text = ""
        currentChannel = Channel.RGB
        refreshImage()
        zoomFit()
    }

    fun showLoading() {
        messageLabel.text = "加载中..."
        imageView.image = null
    }

    fun showMessage(msg: String) {
        imageView.image = null
        messageLabel.text = msg
    }

    private fun refreshImage() {
        val img = if (currentChannel == Channel.RGB) originalImage else channelImages[currentChannel]
        imageView.image = img
        applyZoom()
    }

    private fun zoomFit() {
        val img = imageView.image ?: return
        val vw = stack.width.coerceAtLeast(1.0)
        val vh = stack.height.coerceAtLeast(1.0)
        zoom = minOf(vw / img.width, vh / img.height).coerceAtLeast(0.01)
        panX = 0.0; panY = 0.0
        applyZoom()
    }

    private fun setZoom(z: Double) {
        zoom = z.coerceIn(0.05, 32.0)
        applyZoom()
    }

    private fun applyZoom() {
        val img = imageView.image ?: return
        imageView.fitWidth = img.width * zoom
        imageView.fitHeight = img.height * zoom
        imageView.translateX = panX
        imageView.translateY = panY
        zoomLabel.text = "${(zoom * 100).toInt()}%"
    }

    private fun redrawChecker() {
        val w = stack.width
        val h = stack.height
        if (w <= 0 || h <= 0) return
        checkerCanvas.width = w
        checkerCanvas.height = h
        val gc: GraphicsContext = checkerCanvas.graphicsContext2D
        val cell = 16.0
        var y = 0.0
        var row = 0
        while (y < h) {
            var x = 0.0
            var col = 0
            while (x < w) {
                gc.fill = if ((row + col) % 2 == 0) Color.rgb(60, 60, 60) else Color.rgb(80, 80, 80)
                gc.fillRect(x, y, cell, cell)
                x += cell; col++
            }
            y += cell; row++
        }
    }
}
```

### 7.6 `TextureInfoPanel.kt` —— 信息面板

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels.texture

import javafx.geometry.Pos
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import java.io.File

class TextureInfoPanel {

    private val labels = mutableMapOf<String, Label>()

    val view: VBox = VBox(8.0).apply {
        prefWidth = 240.0
        style = "-fx-padding: 12; -fx-background-color: #252525;"
    }

    init {
        addEntry("文件名"); addEntry("路径")
        addEntry("尺寸");   addEntry("文件大小")
        addEntry("通道")
        addEntry("MTL 字段"); addEntry("材质")
        addEntry("GPU ID")
    }

    fun showSlot(slot: TextureSlot) {
        val file = slot.path?.let { File(it) }
        labels["文件名"]!!.text     = "文件名: ${file?.name ?: "—"}"
        labels["路径"]!!.text       = "路径: ${slot.path ?: "—"}"
        labels["文件大小"]!!.text   = "文件大小: ${file?.takeIf { it.exists() }?.length()?.let { humanSize(it) } ?: "—"}"
        labels["MTL 字段"]!!.text   = "MTL 字段: ${slot.mtlField}"
        labels["材质"]!!.text       = "材质: ${slot.materialName ?: "—"}"
        labels["GPU ID"]!!.text     = "GPU ID: ${slot.gpuTexture?.id?.toString() ?: "未上传"}"
        labels["尺寸"]!!.text       = "尺寸: 加载中..."
        labels["通道"]!!.text       = "通道: —"
    }

    fun showImageMeta(result: TextureAsyncLoader.Result.Success) {
        labels["尺寸"]!!.text = "尺寸: ${result.image.width.toInt()} × ${result.image.height.toInt()}"
        labels["通道"]!!.text = "通道: ${if (result.hasAlpha) "RGBA" else "RGB"}"
    }

    private fun addEntry(key: String) {
        val l = Label("$key: —").apply {
            style = "-fx-text-fill: #ddd; -fx-font-size: 11.5px; -fx-wrap-text: true;"
            maxWidth = 220.0
            isWrapText = true
        }
        labels[key] = l
        view.children.add(l)
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    }
}
```

### 7.7 `TextureAsyncLoader.kt` —— 异步加载 + 通道分离

```kotlin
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
```

### 7.8 `MaterialPanel.kt` 微调

将原 `TextureViewer.show(it)` 引用从旧包改为：

```kotlin
import com.bingbaihanji.fxgl3d.ui.panels.texture.TextureViewer
```

无其他改动。

---

## 8. 测试策略

### 8.1 单元测试

**`MtlParserTest.kt`：**

```kotlin
@Test fun `parses Kd Ks Ns d`() { ... }
@Test fun `parses map_Kd with relative path`() { ... }
@Test fun `extracts path skipping -bm 0.5`() { ... }
@Test fun `extracts path skipping -clamp on`() { ... }
@Test fun `parses map_Bump map_Kn bump as normal`() { ... }
@Test fun `parses Pr Pm map_Pr map_Pm`() { ... }
@Test fun `parses map_d as opacity texture`() { ... }
@Test fun `parses Tr converts to opacity`() { ... }
@Test fun `multiple newmtl blocks produce multiple materials`() { ... }
@Test fun `missing MTL file produces empty list, no throw`() { ... }
```

**`TangentGeneratorTest.kt`：**

```kotlin
@Test fun `quad on XY plane has tangent along X`() {
    val mesh = makeQuadOnXY()
    val out = TangentGenerator.fillTangents(mesh)
    out.vertices.forEach { v ->
        assertEquals(1.0f, v.tangent[0], 1e-3f)
        assertEquals(0.0f, v.tangent[1], 1e-3f)
        assertEquals(0.0f, v.tangent[2], 1e-3f)
    }
}

@Test fun `quad on XZ plane has tangent perpendicular to normal Y`() { ... }
@Test fun `skips mesh without uv`() { ... }
@Test fun `tangent length is unit`() { ... }
@Test fun `handedness sign is +-1`() { ... }
```

**扩展 `ObjLoaderTest.kt`：**

```kotlin
@Test fun `loads obj with mtl referencing map_Kd map_Ks map_Bump`() {
    val resource = javaClass.classLoader.getResource("models/textured_cube.obj")!!
    val model = ObjLoader().load(resource.file)
    val mat = model.materials.first()
    assertNotNull(mat.diffuseTexturePath)
    assertNotNull(mat.specularTexturePath)
    assertNotNull(mat.normalTexturePath)
}

@Test fun `loads pbr_sphere with map_Pr map_Pm map_Ao`() { ... }
@Test fun `tangents are generated when UV present`() { ... }
@Test fun `tangents not generated when UV absent`() { ... }
@Test fun `usemtl without MTL entry creates placeholder material`() { ... }
```

### 8.2 测试 fixture

**`src/test/resources/models/textured_cube.obj`：**
```
mtllib textured_cube.mtl
v -0.5 -0.5 -0.5
...（同 cube.obj）
vt 0 0
vt 1 0
vt 1 1
vt 0 1
vn ...
usemtl WoodMaterial
f 1/1/1 2/2/1 3/3/1
...
```

**`src/test/resources/models/textured_cube.mtl`：**
```
newmtl WoodMaterial
Ka 0.1 0.1 0.1
Kd 0.8 0.5 0.2
Ks 0.4 0.4 0.4
Ns 64
d 1.0
illum 2
map_Kd wood_diffuse.png
map_Ks wood_specular.png
map_Bump -bm 0.8 wood_normal.png
```

**`src/test/resources/models/pbr_sphere.mtl`：**
```
newmtl PBRSphere
Kd 1.0 1.0 1.0
Pr 0.3
Pm 0.7
map_Kd sphere_albedo.png
map_Pr sphere_roughness.png
map_Pm sphere_metallic.png
map_Ao sphere_ao.png
map_Ke sphere_emissive.png
map_Bump sphere_normal.png
```

注：测试用 PNG 文件不需要真实存在，仅测路径解析；如需测纹理实际加载可用 1×1 占位 PNG。

### 8.3 手动验收

实现完成后，准备一个带完整 MTL 的现实模型（推荐：[Sponza](https://github.com/KhronosGroup/glTF-Sample-Models)、或 Blender 导出的 Suzanne 带贴图）进行视觉验收：

1. 加载 → 查看控制台无 WARN
2. 切换 PBR 与 Phong → 高亮、法线、AO 都生效且不同光照下表现合理
3. 旋转视角 → 法线贴图随视角变化（说明 TBN 正确）
4. 打开 TextureViewer → 列表里应能看到所有引用贴图，切换 RGBA 通道符合预期
5. 信息面板尺寸、文件大小、MTL 字段、GPU ID 都有值

### 8.4 性能验收

- 用 ~100 万顶点的 OBJ（如 [Stanford Dragon](http://graphics.stanford.edu/data/3Dscanrep/) 转 OBJ）测试解析时间
- 期望：旧实现耗时 / 新实现耗时 ≥ 3.0

---

## 9. 实现顺序与里程碑

按依赖关系，**强烈建议按以下顺序实现，每步独立可验证**：

### M1：Material 字段扩展（最底层，零风险）
- 修改 `Material.kt`
- 跑全量测试，确认无回归
- 提交：`feat: extend Material with PBR/Phong fields for OBJ MTL`

### M2：MTL 解析器
- 新建 `MtlTokenizer.kt` + `MtlParser.kt`
- 新建 `MtlParserTest.kt`
- 跑测试
- 提交：`feat: add MtlParser with full keyword coverage`

### M3：OBJ 解析器重构 + 切线
- 新建 `ObjParserCore.kt` + `TangentGenerator.kt`
- 新建 `TangentGeneratorTest.kt`
- 改写 `ObjLoader.kt`
- 扩展 `ObjLoaderTest.kt`
- 删除旧 `internal class ObjParser`
- 提交：`refactor: split ObjLoader into ObjParserCore + MtlParser + TangentGenerator`

### M4：SceneObject / MeshEntry 扩展
- 修改 `SceneObject.kt`（MeshEntry + PendingMesh + prepareGPUData + uploadToGPU + dispose）
- 修改 `ModelImporter.kt`（透明检测）
- 提交：`feat: SceneObject supports specular/opacity/roughness/metallic textures`

### M5：Shader 改造（先 PBR 后 Phong，可分两次提交）
- 修改 `pbr.frag` 与 `phong_multi_light.frag`
- 改 `PBRPass.kt`、`GeometryPass.kt`
- 手动测试：加载一个带 normal+specular 的 OBJ，确认法线方向正确
- 提交：`feat: pbr/phong shaders consume specular/opacity/roughness/metallic maps`

### M6：TextureViewer 重写
- 新建 `ui/panels/texture/` 目录及 6 个文件
- 删除旧 `ui/panels/TextureViewer.kt`
- 修改 `MaterialPanel.kt` import
- 提交：`feat: texture viewer with channel filter, info panel, async loading`

### M7：手动验收 + 性能验证
- 用真实模型验收
- 跑性能基准（旧 vs 新）
- 修复发现的问题
- 提交：`test: add OBJ loading benchmarks and fixtures`

---

## 10. 兼容性与回滚

### 10.1 数据兼容

- `Material` 仅追加字段，Gson 反序列化老 `ProjectFile` 时新字段使用默认值
- `Vertex.tangent` 默认值不变
- `MeshEntry` 仅追加字段，无破坏

### 10.2 行为兼容

- 旧 OBJ 文件加载结果除「现在有正确切线、新解析的 MTL 字段」外行为不变
- TextureViewer 静态入口 `show(obj)` 签名不变
- Shader 新 uniform 默认值（0 / 1.0 / 1.0）使所有 hasXxx=0 时回退到旧路径

### 10.3 回滚预案

每个 M 都是独立提交，可单独回滚：
- M1-M2 回滚不影响 GLB/STL 加载
- M5 回滚后，shader 回到旧逻辑，新加载的 OBJ 仍有切线但不显示 specular/opacity
- M6 回滚后，纹理查看器变回单图切换

### 10.4 已知遗留

- `disp`（displacement）路径只记录、不渲染。后续若做 parallax mapping 再启用
- MTL 中 `Tf`（透光颜色）、`Ni`（折射率）、`refl` 反射贴图、`decal`、`-mm`、`-imfchan` 解析时跳过参数但不存储

---

## 11. 关键风险与规避

| 风险 | 影响 | 规避 |
|---|---|---|
| 切线生成在退化面（s2*t1 == s1*t2）上炸 | NaN 顶点 | 已加 `abs(denom) > 1e-8` 判断，r=0 回退 |
| OBJ 文件超大 → ArrayList<Float> 自动扩容慢 | 加载卡顿 | 预估容量 `ArrayList<Float>(4096*3)`，且预先 `readText` 一次完成 IO |
| 路径含中文 → File 不存在 | 加载失败 | 已修复（参见之前 commit 0a96af7），用 FileInputStream 而非 URI |
| MTL 文件名含空格 | extractTexturePath 取错 | 现在按选项参数白名单跳过，最后非选项 token 即文件名（含空格的文件名在 MTL 规范本不允许，无解） |
| Shader uniform 索引爆 | 编译失败 | OpenGL 3.3 Core 至少保证 16 个 2D 纹理单元；本设计用到 14 个，留 2 个余量 |
| 异步加载在窗口关闭后回调 | NPE | TextureAsyncLoader 内不持有 UI 引用，回调里只调用 Platform.runLater，stage 已关闭时 callback 自然丢弃 |
| `WritableImage` 4K 全像素遍历慢 | 切换通道延迟 | 已放后台线程；4K 图大约 200 ms（4096×4096×16ns），用户体验上「加载中…」标签可见 |
| OBJ 大模型上传 GPU 阻塞 GL 线程 | 帧率下降 | 不在本期范围；已有 `processPendingLoad()` 异步路径 |

---

## 附录 A：OBJ / MTL 关键字速查（实现者参考）

### A.1 OBJ 关键字

| 关键字 | 含义 | 本期处理 |
|---|---|---|
| `v x y z [w]` | 顶点位置 | 解析 xyz |
| `vn x y z` | 法线 | 解析 |
| `vt u v [w]` | UV | 解析 uv |
| `vp` | 参数空间 | 跳过 |
| `f v[/vt[/vn]] ...` | 面 | 扇形三角化 |
| `l v v` | 线段 | 跳过 |
| `p v` | 点 | 跳过 |
| `g name` | 分组 | 跳过 |
| `o name` | 对象 | 跳过 |
| `s n` | 平滑组 | 跳过 |
| `usemtl name` | 切换材质 | 记录 + 引用占位 |
| `mtllib file` | 引入 MTL | 收集到列表 |
| `#` | 注释 | 跳过 |

### A.2 MTL 关键字

| 关键字 | 类型 | 含义 | 本期处理 |
|---|---|---|---|
| `newmtl name` | 块开始 | 新材质 | flush + 新建 builder |
| `Ka r g b` | vec3 | 环境光颜色 | `ambientColor` |
| `Kd r g b` | vec3 | 漫反射颜色 | `diffuseColor` |
| `Ks r g b` | vec3 | 镜面颜色 | `specularColor` |
| `Ke r g b` | vec3 | 自发光颜色 | `emissiveFactor` |
| `Ns x` | float | Phong shininess | `shininess` |
| `d x` | float | 不透明度（1=不透明）| `opacity` |
| `Tr x` | float | 透明度（1=透明），转为 d | `opacity = 1-x` |
| `Ni x` | float | 折射率 | 跳过 |
| `illum n` | int | 照明模型 | `illumModel` |
| `Pr x` | float | 粗糙度 | `roughness` |
| `Pm x` | float | 金属度 | `metallic` |
| `Ps x` | float | sheen | 跳过 |
| `Pc x` / `Pcr x` | float | clearcoat | 跳过 |
| `aniso` / `anisor` | float | 各向异性 | 跳过 |
| `map_Ka file` | 路径 | 环境光贴图 | 跳过 |
| `map_Kd file` | 路径 | 漫反射贴图 | `diffuseTexturePath` |
| `map_Ks file` | 路径 | 镜面贴图 | `specularTexturePath` |
| `map_Ke file` | 路径 | 自发光贴图 | `emissiveTexturePath` |
| `map_Ns file` | 路径 | shininess 贴图 | `shininessTexturePath` |
| `map_d file` | 路径 | 不透明度贴图 | `opacityTexturePath` |
| `map_Bump` / `bump` / `norm` | 路径 | 法线 / 凹凸 | `normalTexturePath` + `-bm` |
| `map_Kn` | 路径 | 法线（备用关键字）| `normalTexturePath` |
| `map_Pr` | 路径 | 粗糙度 | `roughnessTexturePath` |
| `map_Pm` | 路径 | 金属度 | `metallicTexturePath` |
| `map_Ao` / `map_ambient_occlusion` | 路径 | AO | `aoTexturePath` |
| `disp` | 路径 | 位移贴图 | `displacementTexturePath`（记录但不渲染） |
| `decal` / `refl` | 路径 | 反射 / 贴花 | 跳过 |

### A.3 MTL 选项参数（map_* 前缀）

| 选项 | 参数数 | 含义 | 本期处理 |
|---|---|---|---|
| `-blendu on\|off` | 1 | 水平混合开关 | 跳过参数 |
| `-blendv on\|off` | 1 | 垂直混合开关 | 跳过参数 |
| `-boost x` | 1 | mip 锐化 | 跳过参数 |
| `-mm base gain` | 2 | 颜色 range | 跳过参数 |
| `-o u v w` | 3 | 偏移 | 跳过参数 |
| `-s u v w` | 3 | 缩放 | 跳过参数 |
| `-t u v w` | 3 | 平移 | 跳过参数 |
| `-texres x` | 1 | 分辨率限制 | 跳过参数 |
| `-clamp on\|off` | 1 | clamp 模式 | 跳过参数 |
| `-bm x` | 1 | 凹凸缩放 | 提取到 `normalBumpMultiplier` |
| `-imfchan r\|g\|b\|m\|l\|z` | 1 | 通道选择 | 跳过参数 |
| `-type cube_top\|...` | 1 | 反射贴图类型 | 跳过参数 |

---

## 附录 B：实现者快速 checklist

```
□ M1  Material.kt 字段扩展 + 编译通过
□ M2  MtlTokenizer + MtlParser + 单元测试全绿
□ M3  ObjParserCore + TangentGenerator + ObjLoader 改写 + 测试全绿
□ M3  ObjLoaderTest 通过；旧 cube.obj 加载结果除 tangent 外字节相等
□ M4  SceneObject MeshEntry 新字段 + uploadToGPU 加载新贴图
□ M4  ModelImporter 透明检测
□ M5  pbr.frag 新 uniform + 采样优先级修改 + 输出 alpha
□ M5  phong_multi_light.frag 新 uniform + specular 计算 + 输出 alpha
□ M5  PBRPass.kt 绑定新单元 + 设置标量 uniform
□ M5  GeometryPass.kt 绑定新单元 + 设置标量 uniform
□ M5  手动加载带 normal+specular 的 OBJ 验证视觉
□ M6  ui/panels/texture/ 6 个新文件
□ M6  MaterialPanel.kt import 路径修正
□ M6  旧 TextureViewer.kt 删除
□ M6  手动开启纹理查看器 → 通道切换 / 信息面板 / 棋盘 / 缩放 全部正常
□ M7  Sponza 或类似真实模型视觉验收
□ M7  ~100 万顶点 OBJ 解析时间 ≤ 旧实现 / 3
□ M7  全量单元测试 mvn test 全绿
```

---

文档结束。
