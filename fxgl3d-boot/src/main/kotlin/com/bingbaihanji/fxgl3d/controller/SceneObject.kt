package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.graphics.Texture
import com.bingbaihanji.fxgl3d.graphics.TextureCache
import com.bingbaihanji.fxgl3d.graphics.VertexLayout
import com.bingbaihanji.fxgl3d.model.AnimationClip
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Transform
import com.bingbaihanji.fxgl3d.util.Disposable
import org.joml.Vector3f
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.slf4j.LoggerFactory
import java.util.*


private val logger = LoggerFactory.getLogger(SceneObject::class.java)

/** 一个网格的 GPU 渲染条目：缓冲区 + 最多 9 种纹理 + 路径 + 材质快照 */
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
    // LOD
    var lodBuffers: List<GPUBuffer>? = null,  // LOD1, LOD2 …（null = 无 LOD）
    var activeLOD: Int = 0,
    // 在 model.meshes 中的原始下标（蒙皮回写时与模型顶点对齐用）
    var meshIndex: Int = -1,
) {
    fun getActiveBuffer(): GPUBuffer =
        if (activeLOD > 0 && lodBuffers != null) {
            lodBuffers!![minOf(activeLOD - 1, lodBuffers!!.size - 1)]
        } else buffer
}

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
    var persistentId: String = UUID.randomUUID().toString()
    var pickId: Int = 0

    @Volatile
    var gpuReady: Boolean = false
        private set
    var materialOverride: Boolean = false
    var sourceDir: String? = null  // model file's parent directory for resolving relative texture paths
    var sourcePath: String? = null  // absolute model file path for project reload
    var skinningData: com.bingbaihanji.fxgl3d.model.SkinningData? = null
    var animations: List<AnimationClip> = emptyList()

    private val meshEntries = mutableListOf<MeshEntry>()
    val entries: List<MeshEntry> get() = meshEntries

    var boundingBoxVao: Int = 0
        private set
    private var boundingBoxVbo: Int = 0

    @Volatile
    var needsGpuUpload: Boolean = true
        private set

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
        // 原始网格引用（用于 LOD 生成）
        val sourceMesh: com.bingbaihanji.fxgl3d.model.Mesh? = null,
        // 在 model.meshes 中的下标（空网格会被跳过，entry 顺序不等于 mesh 顺序）
        val meshIndex: Int = -1,
    )

    private val pendingMeshes = mutableListOf<PendingMesh>()

    /** 准备顶点和索引数据到 CPU 缓冲区，待渲染循环上传至 GPU */
    fun prepareGPUData() {
        pendingMeshes.clear()
        for ((meshIndex, mesh) in model.meshes.withIndex()) {
            if (mesh.vertices.isEmpty()) continue
            val vertData = packVertexData(mesh.vertices)
            val idxData = packIndexData(mesh.indices)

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

            pendingMeshes.add(
                PendingMesh(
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
                    sourceMesh = mesh,
                    meshIndex = meshIndex,
                )
            )
        }
        needsGpuUpload = true
    }

    /** 一级 LOD 的 CPU 端数据；vertData 为 null 表示与主缓冲区共享顶点（点云仅换索引） */
    class LodLevelData(
        val vertData: java.nio.FloatBuffer?,
        val idxData: java.nio.IntBuffer,
        val vertexCount: Int,
        val indexCount: Int,
    )

    @Volatile
    private var disposed = false

    /** 标准 16-float 顶点布局（pos3+norm3+uv2+color4+tangent4） */
    private fun vertexLayout() = VertexLayout().withStride(16)
        .addAttribute(0, 3)  // position
        .addAttribute(1, 3)  // normal
        .addAttribute(2, 2)  // texCoord
        .addAttribute(3, 4)  // color
        .addAttribute(4, 4)  // tangent

    /** 在 GL 线程把后台生成的 LOD 数据挂到对应 MeshEntry 上（已有 LOD 的 entry 跳过） */
    fun attachLodBuffers(data: Map<Int, List<LodLevelData>>) {
        if (disposed) return
        for (entry in meshEntries) {
            val levels = data[entry.meshIndex] ?: continue
            if (entry.lodBuffers != null || levels.isEmpty()) continue
            entry.lodBuffers = levels.map { lvl ->
                if (lvl.vertData != null) {
                    GPUBuffer(lvl.vertexCount, lvl.indexCount, entry.buffer.renderMode).also {
                        it.uploadVertexData(lvl.vertData, vertexLayout())
                        it.uploadIndexData(lvl.idxData)
                    }
                } else {
                    // 点云 LOD：与主缓冲区共享顶点 VBO，仅上传索引
                    GPUBuffer(
                        entry.buffer.vertexCount, lvl.indexCount, entry.buffer.renderMode,
                        sharedVbo = entry.buffer.vbo
                    ).also {
                        it.attachSharedVertexData(vertexLayout())
                        it.uploadIndexData(lvl.idxData)
                    }
                }
            }
        }
    }

    /** 释放 mesh entry 持有的 GPU 资源（纹理走引用计数缓存） */
    private fun disposeEntry(e: MeshEntry) {
        e.buffer.dispose()
        e.lodBuffers?.forEach { it.dispose() }
        TextureCache.release(e.diffuseTexture); TextureCache.release(e.normalTexture)
        TextureCache.release(e.metallicRoughnessTexture); TextureCache.release(e.aoTexture)
        TextureCache.release(e.emissiveTexture)
        TextureCache.release(e.specularTexture); TextureCache.release(e.opacityTexture)
        TextureCache.release(e.roughnessTexture); TextureCache.release(e.metallicTexture)
    }

    /** 将待处理的网格数据上传至 OpenGL GPU 缓冲区并加载纹理 */
    fun uploadToGPU() {
        if (!needsGpuUpload) return
        meshEntries.forEach { disposeEntry(it) }
        meshEntries.clear()

        for (pm in pendingMeshes) {
            val buf = GPUBuffer(pm.vertexCount, pm.indexCount, pm.renderMode)
            buf.uploadVertexData(pm.vertData, vertexLayout())
            buf.uploadIndexData(pm.idxData)

            fun loadTex(path: String?): Texture? =
                if (!path.isNullOrBlank()) TextureCache.acquire(path, sRGB = true) else null

            fun loadTexLinear(path: String?): Texture? =
                if (!path.isNullOrBlank()) TextureCache.acquire(path, sRGB = false) else null

            val diffTex = loadTex(pm.texturePath)
            val normTex = loadTexLinear(pm.normalTexturePath)
            val mrTex = loadTexLinear(pm.metallicRoughnessTexturePath)
            val aoTex = loadTexLinear(pm.aoTexturePath)
            val emisTex = loadTex(pm.emissiveTexturePath)
            val specTex = loadTex(pm.specularTexturePath)        // 镜面颜色 → sRGB
            val opacTex = loadTexLinear(pm.opacityTexturePath)   // 灰度 → linear
            val rouTex = loadTexLinear(pm.roughnessTexturePath)
            val metTex = loadTexLinear(pm.metallicTexturePath)
            val entry = MeshEntry(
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
                meshIndex = pm.meshIndex,
            )
            meshEntries.add(entry)

            // LOD generation is intentionally not performed on the GL upload path.
            // Generating QEM meshes here blocks the render thread on large models.
        }

        pendingMeshes.clear()
        buildBoundingBoxVAO()
        needsGpuUpload = false
        gpuReady = true
    }

    // 蒙皮回写用的可复用 direct buffer（避免每帧分配 native 内存）
    private var skinBuffer: java.nio.FloatBuffer? = null

    /** Update GPU vertex buffer with skinned positions/normals */
    fun skinAndUpdateGPU(
        boneMatrices: Array<org.joml.Matrix4f>,
        skinData: com.bingbaihanji.fxgl3d.model.SkinningData
    ) {
        val (skinnedPos, skinnedNrm) = skinData.skin(boneMatrices)
        var vertOffset = 0
        for (entry in meshEntries) {
            val vCount = entry.buffer.vertexCount
            val needed = vCount * 16
            var newVertData = skinBuffer
            if (newVertData == null || newVertData.capacity() < needed) {
                newVertData = org.lwjgl.BufferUtils.createFloatBuffer(needed)
                skinBuffer = newVertData
            }
            newVertData.clear()
            // entry 顺序不对应 model.meshes（空网格被跳过），必须用记录的原始下标
            val meshVerts = model.meshes.getOrNull(entry.meshIndex)?.vertices ?: emptyList()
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
        if (boundingBoxVbo != 0) glDeleteBuffers(boundingBoxVbo)
        boundingBoxVao = glGenVertexArrays()
        boundingBoxVbo = glGenBuffers()
        glBindVertexArray(boundingBoxVao)
        glBindBuffer(GL_ARRAY_BUFFER, boundingBoxVbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 3 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glBindVertexArray(0)
    }

    override fun dispose() {
        disposed = true
        skinBuffer = null
        meshEntries.forEach { disposeEntry(it) }
        meshEntries.clear()
        if (boundingBoxVao != 0) {
            glDeleteVertexArrays(boundingBoxVao)
            boundingBoxVao = 0
        }
        if (boundingBoxVbo != 0) {
            glDeleteBuffers(boundingBoxVbo)
            boundingBoxVbo = 0
        }
    }

    companion object {
        /** 把顶点列表打包成 16-float/顶点 的 direct FloatBuffer（pos3+norm3+uv2+color4+tangent4） */
        fun packVertexData(vertices: List<com.bingbaihanji.fxgl3d.model.Vertex>): java.nio.FloatBuffer {
            val vertexSize = 3 + 3 + 2 + 4 + 4
            val vertData = BufferUtils.createFloatBuffer(vertices.size * vertexSize)
            for (v in vertices) {
                vertData.put(v.position.x).put(v.position.y).put(v.position.z)
                vertData.put(v.normal.x).put(v.normal.y).put(v.normal.z)
                vertData.put(v.texCoords[0]).put(v.texCoords[1])
                val c = v.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                vertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
                vertData.put(v.tangent[0]).put(v.tangent[1]).put(v.tangent[2]).put(v.tangent[3])
            }
            vertData.flip()
            return vertData
        }

        /** 把索引列表打包成 direct IntBuffer */
        fun packIndexData(indices: List<Int>): java.nio.IntBuffer {
            val idxData = BufferUtils.createIntBuffer(indices.size)
            indices.forEach { idxData.put(it) }
            idxData.flip()
            return idxData
        }
    }
}
