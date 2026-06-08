# 渲染质量升级实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为 3D 模型查看器添加法线贴图、完整 PBR 纹理支持（metallicRoughness/AO/emissive）、MSAA 4x 抗锯齿、Dual Kawase Bloom，并默认启用后处理管线。

**Architecture:** 顶点格式扩展（新增 tangent vec4），SceneObject 的 MeshEntry 从 Pair 升级为支持多纹理的数据类，PBRPass 绑定 texture unit 6-9，PostProcessPipeline 新增 MSAA FBO 层。

**Tech Stack:** Kotlin + LWJGL 3.3.6 OpenGL 3.3 Core, JOML, Assimp

**Spec:** `docs/superpowers/specs/2026-06-08-rendering-quality-upgrade-design.md`

---

## 文件变更清单

| 文件 | 操作 |
|------|------|
| `src/main/kotlin/.../model/Vertex.kt` | 修改：新增 `tangent: FloatArray` |
| `src/main/kotlin/.../model/Material.kt` | 修改：新增 `aoTexturePath`, `emissiveTexturePath`, `emissiveFactor` |
| `src/main/kotlin/.../scene/SceneObject.kt` | 修改：MeshEntry/PendingMesh 多纹理重构，stride 12→16 |
| `src/main/kotlin/.../loader/GltfLoader.kt` | 修改：提取切线 + 完整 PBR 贴图路径 |
| `src/main/kotlin/.../renderer/ShadowMap.kt` | 修改：entries 迭代方式适配 MeshEntry |
| `src/main/kotlin/.../renderer/pass/GeometryPass.kt` | 修改：entries 迭代方式适配 MeshEntry |
| `src/main/kotlin/.../renderer/pass/NormalPass.kt` | 修改：entries 迭代方式适配 MeshEntry |
| `src/main/kotlin/.../renderer/pass/WireframePass.kt` | 修改：entries 迭代方式适配 MeshEntry |
| `src/main/kotlin/.../renderer/pass/OutlinePass.kt` | 修改：entries 迭代方式适配 MeshEntry |
| `src/main/kotlin/.../renderer/pass/PBRPass.kt` | 修改：绑定 normalMap/MR/AO/emissive 到 unit 6-9 |
| `src/main/kotlin/.../renderer/post/PostProcessPipeline.kt` | 修改：新增 MSAA FBO，`msaaFBO`/`resolveToSceneFbo()` |
| `src/main/kotlin/.../renderer/Renderer.kt` | 修改：使用 MSAA FBO，启用后处理特效 |
| `src/main/kotlin/.../util/Config.kt` | 修改：`postProcessing=true`, `msaaSamples=4` |
| `src/main/kotlin/.../renderer/post/BloomEffect.kt` | 修改：替换为 Dual Kawase 算法 |
| `src/main/resources/shaders/pbr.vert` | 修改：新增 location 4 tangent 输入，输出 TBN |
| `src/main/resources/shaders/pbr.frag` | 修改：normal map + PBR 纹理 + 修复直接光照 specular |
| `src/main/resources/shaders/phong_multi_light.vert` | 修改：新增 tangent 输入，输出 TBN |
| `src/main/resources/shaders/phong_multi_light.frag` | 修改：法线贴图支持 |
| `src/main/resources/shaders/bloom_downsample.frag` | 新建：13-tap 降采样 |
| `src/main/resources/shaders/bloom_upsample.frag` | 新建：tent 升采样 |
| `src/test/kotlin/.../model/VertexTest.kt` | 修改：添加 tangent 默认值测试 |

所有 Kotlin 路径前缀为 `src/main/kotlin/com/bingbaihanji/fxgl3d/`，测试路径前缀为 `src/test/kotlin/com/bingbaihanji/fxgl3d/`。

---

## Task 1：Vertex.kt — 添加 tangent 字段

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Vertex.kt`
- Test: `src/test/kotlin/com/bingbaihanji/fxgl3d/model/VertexTest.kt`

- [ ] **Step 1: 替换 Vertex.kt 完整内容**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

enum class RenderMode { TRIANGLES, POINTS, LINES }

/** 顶点数据，包含位置、法线、纹理坐标、颜色、切线和骨骼信息 */
data class Vertex(
    val position: Vector3f,
    val normal: Vector3f = Vector3f(0f, 1f, 0f),
    val texCoords: FloatArray = floatArrayOf(0f, 0f),
    val color: FloatArray? = null,
    val boneIds: IntArray = intArrayOf(-1, -1, -1, -1),
    val boneWeights: FloatArray = floatArrayOf(0f, 0f, 0f, 0f),
    val tangent: FloatArray = floatArrayOf(1f, 0f, 0f, 1f),  // xyz=切线方向 w=手性
) {
    fun addBoneData(boneId: Int, weight: Float) {
        for (i in boneIds.indices) {
            if (boneIds[i] < 0) { boneIds[i] = boneId; boneWeights[i] = weight; return }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Vertex) return false
        return position == other.position &&
                normal == other.normal &&
                texCoords.contentEquals(other.texCoords) &&
                (color?.contentEquals(other.color ?: floatArrayOf()) ?: (other.color == null)) &&
                boneIds.contentEquals(other.boneIds) &&
                boneWeights.contentEquals(other.boneWeights) &&
                tangent.contentEquals(other.tangent)
    }

    override fun hashCode(): Int {
        var result = position.hashCode()
        result = 31 * result + normal.hashCode()
        result = 31 * result + texCoords.contentHashCode()
        result = 31 * result + (color?.contentHashCode() ?: 0)
        result = 31 * result + boneIds.contentHashCode()
        result = 31 * result + boneWeights.contentHashCode()
        result = 31 * result + tangent.contentHashCode()
        return result
    }
}
```

- [ ] **Step 2: 在 VertexTest.kt 添加切线默认值测试**

在现有测试末尾添加：

```kotlin
@Test
fun `vertex has default tangent (1,0,0,1)`() {
    val v = Vertex(Vector3f(1f, 2f, 3f))
    assertContentEquals(floatArrayOf(1f, 0f, 0f, 1f), v.tangent)
}
```

- [ ] **Step 3: 运行测试，确认通过**

```
mvn test -Dtest=com.bingbaihanji.fxgl3d.model.VertexTest
```

预期：BUILD SUCCESS，3 个测试全部通过。

- [ ] **Step 4: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/model/Vertex.kt
git add src/test/kotlin/com/bingbaihanji/fxgl3d/model/VertexTest.kt
git commit -m "feat: add tangent field to Vertex for normal mapping"
```

---

## Task 2：Material.kt — 添加 AO/emissive 贴图字段

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Material.kt`

- [ ] **Step 1: 替换 Material.kt 完整内容**

```kotlin
package com.bingbaihanji.fxgl3d.model

import org.joml.Vector3f

/** 材质数据，包含颜色、纹理和 PBR 参数 */
data class Material(
    val name: String = "default",
    val diffuseColor: Vector3f = Vector3f(0.8f, 0.8f, 0.8f),
    val ambientColor: Vector3f = Vector3f(0.2f, 0.2f, 0.2f),
    val specularColor: Vector3f = Vector3f(1f, 1f, 1f),
    val shininess: Float = 32f,
    val diffuseTexturePath: String? = null,
    val metallic: Float = 0.0f,
    val roughness: Float = 0.5f,
    val ao: Float = 1.0f,
    val metallicRoughnessTexturePath: String? = null,
    val normalTexturePath: String? = null,
    val aoTexturePath: String? = null,
    val emissiveTexturePath: String? = null,
    val emissiveFactor: Vector3f = Vector3f(1f, 1f, 1f),
)
```

