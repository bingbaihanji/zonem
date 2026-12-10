package com.bingbaihanji.zonem.core

import com.bingbaihanji.zonem.api.structure.MaterialData
import com.bingbaihanji.zonem.api.draw.MeshHandle
import com.bingbaihanji.zonem.api.structure.PrimitiveTopology
import com.bingbaihanji.zonem.api.structure.RenderItem
import com.bingbaihanji.zonem.api.structure.RenderMeshData
import com.bingbaihanji.zonem.api.draw.Renderer
import com.bingbaihanji.zonem.api.structure.Rgba
import com.bingbaihanji.zonem.api.structure.VertexFormat
import com.bingbaihanji.zonem.model.AnimationClip
import com.bingbaihanji.zonem.model.Model
import com.bingbaihanji.zonem.model.RenderMode
import com.bingbaihanji.zonem.model.SkinningData
import com.bingbaihanji.zonem.model.Transform
import com.bingbaihanji.zonem.util.Disposable
import org.joml.Matrix4f
import org.joml.Vector3f
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.util.UUID

/** 一个子网格的渲染条目：GPU 句柄 + 材质快照（路径 + 标量），不持有 GL 对象。 */
class MeshEntry(
    val baseMesh: MeshHandle?,
    var lodMeshes: List<MeshHandle>?,
    val meshIndex: Int,
    val topology: PrimitiveTopology,
    val material: MaterialData,
    val vertexCount: Int,
    val indexCount: Int,
) {
    val materialName: String?
        get() = material.materialName

    /** 9 个贴图路径，顺序：diffuse, normal, metallicRoughness, ao, emissive, specular, opacity, roughness, metallic */
    val texturePaths: List<String?>
        get() = listOf(
            material.diffuseTexturePath,
            material.normalTexturePath,
            material.metallicRoughnessTexturePath,
            material.aoTexturePath,
            material.emissiveTexturePath,
            material.specularTexturePath,
            material.opacityTexturePath,
            material.roughnessTexturePath,
            material.metallicTexturePath,
        )
}

