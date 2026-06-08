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

/** 场景对象：将模型与变换封装在一起，管理 GPU 资源上传与释放 */
class SceneObject(
    val model: Model,
    val transform: Transform = Transform(),
) : Disposable {
    var visible = true
    var isTransparent: Boolean = false
    var parent: SceneObject? = null
    /** Bounding box center in model-local space */
    var modelCenter = Vector3f()
    /** Half-diagonal of the bounding box */
    var boundingRadius: Float = 1f
    val children: MutableList<SceneObject> = mutableListOf()
    var name: String = model.name
    /** Skeletal animation skinning data (null if not a skinned mesh) */
    var skinningData: com.bingbaihanji.fxgl3d.animation.SkinningData? = null
    /** All animation clips loaded with this object (empty if none) */
    var animations: List<AnimationClip> = emptyList()

    /** (gpuBuffer, texture) pairs — one per mesh */
    private val meshEntries = mutableListOf<Pair<GPUBuffer, Texture?>>()
    val entries: List<Pair<GPUBuffer, Texture?>> get() = meshEntries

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
    )

    private val pendingMeshes = mutableListOf<PendingMesh>()

    /** 准备顶点和索引数据到 CPU 缓冲区，待渲染循环上传至 GPU */
    fun prepareGPUData() {
        pendingMeshes.clear()
        for (mesh in model.meshes) {
            if (mesh.vertices.isEmpty()) continue
            val vertexSize = 3 + 3 + 2 + 4
            val vertData = BufferUtils.createFloatBuffer(mesh.vertices.size * vertexSize)
            for (v in mesh.vertices) {
                vertData.put(v.position.x).put(v.position.y).put(v.position.z)
                vertData.put(v.normal.x).put(v.normal.y).put(v.normal.z)
                vertData.put(v.texCoords[0]).put(v.texCoords[1])
                val c = v.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                vertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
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

            // Store texture path for later loading on GL thread
            val texPath = if (mesh.materialIndex in model.materials.indices) {
                model.materials[mesh.materialIndex].diffuseTexturePath
            } else null

            pendingMeshes.add(
                PendingMesh(
                    vertData,
                    idxData,
                    renderMode,
                    mesh.vertices.size,
                    mesh.indices.size,
                    texPath
                )
            )
        }
        needsGpuUpload = true
    }

    /** 将待处理的网格数据上传至 OpenGL GPU 缓冲区并加载纹理 */
    fun uploadToGPU() {
        if (!needsGpuUpload) return
        meshEntries.forEach { it.first.dispose(); it.second?.dispose() }
        meshEntries.clear()

        for (pm in pendingMeshes) {
            val buf = GPUBuffer(pm.vertexCount, pm.indexCount, pm.renderMode)
            val layout = VertexLayout().withStride(12)
                .addAttribute(0, 3).addAttribute(1, 3).addAttribute(2, 2).addAttribute(3, 4)
            buf.uploadVertexData(pm.vertData, layout)
            buf.uploadIndexData(pm.idxData)

            var tex: Texture? = null
            if (!pm.texturePath.isNullOrBlank()) {
                try {
                    tex = Texture.loadFromFile(pm.texturePath!!)
                } catch (e: Exception) {
                    logger.warn("Failed to load texture: {} - {}", pm.texturePath, e.message)
                }
            }
            meshEntries.add(buf to tex)
        }

        pendingMeshes.clear()
        buildBoundingBoxVAO()
        needsGpuUpload = false
    }

    /** Update GPU vertex buffer with skinned positions/normals */
    fun skinAndUpdateGPU(boneMatrices: Array<org.joml.Matrix4f>, skinData: com.bingbaihanji.fxgl3d.animation.SkinningData) {
        val (skinnedPos, skinnedNrm) = skinData.skin(boneMatrices)
        var vertOffset = 0 // cumulative vertex count across meshes
        var meshIdx = 0
        for ((gpuBuf, _) in meshEntries) {
            val vCount = gpuBuf.vertexCount
            val newVertData = org.lwjgl.BufferUtils.createFloatBuffer(vCount * 12)
            val meshVerts = model.meshes.getOrNull(meshIdx)?.vertices ?: emptyList()
            for (i in 0 until vCount) {
                val posOff = (vertOffset + i) * 3
                newVertData.put(skinnedPos[posOff]).put(skinnedPos[posOff + 1]).put(skinnedPos[posOff + 2])
                newVertData.put(skinnedNrm[posOff]).put(skinnedNrm[posOff + 1]).put(skinnedNrm[posOff + 2])
                val origV = meshVerts.getOrNull(i)
                newVertData.put(origV?.texCoords?.get(0) ?: 0f).put(origV?.texCoords?.get(1) ?: 0f)
                val c = origV?.color ?: floatArrayOf(1f, 1f, 1f, 1f)
                newVertData.put(c[0]).put(c[1]).put(c[2]).put(c[3])
            }
            newVertData.flip()
            glBindBuffer(GL_ARRAY_BUFFER, gpuBuf.vbo)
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
        meshEntries.forEach { it.first.dispose(); it.second?.dispose() }
        meshEntries.clear()
        if (boundingBoxVao != 0) glDeleteVertexArrays(boundingBoxVao)
    }
}