- [ ] **Step 2: 运行全量测试，确认无回归**

```
mvn test
```

预期：BUILD SUCCESS（Material 是 data class，新字段有默认值，不破坏现有代码）。

- [ ] **Step 3: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/model/Material.kt
git commit -m "feat: add aoTexturePath/emissiveTexturePath/emissiveFactor to Material"
```

---

## Task 3：SceneObject.kt — MeshEntry 多纹理重构 + stride 更新

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`

此任务将 `entries: List<Pair<GPUBuffer, Texture?>>` 替换为 `List<MeshEntry>`，每个 MeshEntry 持有 5 种纹理，并将顶点 stride 从 12 更新至 16。

- [ ] **Step 1: 替换 SceneObject.kt 完整内容**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.animation.AnimationClip
import com.bingbaihanji.fxgl3d.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.graphics.Texture
import com.bingbaihanji.fxgl3d.graphics.VertexLayout
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Transform
import com.bingbaihanji.fxgl3d.util.Disposable
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger(SceneObject::class.java)

/** 一个网格的 GPU 渲染条目：缓冲区 + 最多 5 种纹理 */
data class MeshEntry(
    val buffer: GPUBuffer,
    val diffuseTexture: Texture?,
    val normalTexture: Texture?,
    val metallicRoughnessTexture: Texture?,
    val aoTexture: Texture?,
    val emissiveTexture: Texture?,
)