/** 场景对象：将模型与变换封装在一起，管理 GPU 资源上传与释放（GL 操作全部经 [Renderer]）。 */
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

    /** 每个部件的 GPU 拾取 ID，由 SceneGraph 入场景时分配。 */
    var partPickIds: IntArray = IntArray(model.parts.size)

    @Volatile
    var gpuReady: Boolean = false
        private set
    var materialOverride: Boolean = false
    var sourceDir: String? = null  // model file's parent directory for resolving relative texture paths
    var sourcePath: String? = null  // absolute model file path for project reload
    var skinningData: SkinningData? = null
    var animations: List<AnimationClip> = emptyList()

    /** 每帧复用的渲染快照（core 侧持有，GL 线程读写）。 */
    internal var renderItem: RenderItem? = null

    private val meshEntries = mutableListOf<MeshEntry>()
    val entries: List<MeshEntry> get() = meshEntries

    @Volatile
    var needsGpuUpload: Boolean = true
        private set

    data class PendingMesh(
        val vertData: FloatBuffer,
        val idxData: IntBuffer,
        val topology: PrimitiveTopology,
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
        val materialName: String,
        val opacity: Float,
        val shininess: Float,
        val normalBumpMultiplier: Float,
        val hasSpecularSourceMaterial: Boolean,
        val specularColor: Rgba,
        val emissiveFactor: Rgba,
        val metallic: Float,
        val roughness: Float,
        val ao: Float,
        // glTF alpha 模式（0=OPAQUE, 1=MASK, 2=BLEND）
        val alphaMode: Int = 0,
        val alphaCutoff: Float = 0.5f,
        // 原始网格引用（用于 LOD 生成）
        val sourceMesh: com.bingbaihanji.zonem.model.Mesh? = null,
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

            val topology = when (mesh.renderMode) {
                RenderMode.POINTS -> PrimitiveTopology.POINTS
                RenderMode.LINES -> PrimitiveTopology.LINES
                else -> PrimitiveTopology.TRIANGLES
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
                    vertData, idxData, topology, mesh.vertices.size, mesh.indices.size,
                    texturePath = mat?.diffuseTexturePath,
                    normalTexturePath = mat?.normalTexturePath,
                    metallicRoughnessTexturePath = mat?.metallicRoughnessTexturePath,
                    aoTexturePath = mat?.aoTexturePath,
                    emissiveTexturePath = mat?.emissiveTexturePath,
                    specularTexturePath = mat?.specularTexturePath,
                    opacityTexturePath = mat?.opacityTexturePath,
                    roughnessTexturePath = mat?.roughnessTexturePath,
                    metallicTexturePath = mat?.metallicTexturePath,
                    materialName = mat?.name ?: "",
                    opacity = mat?.opacity ?: 1.0f,
                    shininess = mat?.shininess ?: 32.0f,
                    normalBumpMultiplier = mat?.normalBumpMultiplier ?: 1.0f,
                    hasSpecularSourceMaterial = hasSpecWorkflow,
                    specularColor = mat?.specularColor?.let { Rgba(it.x, it.y, it.z, 1f) } ?: Rgba.WHITE,
                    emissiveFactor = mat?.emissiveFactor?.let { Rgba(it.x, it.y, it.z, 1f) } ?: Rgba.BLACK,
                    metallic = mat?.metallic ?: 0f,
                    roughness = mat?.roughness ?: 0.5f,
                    ao = mat?.ao ?: 1f,
                    alphaMode = mat?.alphaMode ?: 0,
                    alphaCutoff = mat?.alphaCutoff ?: 0.5f,
                    sourceMesh = mesh,
                    meshIndex = meshIndex,
                )
            )
        }
        needsGpuUpload = true
    }

    /** 一级 LOD 的 CPU 端数据；vertData 为 null 表示与主缓冲区共享顶点（点云仅换索引） */
    class LodLevelData(
        val vertData: FloatBuffer?,
        val idxData: IntBuffer,
        val vertexCount: Int,
        val indexCount: Int,
    )

    @Volatile
    private var disposed = false

    /** 在 GL 线程把后台生成的 LOD 数据挂到对应 MeshEntry 上（已有 LOD 的 entry 跳过） */
    fun attachLodBuffers(renderer: Renderer, data: Map<Int, List<LodLevelData>>) {
        if (disposed) return
        for (entry in meshEntries) {
            val levels = data[entry.meshIndex] ?: continue
            val base = entry.baseMesh ?: continue
            if (entry.lodMeshes != null || levels.isEmpty()) continue
            entry.lodMeshes = levels.map { lvl ->
                renderer.createLodMesh(
                    RenderMeshData(
                        lvl.vertData, lvl.idxData, lvl.vertexCount, lvl.indexCount,
                        VertexFormat.STANDARD_16F, entry.topology,
                    ),
                    base
                )
            }
        }
    }

    /** 将待处理的网格数据上传至渲染后端（必须在 GL 线程调用） */
    fun upload(renderer: Renderer) {
        if (!needsGpuUpload) return
        disposeMeshes(renderer)
        meshEntries.clear()

        for (pm in pendingMeshes) {
            val buffer = renderer.createMesh(
                RenderMeshData(
                    pm.vertData, pm.idxData, pm.vertexCount, pm.indexCount,
                    VertexFormat.STANDARD_16F, pm.topology,
                )
            )
            val material = MaterialData().apply {
                materialName = pm.materialName
                diffuseTexturePath = pm.texturePath
                normalTexturePath = pm.normalTexturePath
                metallicRoughnessTexturePath = pm.metallicRoughnessTexturePath
                aoTexturePath = pm.aoTexturePath
                emissiveTexturePath = pm.emissiveTexturePath
                specularTexturePath = pm.specularTexturePath
                opacityTexturePath = pm.opacityTexturePath
                roughnessTexturePath = pm.roughnessTexturePath
                metallicTexturePath = pm.metallicTexturePath
                opacity = pm.opacity
                shininess = pm.shininess
                normalBumpMultiplier = pm.normalBumpMultiplier
                hasSpecularSourceMaterial = pm.hasSpecularSourceMaterial
                specularColor = pm.specularColor
                emissiveFactor = pm.emissiveFactor
                metallic = pm.metallic
                roughness = pm.roughness
                ao = pm.ao
                alphaMode = pm.alphaMode
                alphaCutoff = pm.alphaCutoff
            }
            meshEntries.add(
                MeshEntry(
                    buffer, null, pm.meshIndex, pm.topology, material,
                    pm.vertexCount, pm.indexCount,
                )
            )
        }

        pendingMeshes.clear()
        needsGpuUpload = false
        gpuReady = true
    }

    // 蒙皮回写用的可复用 direct buffer（避免每帧分配 native 内存）
    private var skinBuffer: FloatBuffer? = null

    /** 更新 GPU 顶点缓冲（CPU 蒙皮后调用，必须在 GL 线程执行） */
    fun skinAndUpdate(renderer: Renderer, boneMatrices: Array<Matrix4f>, skinData: SkinningData) {
        val (skinnedPos, skinnedNrm) = skinData.skin(boneMatrices)
        var vertOffset = 0
        for (entry in meshEntries) {
            val vCount = entry.vertexCount
            val needed = vCount * 16
            var newVertData = skinBuffer
            if (newVertData == null || newVertData.capacity() < needed) {
                newVertData = ByteBuffer.allocateDirect(needed * Float.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer()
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
            entry.baseMesh?.let { renderer.updateSkinnedMesh(it, newVertData) }
            vertOffset += vCount
        }
    }

    private fun disposeMeshes(renderer: Renderer) {
        meshEntries.forEach { e ->
            e.baseMesh?.let(renderer::destroyMesh)
            e.lodMeshes?.forEach(renderer::destroyMesh)
            e.lodMeshes = null
        }
    }

    /** 释放 GPU 资源（必须在 GL 线程调用）。 */
    fun dispose(renderer: Renderer) {
        disposed = true
        skinBuffer = null
        disposeMeshes(renderer)
        meshEntries.clear()
        renderItem = null
    }

    /** 仅清理 CPU 侧引用；GPU 资源必须经 [dispose(Renderer)] 释放。 */
    override fun dispose() {
        disposed = true
        skinBuffer = null
        meshEntries.clear()
        pendingMeshes.clear()
        renderItem = null
    }

    companion object {
        /** 把顶点列表打包成 16-float/顶点 的 direct FloatBuffer（pos3+norm3+uv2+color4+tangent4） */
        fun packVertexData(vertices: List<com.bingbaihanji.zonem.model.Vertex>): FloatBuffer {
            val vertexSize = 3 + 3 + 2 + 4 + 4
            val vertData = ByteBuffer.allocateDirect(vertices.size * vertexSize * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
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
        fun packIndexData(indices: List<Int>): IntBuffer {
            val idxData = ByteBuffer.allocateDirect(indices.size * Int.SIZE_BYTES)
                .order(ByteOrder.nativeOrder()).asIntBuffer()
            indices.forEach { idxData.put(it) }
            idxData.flip()
            return idxData
        }
    }
}