/** 场景对象：将模型与变换封装在一起，管理 GPU 资源上传与释放 */
class SceneObject(
    val model: Model,
    val transform: Transform = Transform(),
) : Disposable {
    var visible = true
    var isTransparent: Boolean = false
    var parent: SceneObject? = null
    var modelCenter = Vector3f()
    var boundingRadius: Float = 1f
    val children: MutableList<SceneObject> = mutableListOf()
    var name: String = model.name
    var skinningData: com.bingbaihanji.fxgl3d.animation.SkinningData? = null
    var animations: List<AnimationClip> = emptyList()

    private val meshEntries = mutableListOf<MeshEntry>()
    val entries: List<MeshEntry> get() = meshEntries

    var boundingBoxVao: Int = 0
        private set
    @Volatile
    var needsGpuUpload: Boolean = true
        private set

    data class PendingMesh(
        val vertData: java.nio.FloatBuffer,
        val idxData: java.nio.IntBuffer,
        val renderMode: Int,
        val vertexCount: Int,
        val indexCount: Int,
        val texturePath: String?,
        val normalTexturePath: String?,
        val metallicRoughnessTexturePath: String?,
        val aoTexturePath: String?,
        val emissiveTexturePath: String?,
    )

    private val pendingMeshes = mutableListOf<PendingMesh>()

    /** 准备顶点和索引数据到 CPU 缓冲区，待渲染循环上传至 GPU */
    fun prepareGPUData() {
        pendingMeshes.clear()
        for (mesh in model.meshes) {
            if (mesh.vertices.isEmpty()) continue
            val vertexSize = 3 + 3 + 2 + 4 + 4  // pos+norm+uv+color+tangent = 16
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

            val mat = if (mesh.materialIndex in model.materials.indices) model.materials[mesh.materialIndex] else null
            pendingMeshes.add(
                PendingMesh(
                    vertData, idxData, renderMode, mesh.vertices.size, mesh.indices.size,
                    texturePath = mat?.diffuseTexturePath,
                    normalTexturePath = mat?.normalTexturePath,
                    metallicRoughnessTexturePath = mat?.metallicRoughnessTexturePath,
                    aoTexturePath = mat?.aoTexturePath,
                    emissiveTexturePath = mat?.emissiveTexturePath,
                )
            )
        }
        needsGpuUpload = true
    }

    /** 将待处理的网格数据上传至 OpenGL GPU 缓冲区并加载纹理 */
    fun uploadToGPU() {
        if (!needsGpuUpload) return
        meshEntries.forEach { e ->
            e.buffer.dispose()
            e.diffuseTexture?.dispose(); e.normalTexture?.dispose()
            e.metallicRoughnessTexture?.dispose(); e.aoTexture?.dispose(); e.emissiveTexture?.dispose()
        }
        meshEntries.clear()

        for (pm in pendingMeshes) {
            val buf = GPUBuffer(pm.vertexCount, pm.indexCount, pm.renderMode)
            val layout = VertexLayout().withStride(16)  // 16 floats per vertex
                .addAttribute(0, 3)  // position
                .addAttribute(1, 3)  // normal
                .addAttribute(2, 2)  // texCoord
                .addAttribute(3, 4)  // color
                .addAttribute(4, 4)  // tangent (new)
            buf.uploadVertexData(pm.vertData, layout)
            buf.uploadIndexData(pm.idxData)

            fun loadTex(path: String?): Texture? = if (!path.isNullOrBlank()) {
                try { Texture.loadFromFile(path) } catch (e: Exception) {
                    logger.warn("Failed to load texture: {} - {}", path, e.message); null
                }
            } else null

            meshEntries.add(
                MeshEntry(
                    buffer = buf,
                    diffuseTexture = loadTex(pm.texturePath),
                    normalTexture = loadTex(pm.normalTexturePath),
                    metallicRoughnessTexture = loadTex(pm.metallicRoughnessTexturePath),
                    aoTexture = loadTex(pm.aoTexturePath),
                    emissiveTexture = loadTex(pm.emissiveTexturePath),
                )
            )
        }

        pendingMeshes.clear()
        buildBoundingBoxVAO()
        needsGpuUpload = false
    }

    /** Update GPU vertex buffer with skinned positions/normals */
    fun skinAndUpdateGPU(boneMatrices: Array<org.joml.Matrix4f>, skinData: com.bingbaihanji.fxgl3d.animation.SkinningData) {
        val (skinnedPos, skinnedNrm) = skinData.skin(boneMatrices)
        var vertOffset = 0
        var meshIdx = 0
        for (entry in meshEntries) {
            val vCount = entry.buffer.vertexCount
            val newVertData = org.lwjgl.BufferUtils.createFloatBuffer(vCount * 16)  // 12 → 16
            val meshVerts = model.meshes.getOrNull(meshIdx)?.vertices ?: emptyList()
            for (i in 0 until vCount) {
                val posOff = (vertOffset + i) * 3
                newVertData.put(skinnedPos[posOff]).put(skinnedPos[posOff + 1]).put(skinnedPos[posOff + 2])
                newVertData.put(skinnedNrm[posOff]).put(skinnedNrm[posOff + 1]).put(skinnedNrm[posOff + 2])
                val origV = meshVerts.getOrNull(i)
                newVertData.put(origV?.texCoords?.get(0) ?: 0f).put(origV?.texCoords?.get(1) ?: 0f)
                val c = origV?.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                newVertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
                val t = origV?.tangent ?: floatArrayOf(1f, 0f, 0f, 1f)
                newVertData.put(t[0]).put(t[1]).put(t[2]).put(t[3])
            }
            newVertData.flip()
            glBindBuffer(GL_ARRAY_BUFFER, entry.buffer.vbo)
            glBufferSubData(GL_ARRAY_BUFFER, 0, newVertData)
            glBindBuffer(GL_ARRAY_BUFFER, 0)
            vertOffset += vCount
            meshIdx++
        }
    }

    private fun buildBoundingBoxVAO() {
        val (min, max) = model.boundingBox
        val verts = floatArrayOf(
            min.x, min.y, min.z, max.x, min.y, min.z,
            max.x, min.y, min.z, max.x, max.y, min.z,
            max.x, max.y, min.z, min.x, max.y, min.z,
            min.x, max.y, min.z, min.x, min.y, min.z,
            min.x, min.y, max.z, max.x, min.y, max.z,
            max.x, min.y, max.z, max.x, max.y, max.z,
            max.x, max.y, max.z, min.x, max.y, max.z,
            min.x, max.y, max.z, min.x, min.y, max.z,
            min.x, min.y, min.z, min.x, min.y, max.z,
            max.x, min.y, min.z, max.x, min.y, max.z,
            max.x, max.y, min.z, max.x, max.y, max.z,
            min.x, max.y, min.z, min.x, max.y, max.z,
        )
        if (boundingBoxVao != 0) glDeleteVertexArrays(boundingBoxVao)
        boundingBoxVao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(boundingBoxVao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 3 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glBindVertexArray(0)
    }

    override fun dispose() {
        meshEntries.forEach { e ->
            e.buffer.dispose()
            e.diffuseTexture?.dispose(); e.normalTexture?.dispose()
            e.metallicRoughnessTexture?.dispose(); e.aoTexture?.dispose(); e.emissiveTexture?.dispose()
        }
        meshEntries.clear()
        if (boundingBoxVao != 0) glDeleteVertexArrays(boundingBoxVao)
    }
}
```

- [ ] **Step 2: 运行全量测试**

```
mvn test
```

预期：BUILD SUCCESS（此时 GeometryPass 等文件还未更新，但测试文件不直接测试 SceneObject）。

- [ ] **Step 3: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt
git commit -m "feat: refactor SceneObject to MeshEntry for multi-texture support, stride 12->16"
```

---

## Task 4：更新 entries 调用方（6 个文件）

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/ShadowMap.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/NormalPass.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/WireframePass.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/OutlinePass.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt`

PBRPass 的完整修改在 Task 8 中完成，此处只做最小改动保持编译通过。

- [ ] **Step 1: 修改 ShadowMap.kt**

找到：
```kotlin
for ((gpuBuf, _) in obj.entries) {
```
替换为：
```kotlin
for (entry in obj.entries) {
    val gpuBuf = entry.buffer
```

然后在循环体末尾添加 `}` 对应新增的 `let` 块。具体：找到 ShadowMap.kt 中的 entries 循环，将 `for ((gpuBuf, _) in obj.entries) {` 改成：
```kotlin
for (entry in obj.entries) { val gpuBuf = entry.buffer
```

- [ ] **Step 2: 修改 GeometryPass.kt**

找到：
```kotlin
for ((gpuBuf, texture) in obj.entries) {
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```

替换为：
```kotlin
for (entry in obj.entries) {
    val gpuBuf = entry.buffer
    val texture = entry.diffuseTexture
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```

- [ ] **Step 3: 修改 NormalPass.kt、WireframePass.kt、OutlinePass.kt**

这 3 个文件都只用 `gpuBuf`，将各自的：
```kotlin
for ((gpuBuf, _) in obj.entries) {
```
替换为：
```kotlin
for (entry in obj.entries) { val gpuBuf = entry.buffer
```

- [ ] **Step 4: 修改 PBRPass.kt（临时）**

在 Task 8 之前，先做最小改动保持编译。找到：
```kotlin
for ((gpuBuf, texture) in obj.entries) {
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    shader.setFloat("metallic", mat?.metallic ?: 0.0f)
    shader.setFloat("roughness", mat?.roughness ?: 0.5f)
    shader.setFloat("ao", mat?.ao ?: 1.0f)
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```
替换为：
```kotlin
for (entry in obj.entries) {
    val gpuBuf = entry.buffer
    val texture = entry.diffuseTexture
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    shader.setFloat("metallic", mat?.metallic ?: 0.0f)
    shader.setFloat("roughness", mat?.roughness ?: 0.5f)
    shader.setFloat("ao", mat?.ao ?: 1.0f)
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```

- [ ] **Step 5: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS，无编译错误。

- [ ] **Step 6: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/
git commit -m "refactor: update all entries callers to use MeshEntry"
```

---

## Task 5：GltfLoader.kt — 提取切线 + 完整 PBR 贴图路径

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt`

- [ ] **Step 1: 修改 processMesh() — 提取切线**

在 `processMesh()` 中，找到声明 texCoords buffer 的位置：
```kotlin
val texCoords: AIVector3D.Buffer? = aiMesh.mTextureCoords(0)
```

在其后添加：
```kotlin
val tangentBuf: AIVector3D.Buffer? = aiMesh.mTangents()
val bitangentBuf: AIVector3D.Buffer? = aiMesh.mBitangents()
```

然后在顶点循环内，找到：
```kotlin
vertices.add(Vertex(position = position, normal = normal, texCoords = uv))
```
替换为：
```kotlin
val tangent = if (tangentBuf != null && bitangentBuf != null && i < tangentBuf.limit()) {
    val t = tangentBuf[i]
    val b = bitangentBuf[i]
    val tVec = org.joml.Vector3f(t.x(), t.y(), t.z())
    val bVec = org.joml.Vector3f(b.x(), b.y(), b.z())
    // handedness: sign of triple product T×N·B
    val w = if (tVec.cross(normal, org.joml.Vector3f()).dot(bVec) < 0f) -1f else 1f
    floatArrayOf(t.x(), t.y(), t.z(), w)
} else floatArrayOf(1f, 0f, 0f, 1f)
vertices.add(Vertex(position = position, normal = normal, texCoords = uv, tangent = tangent))
```

- [ ] **Step 2: 修改 processMaterial() — 提取 normalMap、AO、emissive**

在 `processMaterial()` 中，找到现有的 `metallicRoughnessTex` 提取块（约第 235-251 行），将其替换为以下完整代码，同时修复嵌入纹理的 bug：

```kotlin
// MetallicRoughness texture (aiTextureType_DIFFUSE_ROUGHNESS or aiTextureType_UNKNOWN for glTF)
var metallicRoughnessTex: String? = null
val mrTexStr = AIString.calloc()
val mrFound = aiGetMaterialTexture(aiMat, aiTextureType_DIFFUSE_ROUGHNESS, 0, mrTexStr,
    null as IntBuffer?, null, null, null, null, null) == 0
        || aiGetMaterialTexture(aiMat, aiTextureType_UNKNOWN, 0, mrTexStr,
    null as IntBuffer?, null, null, null, null, null) == 0
if (mrFound) {
    val p = mrTexStr.dataString()
    if (p.isNotEmpty()) metallicRoughnessTex = if (p.startsWith("*")) embeddedTextures[p] else p
}
mrTexStr.free()

// Normal texture
var normalTex: String? = null
val normTexStr = AIString.calloc()
if (aiGetMaterialTexture(aiMat, aiTextureType_NORMALS, 0, normTexStr,
        null as IntBuffer?, null, null, null, null, null) == 0) {
    val p = normTexStr.dataString()
    if (p.isNotEmpty()) normalTex = if (p.startsWith("*")) embeddedTextures[p] else p
}
normTexStr.free()

// AO texture (aiTextureType_LIGHTMAP)
var aoTex: String? = null
val aoTexStr = AIString.calloc()
if (aiGetMaterialTexture(aiMat, aiTextureType_LIGHTMAP, 0, aoTexStr,
        null as IntBuffer?, null, null, null, null, null) == 0) {
    val p = aoTexStr.dataString()
    if (p.isNotEmpty()) aoTex = if (p.startsWith("*")) embeddedTextures[p] else p
}
aoTexStr.free()

// Emissive texture
var emissiveTex: String? = null
val emissiveTexStr = AIString.calloc()
if (aiGetMaterialTexture(aiMat, aiTextureType_EMISSIVE, 0, emissiveTexStr,
        null as IntBuffer?, null, null, null, null, null) == 0) {
    val p = emissiveTexStr.dataString()
    if (p.isNotEmpty()) emissiveTex = if (p.startsWith("*")) embeddedTextures[p] else p
}
emissiveTexStr.free()

// Emissive factor
var emissiveFactor = org.joml.Vector3f(1f, 1f, 1f)
val emissiveColor = AIColor4D.calloc()
if (aiGetMaterialColor(aiMat, AI_MATKEY_COLOR_EMISSIVE, aiTextureType_NONE, 0, emissiveColor) == 0) {
    emissiveFactor = org.joml.Vector3f(emissiveColor.r(), emissiveColor.g(), emissiveColor.b())
}
emissiveColor.free()
```

- [ ] **Step 3: 更新 processMaterial() 的 return 语句**

找到：
```kotlin
return com.bingbaihanji.fxgl3d.model.Material(
    diffuseColor = diffuseColor,
    diffuseTexturePath = texturePath,
    metallic = metallic,
    roughness = roughness,
    ao = 1.0f,
    metallicRoughnessTexturePath = metallicRoughnessTex,
)
```
替换为：
```kotlin
return com.bingbaihanji.fxgl3d.model.Material(
    diffuseColor = diffuseColor,
    diffuseTexturePath = texturePath,
    metallic = metallic,
    roughness = roughness,
    ao = 1.0f,
    metallicRoughnessTexturePath = metallicRoughnessTex,
    normalTexturePath = normalTex,
    aoTexturePath = aoTex,
    emissiveTexturePath = emissiveTex,
    emissiveFactor = emissiveFactor,
)
```

- [ ] **Step 4: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 5: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt
git commit -m "feat: extract tangents and full PBR textures in GltfLoader"
```

---

## Task 6：pbr.vert — 添加 TBN 矩阵输出

**Files:**
- Modify: `src/main/resources/shaders/pbr.vert`

- [ ] **Step 1: 替换 pbr.vert 完整内容**

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 2) in vec2 aTexCoord;
layout (location = 3) in vec4 aColor;
layout (location = 4) in vec4 aTangent;

out vec3 WorldPos;
out vec3 Normal;
out vec2 TexCoord;
out mat3 TBN;

uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
uniform float uPointSize;

void main() {
    vec4 worldPos = model * vec4(aPosition, 1.0);
    WorldPos = worldPos.xyz;

    mat3 normalMatrix = mat3(transpose(inverse(model)));
    vec3 N = normalize(normalMatrix * aNormal);
    vec3 T = normalize(normalMatrix * aTangent.xyz);
    T = normalize(T - dot(T, N) * N);  // Gram-Schmidt 正交化
    vec3 B = cross(N, T) * sign(aTangent.w);
    TBN = mat3(T, B, N);
    Normal = N;

    TexCoord = aTexCoord;
    gl_Position = projection * view * worldPos;
    gl_PointSize = uPointSize;
}
```

- [ ] **Step 2: 提交**

```
git add src/main/resources/shaders/pbr.vert
git commit -m "feat: add TBN matrix output to pbr.vert for normal mapping"
```

---

## Task 7：pbr.frag — 法线贴图 + PBR 纹理 + 修复直接光照

**Files:**
- Modify: `src/main/resources/shaders/pbr.frag`

- [ ] **Step 1: 替换 pbr.frag 完整内容**

```glsl
#version 330 core
in vec3 WorldPos;
in vec3 Normal;
in vec2 TexCoord;
in mat3 TBN;

out vec4 FragColor;

uniform vec3 camPos;
uniform vec3 baseColor;
uniform float metallic;
uniform float roughness;
uniform float ao;

// Directional lights
uniform vec4 dirDirections[4];
uniform vec4 dirColors[4];
uniform int numDirLights;
uniform vec4 dirCastsShadows[4];

// Point lights
uniform vec4 pointPositions[8];
uniform vec4 pointColors[8];
uniform int numPointLights;

// Ambient
uniform vec3 ambientColor;
uniform float ambientIntensity;
uniform float emissiveIntensity;

// Textures
uniform sampler2D diffuseTexture;
uniform int useTexture;

// IBL
uniform samplerCube irradianceMap;
uniform samplerCube prefilterMap;
uniform sampler2D brdfLUT;
uniform int useIBL;

// Shadow
uniform sampler2D shadowMap;
uniform mat4 lightSpaceMatrix;

// PBR textures (new)
uniform sampler2D normalMap;
uniform bool hasNormalMap;
uniform sampler2D metallicRoughnessMap;
uniform bool hasMetallicRoughnessMap;
uniform sampler2D aoMap;
uniform bool hasAoMap;
uniform sampler2D emissiveMap;
uniform bool hasEmissiveMap;
uniform vec3 emissiveFactor;

// Fog
uniform int fogMode;
uniform vec3 fogColor;
uniform float fogDensity;
uniform float fogHeightFalloff;

const float PI = 3.14159265359;

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float roughness) {
    return F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

float DistributionGGX(vec3 N, vec3 H, float r) {
    float a = r * r;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float denom = NdotH * NdotH * (a2 - 1.0) + 1.0;
    return a2 / (PI * denom * denom);
}

float GeometrySchlickGGX(float NdotV, float r) {
    float k = (r + 1.0) * (r + 1.0) / 8.0;
    return NdotV / (NdotV * (1.0 - k) + k);
}

float GeometrySmith(vec3 N, vec3 V, vec3 L, float r) {
    return GeometrySchlickGGX(max(dot(N, V), 0.0), r)
         * GeometrySchlickGGX(max(dot(N, L), 0.0), r);
}

float ShadowCalculation(vec4 fragPosLightSpace, vec3 N, vec3 L) {
    vec3 projCoords = fragPosLightSpace.xyz / fragPosLightSpace.w;
    projCoords = projCoords * 0.5 + 0.5;
    if (projCoords.z > 1.0) return 0.0;
    float bias = max(0.05 * (1.0 - dot(N, L)), 0.005);
    float shadow = 0.0;
    vec2 texelSize = 1.0 / textureSize(shadowMap, 0);
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float pcfDepth = texture(shadowMap, projCoords.xy + vec2(x, y) * texelSize).r;
            shadow += projCoords.z - bias > pcfDepth ? 1.0 : 0.0;
        }
    }
    return shadow / 9.0;
}

void main() {
    // ---- Normal (with optional normal map) ----
    vec3 N;
    if (hasNormalMap) {
        vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
        N = normalize(TBN * sampledN);
    } else {
        N = normalize(TBN[2]);
    }

    vec3 V = normalize(camPos - WorldPos);
    vec3 R = reflect(-V, N);

    // ---- Albedo ----
    vec3 albedo;
    if (useTexture == 1) {
        albedo = texture(diffuseTexture, TexCoord).rgb;
    } else {
        albedo = baseColor;
    }

    // ---- MetallicRoughness ----
    float mat_metallic  = metallic;
    float mat_roughness = roughness;
    if (hasMetallicRoughnessMap) {
        vec2 mr = texture(metallicRoughnessMap, TexCoord).gb;
        mat_roughness = clamp(mr.x, 0.04, 1.0);
        mat_metallic  = clamp(mr.y, 0.0,  1.0);
    }

    // ---- AO ----
    float mat_ao = hasAoMap ? texture(aoMap, TexCoord).r : ao;

    // ---- F0 ----
    vec3 F0 = mix(vec3(0.04), albedo, mat_metallic);

    // ---- Direct Lighting (full Cook-Torrance) ----
    vec3 Lo = vec3(0.0);
    for (int i = 0; i < numDirLights; i++) {
        vec3 L = normalize(-dirDirections[i].xyz);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        vec3 radiance = dirColors[i].rgb * dirColors[i].a;

        float D = DistributionGGX(N, H, mat_roughness);
        float G = GeometrySmith(N, V, L, mat_roughness);
        vec3  F = fresnelSchlick(max(dot(H, V), 0.0), F0);

        vec3 numerator = D * G * F;
        float denominator = 4.0 * max(dot(N, V), 0.0) * NdotL + 0.0001;
        vec3 specular = numerator / denominator;

        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);

        float shadow = 0.0;
        if (dirCastsShadows[i].x > 0.5) {
            vec4 fragPosLS = lightSpaceMatrix * vec4(WorldPos, 1.0);
            shadow = ShadowCalculation(fragPosLS, N, L);
        }

        Lo += (kD * albedo / PI + specular) * radiance * NdotL * (1.0 - shadow);
    }
    for (int i = 0; i < numPointLights; i++) {
        vec3 L = normalize(pointPositions[i].xyz - WorldPos);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        float dist = length(pointPositions[i].xyz - WorldPos);
        float attenuation = 1.0 / (dist * dist);
        vec3 radiance = pointColors[i].rgb * pointColors[i].a * attenuation;

        float D = DistributionGGX(N, H, mat_roughness);
        float G = GeometrySmith(N, V, L, mat_roughness);
        vec3  F = fresnelSchlick(max(dot(H, V), 0.0), F0);

        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        vec3 specular = (D * G * F) / (4.0 * max(dot(N, V), 0.0) * NdotL + 0.0001);

        Lo += (kD * albedo / PI + specular) * radiance * NdotL;
    }

    // ---- IBL or Ambient ----
    vec3 ambient;
    if (useIBL == 1) {
        vec3 F = fresnelSchlickRoughness(max(dot(N, V), 0.0), F0, mat_roughness);
        vec3 kD = (vec3(1.0) - F) * (1.0 - mat_metallic);
        vec3 irradiance = texture(irradianceMap, N).rgb;
        vec3 diffuse = irradiance * albedo;
        float MAX_REFLECTION_LOD = 4.0;
        vec3 prefilteredColor = textureLod(prefilterMap, R, mat_roughness * MAX_REFLECTION_LOD).rgb;
        vec2 envBRDF = texture(brdfLUT, vec2(max(dot(N, V), 0.0), mat_roughness)).rg;
        vec3 specular = prefilteredColor * (F * envBRDF.x + envBRDF.y);
        ambient = (kD * diffuse + specular) * mat_ao;
    } else {
        ambient = ambientColor * ambientIntensity * albedo * mat_ao;
    }

    // ---- Emissive ----
    vec3 emissive;
    if (hasEmissiveMap) {
        emissive = texture(emissiveMap, TexCoord).rgb * emissiveFactor;
    } else {
        emissive = albedo * emissiveIntensity;
    }

    vec3 color = ambient + Lo + emissive;

    // ---- Fog ----
    if (fogMode == 1) {
        float dist = length(camPos - WorldPos);
        float fogFactor = exp(-dist * fogDensity);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    } else if (fogMode == 2) {
        float dist = length(camPos - WorldPos);
        float heightFactor = exp(-WorldPos.y * fogHeightFalloff);
        float fogFactor = exp(-dist * fogDensity * heightFactor);
        color = mix(fogColor, color, clamp(fogFactor, 0.0, 1.0));
    }

    color = pow(color, vec3(1.0 / 2.2));
    FragColor = vec4(color, 1.0);
}
```

- [ ] **Step 2: 提交**

```
git add src/main/resources/shaders/pbr.frag
git commit -m "feat: add normal map + PBR textures + full Cook-Torrance specular to pbr.frag"
```

---

## Task 8：PBRPass.kt — 绑定新增 PBR 纹理

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt`

- [ ] **Step 1: 更新 render() 方法中的 per-object 纹理绑定**

在 PBRPass.kt 的 `for (entry in obj.entries)` 循环内，找到：
```kotlin
for (entry in obj.entries) {
    val gpuBuf = entry.buffer
    val texture = entry.diffuseTexture
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    shader.setFloat("metallic", mat?.metallic ?: 0.0f)
    shader.setFloat("roughness", mat?.roughness ?: 0.5f)
    shader.setFloat("ao", mat?.ao ?: 1.0f)
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```
替换为：
```kotlin
for (entry in obj.entries) {
    val gpuBuf = entry.buffer

    // Diffuse (unit 0)
    if (cfg.showTexture && entry.diffuseTexture != null) {
        shader.setInt("useTexture", 1)
        entry.diffuseTexture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, dummyTex2D)
    }

    // Normal map (unit 6)
    val hasNormal = entry.normalTexture != null
    shader.setInt("hasNormalMap", if (hasNormal) 1 else 0)
    glActiveTexture(GL_TEXTURE6)
    glBindTexture(GL_TEXTURE_2D, entry.normalTexture?.id ?: dummyTex2D)
    shader.setInt("normalMap", 6)

    // MetallicRoughness (unit 7)
    val hasMR = entry.metallicRoughnessTexture != null
    shader.setInt("hasMetallicRoughnessMap", if (hasMR) 1 else 0)
    glActiveTexture(GL_TEXTURE7)
    glBindTexture(GL_TEXTURE_2D, entry.metallicRoughnessTexture?.id ?: dummyTex2D)
    shader.setInt("metallicRoughnessMap", 7)

    // AO (unit 8)
    val hasAo = entry.aoTexture != null
    shader.setInt("hasAoMap", if (hasAo) 1 else 0)
    glActiveTexture(GL_TEXTURE8)
    glBindTexture(GL_TEXTURE_2D, entry.aoTexture?.id ?: dummyTex2D)
    shader.setInt("aoMap", 8)

    // Emissive (unit 9)
    val hasEmissive = entry.emissiveTexture != null
    shader.setInt("hasEmissiveMap", if (hasEmissive) 1 else 0)
    glActiveTexture(GL_TEXTURE9)
    glBindTexture(GL_TEXTURE_2D, entry.emissiveTexture?.id ?: dummyTex2D)
    shader.setInt("emissiveMap", 9)

    // Emissive factor from material
    val ef = mat?.emissiveFactor ?: org.joml.Vector3f(1f, 1f, 1f)
    shader.setVec3("emissiveFactor", ef.x, ef.y, ef.z)

    // PBR scalar params (fallback when no texture)
    shader.setFloat("metallic", mat?.metallic ?: 0.0f)
    shader.setFloat("roughness", mat?.roughness ?: 0.5f)
    shader.setFloat("ao", mat?.ao ?: 1.0f)

    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
glActiveTexture(GL_TEXTURE0)
```

注意：`entry.normalTexture?.id` 需要 `Texture.id` 为 public。如果编译报错，检查 `Texture.kt` 中 `id` 字段的可见性，确保是 `val id: Int`（public）。

- [ ] **Step 2: 在着色器 uniform 中，将 boolean 改为 int（GLSL 3.3 via setInt）**

在 pbr.frag 中用了 `uniform bool hasNormalMap`。GLSL 3.3 支持 bool uniform，但 LWJGL 通过 `glUniform1i(loc, 1/0)` 设置。`ShaderManager.setInt()` 实际上调用 `glUniform1i`，所以两者兼容。编译后若有 uniform type 警告，可将 frag 中的 `uniform bool` 改为 `uniform int` 并将判断 `if (hasNormalMap)` 改为 `if (hasNormalMap != 0)`。

- [ ] **Step 3: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 4: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/PBRPass.kt
git commit -m "feat: bind normalMap/metallicRoughness/AO/emissive textures in PBRPass"
```

---

## Task 9：phong_multi_light — 添加法线贴图支持

**Files:**
- Modify: `src/main/resources/shaders/phong_multi_light.vert`
- Modify: `src/main/resources/shaders/phong_multi_light.frag`

- [ ] **Step 1: 替换 phong_multi_light.vert**

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;
layout (location = 2) in vec2 aTexCoord;
layout (location = 3) in vec4 aColor;
layout (location = 4) in vec4 aTangent;

out vec3 Normal;
out vec2 TexCoord;
out vec4 VertColor;
out mat3 TBN;

uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;
uniform float uPointSize;

void main() {
    vec4 worldPos = model * vec4(aPosition, 1.0);
    mat3 normalMatrix = mat3(transpose(inverse(model)));
    vec3 N = normalize(normalMatrix * aNormal);
    vec3 T = normalize(normalMatrix * aTangent.xyz);
    T = normalize(T - dot(T, N) * N);
    vec3 B = cross(N, T) * sign(aTangent.w);
    TBN = mat3(T, B, N);
    Normal = N;
    TexCoord = aTexCoord;
    VertColor = aColor;
    gl_Position = projection * view * worldPos;
    gl_PointSize = uPointSize;
}
```

- [ ] **Step 2: 替换 phong_multi_light.frag**

找到现有 frag 中的法线计算（`vec3 norm = normalize(Normal);`），添加法线贴图分支。找到 frag 文件头部 uniform 列表，在 `uniform sampler2D diffuseTexture;` 下方添加：

```glsl
uniform sampler2D normalMap;
uniform int hasNormalMap;
```

然后找到：
```glsl
vec3 norm = normalize(Normal);
```
（或等价的法线计算行），替换为：
```glsl
vec3 norm;
if (hasNormalMap != 0) {
    vec3 sampledN = texture(normalMap, TexCoord).rgb * 2.0 - 1.0;
    norm = normalize(TBN * sampledN);
} else {
    norm = normalize(TBN[2]);
}
```

如果 frag 中没有 `in mat3 TBN;`，在输入变量声明部分添加：
```glsl
in mat3 TBN;
```

- [ ] **Step 3: 提交**

```
git add src/main/resources/shaders/phong_multi_light.vert
git add src/main/resources/shaders/phong_multi_light.frag
git commit -m "feat: add normal map support to phong_multi_light shaders"
```

---

## Task 10：PostProcessPipeline.kt — 添加 MSAA FBO

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`

- [ ] **Step 1: 在 PostProcessPipeline 类中添加 MSAA 相关成员和方法**

在类顶部的字段声明区（`fboA`, `fboB` 等同级），添加：
```kotlin
private var msaaSamples = 0
private var _msaaFBO = 0
private var msaaColorRBO = 0
private var msaaDepthRBO = 0
/** 当 msaaSamples > 0 时返回 MSAA FBO，否则返回 sceneFBO（供 Renderer 使用） */
val msaaFBO: Int get() = if (_msaaFBO != 0) _msaaFBO else fboA
```

- [ ] **Step 2: 添加 buildMsaaFbo() 和 resolveToSceneFbo() 方法**

在 `createResources()` 前添加：
```kotlin
private fun buildMsaaFbo(w: Int, h: Int, samples: Int) {
    disposeMsaaResources()
    msaaSamples = samples
    _msaaFBO = glGenFramebuffers()
    glBindFramebuffer(GL_FRAMEBUFFER, _msaaFBO)

    msaaColorRBO = glGenRenderbuffers()
    glBindRenderbuffer(GL_RENDERBUFFER, msaaColorRBO)
    glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA16F, w, h)
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, msaaColorRBO)

    msaaDepthRBO = glGenRenderbuffers()
    glBindRenderbuffer(GL_RENDERBUFFER, msaaDepthRBO)
    glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH24_STENCIL8, w, h)
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, msaaDepthRBO)

    val status = glCheckFramebufferStatus(GL_FRAMEBUFFER)
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        logger.error("MSAA FBO incomplete: 0x{}", status.toString(16))
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
}

fun resolveToSceneFbo(w: Int, h: Int) {
    glBindFramebuffer(GL_READ_FRAMEBUFFER, _msaaFBO)
    glBindFramebuffer(GL_DRAW_FRAMEBUFFER, fboA)  // fboA == sceneFBO
    glBlitFramebuffer(0, 0, w, h, 0, 0, w, h,
        GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT, GL_NEAREST)
    glBindFramebuffer(GL_FRAMEBUFFER, 0)
}

private fun disposeMsaaResources() {
    if (_msaaFBO != 0) { glDeleteFramebuffers(_msaaFBO); _msaaFBO = 0 }
    if (msaaColorRBO != 0) { glDeleteRenderbuffers(msaaColorRBO); msaaColorRBO = 0 }
    if (msaaDepthRBO != 0) { glDeleteRenderbuffers(msaaDepthRBO); msaaDepthRBO = 0 }
    msaaSamples = 0
}
```

- [ ] **Step 3: 在 init() 中初始化 MSAA FBO**

找到 `init()` 方法：
```kotlin
fun init() {
    ScreenQuad.init()
    createResources()
}
```
替换为：
```kotlin
fun init() {
    ScreenQuad.init()
    createResources()
    val samples = Config.render.msaaSamples
    if (samples > 0) buildMsaaFbo(width, height, samples)
}
```

- [ ] **Step 4: 在 resize() 中重建 MSAA FBO**

找到 `resize()` 方法：
```kotlin
fun resize(w: Int, h: Int) {
    if (w == width && h == height) return
    width = w; height = h
    disposeResources()
    createResources()
}
```
替换为：
```kotlin
fun resize(w: Int, h: Int) {
    if (w == width && h == height) return
    width = w; height = h
    disposeResources()
    createResources()
    val samples = Config.render.msaaSamples
    if (samples > 0) buildMsaaFbo(w, h, samples)
}
```

- [ ] **Step 5: 在 dispose() 中释放 MSAA 资源**

找到：
```kotlin
override fun dispose() {
    effects.forEach { it.dispose() }; effects.clear()
    disposeResources()
}
```
替换为：
```kotlin
override fun dispose() {
    effects.forEach { it.dispose() }; effects.clear()
    disposeMsaaResources()
    disposeResources()
}
```

- [ ] **Step 6: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 7: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt
git commit -m "feat: add MSAA FBO to PostProcessPipeline with resolve support"
```

---

## Task 11：Config.kt + Renderer.kt — 启用后处理 + MSAA

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 修改 Config.kt — 添加 msaaSamples，启用 postProcessing**

找到：
```kotlin
var usePBR: Boolean = false,
var postProcessing: Boolean = false,
```
替换为：
```kotlin
var usePBR: Boolean = false,
var postProcessing: Boolean = true,
var msaaSamples: Int = 4,   // 0=关闭, 2, 4, 8
```

- [ ] **Step 2: 修改 Renderer.kt — 启用后处理特效 + 使用 MSAA FBO**

找到 `init()` 中的注释掉的特效块：
```kotlin
// postPipeline.addEffect(SSAOEffect().apply { init() })
// postPipeline.addEffect(BloomEffect().apply { init() })
// postPipeline.addEffect(FXAAEffect().apply { init() })
// postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```
替换为：
```kotlin
postPipeline.addEffect(SSAOEffect().apply { init() })
postPipeline.addEffect(BloomEffect().apply { init() })
postPipeline.addEffect(FXAAEffect().apply { init() })
postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```

（MSAA FBO 已在 `postPipeline.init()` 中自动初始化，无需额外调用。）

找到 `render()` 中：
```kotlin
if (Config.render.postProcessing) {
    glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.sceneFBO)
}
```
替换为：
```kotlin
if (Config.render.postProcessing) {
    glBindFramebuffer(GL_FRAMEBUFFER, postPipeline.msaaFBO)
}
```

在 `render()` 的 `// Restore full viewport` 注释之前（即所有渲染通道结束后、post-processing 之前），添加：
```kotlin
// Resolve MSAA → sceneFBO (needed before post-processing reads the texture)
if (Config.render.postProcessing && Config.render.msaaSamples > 0) {
    postPipeline.resolveToSceneFbo(viewportW, viewportH)
}
```

- [ ] **Step 3: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 4: 提交**

```
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git commit -m "feat: enable post-processing by default, add MSAA 4x integration"
```

---

## Task 12：Dual Kawase Bloom — 新建着色器 + 重写 BloomEffect.kt

**Files:**
- Create: `src/main/resources/shaders/bloom_downsample.frag`
- Create: `src/main/resources/shaders/bloom_upsample.frag`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/BloomEffect.kt`

这个任务也需要新建对应的 `.vert` 文件。查看现有 `bloom_extract.frag` 对应的 `.vert`。

- [ ] **Step 1: 确认复用 post.vert**

```
dir src\main\resources\shaders\post.vert
```

如果 `post.vert` 存在，`bloom_downsample` 和 `bloom_upsample` 可以复用它（ShaderManager 会按名称查找 `bloom_downsample.vert`）。因此需要：
- `bloom_downsample.vert` 与 `post.vert` 相同内容
- `bloom_upsample.vert` 与 `post.vert` 相同内容

查看 `post.vert` 内容：
```
type src\main\resources\shaders\post.vert
```

- [ ] **Step 2: 创建 bloom_downsample.vert（与 post.vert 相同）**

```
copy src\main\resources\shaders\post.vert src\main\resources\shaders\bloom_downsample.vert
copy src\main\resources\shaders\post.vert src\main\resources\shaders\bloom_upsample.vert
```

- [ ] **Step 3: 创建 bloom_downsample.frag**

```glsl
#version 330 core
in vec2 TexCoord;
out vec4 fragColor;

uniform sampler2D srcTexture;
uniform vec2 srcTexelSize;

void main() {
    vec2 uv = TexCoord;
    vec2 ts = srcTexelSize;

    vec3 a = texture(srcTexture, uv + vec2(-2.0,-2.0)*ts).rgb;
    vec3 b = texture(srcTexture, uv + vec2( 0.0,-2.0)*ts).rgb;
    vec3 c = texture(srcTexture, uv + vec2( 2.0,-2.0)*ts).rgb;
    vec3 d = texture(srcTexture, uv + vec2(-1.0,-1.0)*ts).rgb;
    vec3 e = texture(srcTexture, uv                    ).rgb;
    vec3 f = texture(srcTexture, uv + vec2( 1.0,-1.0)*ts).rgb;
    vec3 g = texture(srcTexture, uv + vec2(-2.0, 0.0)*ts).rgb;
    vec3 h = texture(srcTexture, uv + vec2(-1.0, 1.0)*ts).rgb;
    vec3 i = texture(srcTexture, uv + vec2( 0.0, 2.0)*ts).rgb;
    vec3 j = texture(srcTexture, uv + vec2( 1.0, 1.0)*ts).rgb;
    vec3 k = texture(srcTexture, uv + vec2( 2.0, 0.0)*ts).rgb;
    vec3 l = texture(srcTexture, uv + vec2(-2.0, 2.0)*ts).rgb;
    vec3 m = texture(srcTexture, uv + vec2( 2.0, 2.0)*ts).rgb;

    // 5 weighted groups (UE4 method, reduces flickering)
    vec3 color =
        e * 0.125 +
        (a + c + l + m) * 0.03125 +
        (b + g + k + i) * 0.0625 +
        (d + f + h + j) * 0.0625;

    fragColor = vec4(color, 1.0);
}
```

- [ ] **Step 4: 创建 bloom_upsample.frag**

```glsl
#version 330 core
in vec2 TexCoord;
out vec4 fragColor;

uniform sampler2D srcTexture;
uniform vec2 srcTexelSize;
uniform float filterRadius;

void main() {
    vec2 ts = srcTexelSize * filterRadius;
    vec2 uv = TexCoord;

    vec3 a = texture(srcTexture, uv + vec2(-1.0, 1.0)*ts).rgb;
    vec3 b = texture(srcTexture, uv + vec2( 0.0, 1.0)*ts).rgb;
    vec3 c = texture(srcTexture, uv + vec2( 1.0, 1.0)*ts).rgb;
    vec3 d = texture(srcTexture, uv + vec2(-1.0, 0.0)*ts).rgb;
    vec3 e = texture(srcTexture, uv                    ).rgb;
    vec3 f = texture(srcTexture, uv + vec2( 1.0, 0.0)*ts).rgb;
    vec3 g = texture(srcTexture, uv + vec2(-1.0,-1.0)*ts).rgb;
    vec3 h = texture(srcTexture, uv + vec2( 0.0,-1.0)*ts).rgb;
    vec3 i = texture(srcTexture, uv + vec2( 1.0,-1.0)*ts).rgb;

    // 3x3 tent filter
    vec3 color = (a + c + g + i) * 1.0
               + (b + d + f + h) * 2.0
               + e * 4.0;
    color /= 16.0;

    fragColor = vec4(color, 1.0);
}
```

- [ ] **Step 5: 重写 BloomEffect.kt**

```kotlin
package com.bingbaihanji.fxgl3d.renderer.post

import com.bingbaihanji.fxgl3d.graphics.ScreenQuad
import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import org.lwjgl.opengl.GL30.*

/** Dual Kawase Bloom：亮度提取 → 4 级降采样链 → 4 级升采样链 → 合成 */
class BloomEffect(
    private val threshold: Float = 1.0f,
    private val intensity: Float = 0.5f,
    private val filterRadius: Float = 1.0f,
) : PostProcessEffect {
    private val extractShader    by lazy { ShaderManager.get("bloom_extract") }
    private val downsampleShader by lazy { ShaderManager.get("bloom_downsample") }
    private val upsampleShader   by lazy { ShaderManager.get("bloom_upsample") }
    private val compositeShader  by lazy { ShaderManager.get("bloom_composite") }

    private val NUM_LEVELS = 4

    // Mip chain FBOs and textures (index 0 = half-res, ..., 3 = 1/16 res)
    private val mipFBOs = IntArray(NUM_LEVELS)
    private val mipTexs = IntArray(NUM_LEVELS)
    private val mipW    = IntArray(NUM_LEVELS)
    private val mipH    = IntArray(NUM_LEVELS)

    // Extract FBO (half-res bright pixels)
    private var extractFBO = 0
    private var extractTex = 0

    private var currentW = 0
    private var currentH = 0

    fun init(w: Int = 800, h: Int = 600) {
        ScreenQuad.init()
        resize(w, h)
    }

    private fun resize(w: Int, h: Int) {
        if (w == currentW && h == currentH) return
        disposeResources()
        currentW = w; currentH = h

        // Extract FBO (half-res)
        extractTex = createColorTex(w, h)
        extractFBO = createFBO(extractTex)

        // Mip chain (each level is half the previous)
        var mw = w / 2; var mh = h / 2
        for (i in 0 until NUM_LEVELS) {
            mw = maxOf(mw, 1); mh = maxOf(mh, 1)
            mipW[i] = mw; mipH[i] = mh
            mipTexs[i] = createColorTex(mw, mh)
            mipFBOs[i] = createFBO(mipTexs[i])
            mw /= 2; mh /= 2
        }
    }

    override fun apply(sourceTexture: Int, targetFBO: Int, width: Int, height: Int) {
        resize(width, height)
        glDisable(GL_DEPTH_TEST)

        // 1. Extract bright pixels → extractFBO
        glBindFramebuffer(GL_FRAMEBUFFER, extractFBO)
        glViewport(0, 0, currentW, currentH)
        extractShader.use()
        extractShader.setInt("source", 0)
        extractShader.setFloat("threshold", threshold)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        ScreenQuad.draw()

        // 2. Downsample chain: extractTex → mip[0] → ... → mip[3]
        downsampleShader.use()
        downsampleShader.setInt("srcTexture", 0)
        var prevTex = extractTex
        var prevW = currentW; var prevH = currentH
        for (i in 0 until NUM_LEVELS) {
            glBindFramebuffer(GL_FRAMEBUFFER, mipFBOs[i])
            glViewport(0, 0, mipW[i], mipH[i])
            downsampleShader.setFloat2("srcTexelSize", 1f / prevW.toFloat(), 1f / prevH.toFloat())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, prevTex)
            ScreenQuad.draw()
            prevTex = mipTexs[i]; prevW = mipW[i]; prevH = mipH[i]
        }

        // 3. Upsample chain: mip[3] → ... → mip[0]
        upsampleShader.use()
        upsampleShader.setInt("srcTexture", 0)
        upsampleShader.setFloat("filterRadius", filterRadius)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE)
        for (i in NUM_LEVELS - 1 downTo 1) {
            glBindFramebuffer(GL_FRAMEBUFFER, mipFBOs[i - 1])
            glViewport(0, 0, mipW[i - 1], mipH[i - 1])
            upsampleShader.setFloat2("srcTexelSize", 1f / mipW[i].toFloat(), 1f / mipH[i].toFloat())
            glActiveTexture(GL_TEXTURE0)
            glBindTexture(GL_TEXTURE_2D, mipTexs[i])
            ScreenQuad.draw()
        }
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glDisable(GL_BLEND)

        // 4. Composite: source + mip[0] → targetFBO
        glBindFramebuffer(GL_FRAMEBUFFER, targetFBO)
        glViewport(0, 0, width, height)
        compositeShader.use()
        compositeShader.setInt("scene", 0)
        compositeShader.setInt("bloom", 1)
        compositeShader.setFloat("intensity", intensity)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, sourceTexture)
        glActiveTexture(GL_TEXTURE1)
        glBindTexture(GL_TEXTURE_2D, mipTexs[0])
        ScreenQuad.draw()

        glEnable(GL_DEPTH_TEST)
        glActiveTexture(GL_TEXTURE0)
    }

    private fun createColorTex(w: Int, h: Int): Int {
        val tex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, tex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        return tex
    }

    private fun createFBO(tex: Int): Int {
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        return fbo
    }

    private fun disposeResources() {
        if (extractFBO != 0) { glDeleteFramebuffers(extractFBO); extractFBO = 0 }
        if (extractTex != 0) { glDeleteTextures(extractTex); extractTex = 0 }
        for (i in 0 until NUM_LEVELS) {
            if (mipFBOs[i] != 0) { glDeleteFramebuffers(mipFBOs[i]); mipFBOs[i] = 0 }
            if (mipTexs[i] != 0) { glDeleteTextures(mipTexs[i]); mipTexs[i] = 0 }
        }
        currentW = 0; currentH = 0
    }

    override fun dispose() { disposeResources() }
}
```

注意：`ShaderProgram.setFloat2()` 方法需要检查是否存在。若 `ShaderManager.get("bloom_downsample")` 返回的 `ShaderProgram` 没有 `setFloat2()`，请改用：
```kotlin
glUniform2f(downsampleShader.getUniform("srcTexelSize"), 1f / prevW.toFloat(), 1f / prevH.toFloat())
```

- [ ] **Step 6: 检查 ShaderProgram 是否有 setFloat2 或 setVec2**

```
grep -n "fun set" src\main\kotlin\com\bingbaihanji\fxgl3d\renderer\ShaderManager.kt
```

根据结果选择正确的方法名。

- [ ] **Step 7: 编译验证**

```
mvn compile
```

预期：BUILD SUCCESS。

- [ ] **Step 8: 提交**

```
git add src/main/resources/shaders/bloom_downsample.frag
git add src/main/resources/shaders/bloom_downsample.vert
git add src/main/resources/shaders/bloom_upsample.frag
git add src/main/resources/shaders/bloom_upsample.vert
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/BloomEffect.kt
git commit -m "feat: replace Gaussian bloom with Dual Kawase 4-level mip chain"
```

---

## Task 13：全量验证

- [ ] **Step 1: 运行全量测试**

```
mvn test
```

预期：BUILD SUCCESS，所有测试通过。

- [ ] **Step 2: 编译打包**

```
mvn package
```

预期：BUILD SUCCESS，生成 JAR。

- [ ] **Step 3: 运行应用，加载含法线贴图的 glTF 模型（如 DamagedHelmet.glb）**

启动应用，加载测试模型，视觉验证：
1. 法线贴图：金属表面有凹凸细节，对比 `showNormals` 开关
2. PBR 纹理：金属/粗糙区域随贴图变化
3. MSAA：边缘无锯齿（可在 Config 中对比 msaaSamples=0 vs 4）
4. Bloom：高自发光区域有扩散光晕
5. SSAO：模型接触处有接触阴影

- [ ] **Step 4: 加载 OBJ/PLY/STL 等非 glTF 模型，确认无回归**

无切线数据的模型使用默认切线 `(1,0,0,1)`，法线贴图回退到顶点法线，正常显示。

- [ ] **Step 5: 最终提交**

```
git add -A
git commit -m "chore: rendering quality upgrade complete - normal maps, PBR textures, MSAA 4x, Dual Kawase Bloom"
```
