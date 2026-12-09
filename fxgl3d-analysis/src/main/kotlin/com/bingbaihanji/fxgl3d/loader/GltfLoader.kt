package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.structure.Bounds3
import com.bingbaihanji.fxgl3d.api.loader.LoadedModel
import com.bingbaihanji.fxgl3d.api.loader.ModelInfo
import com.bingbaihanji.fxgl3d.api.loader.ModelLoadException
import com.bingbaihanji.fxgl3d.api.loader.ModelLoader
import com.bingbaihanji.fxgl3d.model.*
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.lwjgl.PointerBuffer
import org.lwjgl.assimp.*
import org.lwjgl.assimp.Assimp.*
import java.io.File
import java.nio.IntBuffer

/** glTF/GLB 模型加载器：基于 Assimp 库实现，支持 PBR 材质和骨骼动画数据 */
class GltfLoader : ModelLoader {

    /** Maps embedded texture names (*0, *1, ...) to temp file paths */
    private val embeddedTextures = mutableMapOf<String, String>()

    override fun getExtensions(): List<String> = listOf(".glb", ".gltf")

    override fun load(path: String): LoadedModel {
        val file = File(path)
        if (!file.exists()) {
            throw ModelLoadException("Model file not found: $path")
        }

        val flags = aiProcess_Triangulate or
                aiProcess_GenSmoothNormals or
                aiProcess_CalcTangentSpace or
                aiProcess_LimitBoneWeights or
                aiProcess_JoinIdenticalVertices

        val scene = aiImportFile(path, flags)
            ?: throw ModelLoadException("Failed to load model: $path - ${aiGetErrorString()}")

        return try {
            embeddedTextures.clear()
            extractEmbeddedTextures(scene, file.parentFile)
            val model = processScene(scene, file.nameWithoutExtension)
            val animations = loadAnimations(scene)
            val (skinData, boneToNode) = extractSkinningData(scene, model)
            LoadedModel(model, animations, skinData, boneToNode)
        } finally {
            aiFreeScene(scene)
        }
    }

    private fun extractEmbeddedTextures(scene: AIScene, baseDir: File) {
        val numTex = scene.mNumTextures()
        val texBuf = scene.mTextures()
        if (texBuf == null || numTex == 0) return

        // 解压到系统临时目录（而不是模型目录），避免污染用户文件；每次加载先清理旧文件
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "fxgl3d_tex")
        tmpDir.mkdirs()
        tmpDir.listFiles()?.forEach { it.delete() }
        for (i in 0 until numTex) {
            val aiTex = AITexture.create(texBuf[i])
            val rawName = aiTex.mFilename()?.dataString() ?: ""
            val name = rawName.ifEmpty { "*$i" }
            if (rawName.isNotEmpty() && !rawName.startsWith("*")) continue // external file reference, skip

            val h = aiTex.mHeight()
            val width = aiTex.mWidth()
            val isCompressed = (h == 0)
            val data: ByteArray
            val ext: String

            if (isCompressed) {
                // Compressed: width == byte count of PNG/JPEG data
                val byteCount = width
                data = ByteArray(byteCount)
                val pcBuf = AITexture.npcData(aiTex.address())
                val dataPtr = pcBuf?.address() ?: 0L
                if (dataPtr != 0L && dataPtr != org.lwjgl.system.MemoryUtil.NULL) {
                    org.lwjgl.system.MemoryUtil.memByteBuffer(dataPtr, width).get(data, 0, width)
                }
                val hint = aiTex.achFormatHint()
                val hintStr = if (hint != null && hint.limit() > 0) {
                    val bytes = ByteArray(minOf(hint.limit(), 8))
                    for (k in bytes.indices) bytes[k] = hint[k]
                    String(bytes).trimEnd('\u0000')
                } else ""
                ext = when {
                    hintStr.startsWith("png", ignoreCase = true) -> "png"
                    hintStr.startsWith("jpg", ignoreCase = true) || hintStr.startsWith(
                        "jpeg",
                        ignoreCase = true
                    ) -> "jpg"

                    else -> "bin"
                }
            } else {
                // Uncompressed: raw RGBA8 = width * h * 4 bytes
                // stb 无法解码裸 RGBA 数据，编码为 PNG 再落盘
                val byteCount = width * h * 4
                val rgba = ByteArray(byteCount)
                val pcBuf = AITexture.npcData(aiTex.address())
                val dataPtr = pcBuf?.address() ?: 0L
                if (dataPtr != 0L && dataPtr != org.lwjgl.system.MemoryUtil.NULL) {
                    org.lwjgl.system.MemoryUtil.memByteBuffer(dataPtr, byteCount).get(rgba, 0, byteCount)
                }
                data = encodePng(rgba, width, h)
                ext = "png"
            }
            val tmpFile = File(tmpDir, "tex_${i}.$ext")
            tmpFile.writeBytes(data)
            tmpFile.deleteOnExit()
            embeddedTextures[name] = tmpFile.absolutePath
        }
    }

    /** 将裸 RGBA8 字节编码为 PNG（assimp 未压缩内嵌纹理的落盘格式） */
    private fun encodePng(rgba: ByteArray, w: Int, h: Int): ByteArray {
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        var p = 0
        for (y in 0 until h) for (x in 0 until w) {
            val r = rgba[p].toInt() and 0xFF
            val g = rgba[p + 1].toInt() and 0xFF
            val b = rgba[p + 2].toInt() and 0xFF
            val a = rgba[p + 3].toInt() and 0xFF
            img.setRGB(x, y, (a shl 24) or (r shl 16) or (g shl 8) or b)
            p += 4
        }
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(img, "png", out)
        return out.toByteArray()
    }

    override fun probe(path: String): ModelInfo {
        val file = File(path)
        if (!file.exists()) {
            return emptyInfo()
        }

        val flags = aiProcess_Triangulate
        val scene = aiImportFile(path, flags) ?: return emptyInfo()

        return try {
            val numMeshes = scene.mNumMeshes()
            val meshBuffer = scene.mMeshes()
            var totalVertices = 0
            var totalFaces = 0
            var hasNormals = false
            var hasTexCoords = false

            if (meshBuffer != null) {
                for (i in 0 until numMeshes) {
                    val aiMesh = AIMesh.create(meshBuffer[i])
                    totalVertices += aiMesh.mNumVertices()
                    totalFaces += aiMesh.mNumFaces()
                    if (aiMesh.mNormals() != null) hasNormals = true
                    if (aiMesh.mTextureCoords(0) != null) hasTexCoords = true
                }
            }

            ModelInfo(
                totalVertices,
                totalFaces,
                hasNormals,
                hasTexCoords,
                false,
                Bounds3.of(Vector3f(), Vector3f()),
            )
        } finally {
            aiFreeScene(scene)
        }
    }

    /** probe 不计算包围盒，返回零包围盒以保持旧行为 */
    private fun emptyInfo(): ModelInfo =
        ModelInfo(0, 0, false, false, false, Bounds3.of(Vector3f(), Vector3f()))

    private fun processScene(scene: AIScene, name: String): Model {
        val meshes = mutableListOf<Mesh>()
        val materials = mutableListOf<com.bingbaihanji.fxgl3d.model.Material>()
        val numMeshes = scene.mNumMeshes()
        val meshBuffer: PointerBuffer? = scene.mMeshes()
        val numMaterials = scene.mNumMaterials()
        val materialBuffer: PointerBuffer? = scene.mMaterials()

        // Process materials and extract texture paths
        if (materialBuffer != null) {
            for (i in 0 until numMaterials) {
                val aiMat = AIMaterial.create(materialBuffer[i])
                materials.add(processMaterial(aiMat))
            }
        }

        if (meshBuffer != null) {
            for (i in 0 until numMeshes) {
                val aiMesh = AIMesh.create(meshBuffer[i])
                meshes.add(processMesh(aiMesh, aiMesh.mMaterialIndex()))
            }
        }

        if (materials.isEmpty()) materials.add(com.bingbaihanji.fxgl3d.model.Material())
        return Model(name = name, meshes = meshes, materials = materials, boundingBox = Model.computeAABB(meshes))
    }

    private fun processMaterial(aiMat: AIMaterial): com.bingbaihanji.fxgl3d.model.Material {
        val color = AIColor4D.calloc()
        var diffuseColor = com.bingbaihanji.fxgl3d.model.Material().diffuseColor
        if (aiGetMaterialColor(aiMat, AI_MATKEY_COLOR_DIFFUSE, aiTextureType_NONE, 0, color) == 0) {
            diffuseColor = Vector3f(color.r(), color.g(), color.b())
        }
        color.free()

        // Extract texture path (try DIFFUSE, BASE_COLOR for PBR glTF)
        var texturePath: String? = null
        val texPath = AIString.calloc()
        var found = aiGetMaterialTexture(
            aiMat, aiTextureType_DIFFUSE, 0, texPath,
            null as IntBuffer?, null, null, null, null, null
        ) == 0
        if (!found) {
            found = aiGetMaterialTexture(
                aiMat, aiTextureType_BASE_COLOR, 0, texPath,
                null as IntBuffer?, null, null, null, null, null
            ) == 0
        }
        if (found) {
            val path = texPath.dataString()
            if (path.isNotEmpty()) {
                texturePath = if (path.startsWith("*")) embeddedTextures[path] else path
            }
        }
        texPath.free()

        // Parse PBR metallic-roughness from assimp
        var metallic = 0.0f
        var roughness = 0.5f
        var metallicRoughnessTex: String? = null

        try {
            val floatResult = floatArrayOf(0f)
            val count = intArrayOf(0)

            if (aiGetMaterialFloatArray(
                    aiMat,
                    AI_MATKEY_METALLIC_FACTOR,
                    aiTextureType_NONE,
                    0,
                    floatResult,
                    count
                ) == 0
            ) {
                metallic = floatResult[0]
            }

            if (aiGetMaterialFloatArray(
                    aiMat,
                    AI_MATKEY_ROUGHNESS_FACTOR,
                    aiTextureType_NONE,
                    0,
                    floatResult,
                    count
                ) == 0
            ) {
                roughness = floatResult[0]
            }
        } catch (_: Exception) {
            // PBR properties not available via assimp, use defaults
        }

        // MetallicRoughness texture
        val mrTexStr = AIString.calloc()
        val mrFoundA = aiGetMaterialTexture(
            aiMat, aiTextureType_DIFFUSE_ROUGHNESS, 0, mrTexStr,
            null as IntBuffer?, null, null, null, null, null
        ) == 0
        val mrFoundB = if (!mrFoundA) aiGetMaterialTexture(
            aiMat, aiTextureType_UNKNOWN, 0, mrTexStr,
            null as IntBuffer?, null, null, null, null, null
        ) == 0 else false
        if (mrFoundA || mrFoundB) {
            val p = mrTexStr.dataString()
            if (p.isNotEmpty()) metallicRoughnessTex = if (p.startsWith("*")) embeddedTextures[p] else p
        }
        mrTexStr.free()

        // Normal texture
        var normalTex: String? = null
        val normTexStr = AIString.calloc()
        if (aiGetMaterialTexture(
                aiMat, aiTextureType_NORMALS, 0, normTexStr,
                null as IntBuffer?, null, null, null, null, null
            ) == 0
        ) {
            val p = normTexStr.dataString()
            if (p.isNotEmpty()) normalTex = if (p.startsWith("*")) embeddedTextures[p] else p
        }
        normTexStr.free()

        // AO texture (aiTextureType_LIGHTMAP)
        var aoTex: String? = null
        val aoTexStr = AIString.calloc()
        if (aiGetMaterialTexture(
                aiMat, aiTextureType_LIGHTMAP, 0, aoTexStr,
                null as IntBuffer?, null, null, null, null, null
            ) == 0
        ) {
            val p = aoTexStr.dataString()
            if (p.isNotEmpty()) aoTex = if (p.startsWith("*")) embeddedTextures[p] else p
        }
        aoTexStr.free()

        // Emissive texture
        var emissiveTex: String? = null
        val emissiveTexStr = AIString.calloc()
        if (aiGetMaterialTexture(
                aiMat, aiTextureType_EMISSIVE, 0, emissiveTexStr,
                null as IntBuffer?, null, null, null, null, null
            ) == 0
        ) {
            val p = emissiveTexStr.dataString()
            if (p.isNotEmpty()) emissiveTex = if (p.startsWith("*")) embeddedTextures[p] else p
        }
        emissiveTexStr.free()

        // Emissive factor
        var emissiveFactor = org.joml.Vector3f(0f, 0f, 0f)
        val emissiveColorVal = AIColor4D.calloc()
        if (aiGetMaterialColor(aiMat, AI_MATKEY_COLOR_EMISSIVE, aiTextureType_NONE, 0, emissiveColorVal) == 0) {
            emissiveFactor = org.joml.Vector3f(emissiveColorVal.r(), emissiveColorVal.g(), emissiveColorVal.b())
        }
        emissiveColorVal.free()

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
    }

    private fun processMesh(aiMesh: AIMesh, materialIndex: Int = 0): Mesh {
        val vertices = mutableListOf<Vertex>()
        val indices = mutableListOf<Int>()

        val numVertices = aiMesh.mNumVertices()
        val positions: AIVector3D.Buffer? = aiMesh.mVertices()
        val normals: AIVector3D.Buffer? = aiMesh.mNormals()
        val texCoords: AIVector3D.Buffer? = aiMesh.mTextureCoords(0)
        val tangentBuf: AIVector3D.Buffer? = aiMesh.mTangents()
        val bitangentBuf: AIVector3D.Buffer? = aiMesh.mBitangents()

        for (i in 0 until numVertices) {
            val pos = positions?.get(i) ?: continue
            val position = Vector3f(pos.x(), pos.y(), pos.z())

            val normal = if (normals != null) {
                val n = normals[i]
                Vector3f(n.x(), n.y(), n.z())
            } else {
                Vector3f(0f, 1f, 0f)
            }

            val uv = if (texCoords != null) {
                val tc = texCoords[i]
                floatArrayOf(tc.x(), tc.y())
            } else {
                floatArrayOf(0f, 0f)
            }

            val tangent = if (tangentBuf != null && bitangentBuf != null && i < tangentBuf.limit()) {
                val t = tangentBuf[i]
                val b = bitangentBuf[i]
                val tVec = org.joml.Vector3f(t.x(), t.y(), t.z())
                val bVec = org.joml.Vector3f(b.x(), b.y(), b.z())
                // handedness: w = sign(dot(N×T, B))  — correct glTF convention
                val w = if (normal.cross(tVec, org.joml.Vector3f()).dot(bVec) < 0f) -1f else 1f
                floatArrayOf(t.x(), t.y(), t.z(), w)
            } else floatArrayOf(1f, 0f, 0f, 1f)
            vertices.add(Vertex(position = position, normal = normal, texCoords = uv, tangent = tangent))
        }

        // Process indices
        val numFaces = aiMesh.mNumFaces()
        val faces: AIFace.Buffer? = aiMesh.mFaces()
        if (faces != null) {
            for (i in 0 until numFaces) {
                val face = faces[i]
                val numIndices = face.mNumIndices()
                val faceIndices: IntBuffer = face.mIndices()
                for (j in 0 until numIndices) {
                    indices.add(faceIndices[j])
                }
            }
        }

        val partName = aiMesh.mName().dataString().trim()
        return Mesh(
            vertices = vertices,
            indices = indices,
            materialIndex = materialIndex,
            partName = partName,
        )
    }

    fun loadAnimations(scene: AIScene): List<AnimationClip> {
        val clips = mutableListOf<AnimationClip>()
        val numAnims = scene.mNumAnimations()
        if (numAnims == 0) return clips

        val animBuffer = scene.mAnimations()
        for (i in 0 until numAnims) {
            val aiAnim = AIAnimation.create(animBuffer!![i])
            val name = aiAnim.mName().dataString()
            val duration = aiAnim.mDuration()
            val tps = aiAnim.mTicksPerSecond()
            if (tps < 0.01) continue

            val channels = mutableListOf<AnimationChannel>()
            val numChannels = aiAnim.mNumChannels()
            val channelBuffer = aiAnim.mChannels()
            for (c in 0 until numChannels) {
                val aiChannel = AINodeAnim.create(channelBuffer!![c])
                val nodeName = aiChannel.mNodeName().dataString()

                // Position keys
                val posKeys = mutableListOf<VectorKey<Vector3f>>()
                val posBuffer = aiChannel.mPositionKeys()
                val numPos = aiChannel.mNumPositionKeys()
                for (p in 0 until numPos) {
                    val key = posBuffer!![p]
                    val time = key.mTime() / tps
                    val value = key.mValue()
                    posKeys.add(VectorKey(time, Vector3f(value.x(), value.y(), value.z())))
                }

                // Rotation keys
                val rotKeys = mutableListOf<QuatKey>()
                val rotBuffer = aiChannel.mRotationKeys()
                val numRot = aiChannel.mNumRotationKeys()
                for (r in 0 until numRot) {
                    val key = rotBuffer!![r]
                    val time = key.mTime() / tps
                    val value = key.mValue()
                    rotKeys.add(QuatKey(time, Quaternionf(value.x(), value.y(), value.z(), value.w())))
                }

                // Scale keys
                val scaleKeys = mutableListOf<VectorKey<Vector3f>>()
                val scaleBuffer = aiChannel.mScalingKeys()
                val numScale = aiChannel.mNumScalingKeys()
                for (s in 0 until numScale) {
                    val key = scaleBuffer!![s]
                    val time = key.mTime() / tps
                    val value = key.mValue()
                    scaleKeys.add(VectorKey(time, Vector3f(value.x(), value.y(), value.z())))
                }

                channels.add(AnimationChannel(nodeName, posKeys, rotKeys, scaleKeys))
            }
            clips.add(AnimationClip(name, duration / tps, tps, channels))
        }
        return clips
    }

    /** Walk the full Assimp node tree to collect parent→child relationships and rest-pose local transforms. */
    private fun walkNodes(
        node: AINode, parentName: String,
        parentMap: MutableMap<String, String>,
        restMap: MutableMap<String, Matrix4f>,
    ) {
        val name = node.mName().dataString()
        if (name.isNotEmpty()) {
            parentMap[name] = parentName
            val t = node.mTransformation()
            // Same row→column-major conversion as for inverse bind matrices.
            restMap[name] = Matrix4f(
                t.a1(), t.b1(), t.c1(), t.d1(),
                t.a2(), t.b2(), t.c2(), t.d2(),
                t.a3(), t.b3(), t.c3(), t.d3(),
                t.a4(), t.b4(), t.c4(), t.d4(),
            )
        }
        val childBuf = node.mChildren() ?: return
        for (i in 0 until node.mNumChildren()) {
            walkNodes(AINode.create(childBuf[i]), name, parentMap, restMap)
        }
    }

    /** 提取蒙皮数据与骨骼→节点映射；无骨骼数据时返回 (null, emptyMap) */
    private fun extractSkinningData(scene: AIScene, model: Model): Pair<com.bingbaihanji.fxgl3d.model.SkinningData?, Map<String, String>> {
        val allBoneNames = mutableListOf<String>()
        val allInvBind = mutableListOf<org.joml.Matrix4f>()
        val perVertex = mutableListOf<com.bingbaihanji.fxgl3d.model.VertexBoneData>()
        val boneToNode = mutableMapOf<String, String>()
        val nodeParentMap = mutableMapOf<String, String>()
        val nodeRestLocalMap = mutableMapOf<String, Matrix4f>()
        scene.mRootNode()?.let { walkNodes(it, "", nodeParentMap, nodeRestLocalMap) }

        val numMeshes = scene.mNumMeshes()
        val meshBuf = scene.mMeshes() ?: return null to emptyMap()
        for (m in 0 until numMeshes) {
            val aiMesh = AIMesh.create(meshBuf[m])
            val numBones = aiMesh.mNumBones()
            if (numBones == 0) continue
            val bones = aiMesh.mBones() ?: continue

            // Initialize per-vertex bone data for this mesh
            val meshVertCount = aiMesh.mNumVertices()
            val meshBoneData = Array(meshVertCount) { com.bingbaihanji.fxgl3d.model.VertexBoneData() }

            for (b in 0 until numBones) {
                val bone = AIBone.create(bones[b])
                val boneName = bone.mName().dataString() ?: continue
                val offsetMat = bone.mOffsetMatrix()
                // Assimp is row-major (a1..a4 = row 0); JOML Matrix4f constructor is column-major.
                // Swap so each column receives the corresponding Assimp column, not row.
                val invBind = org.joml.Matrix4f(
                    offsetMat.a1(), offsetMat.b1(), offsetMat.c1(), offsetMat.d1(),
                    offsetMat.a2(), offsetMat.b2(), offsetMat.c2(), offsetMat.d2(),
                    offsetMat.a3(), offsetMat.b3(), offsetMat.c3(), offsetMat.d3(),
                    offsetMat.a4(), offsetMat.b4(), offsetMat.c4(), offsetMat.d4(),
                )

                val boneIdx = allBoneNames.size
                allBoneNames.add(boneName)
                allInvBind.add(invBind)

                // Store vertex weights
                val weights = bone.mWeights()
                val numWeights = bone.mNumWeights()
                for (w in 0 until numWeights) {
                    val vw = weights!![w]
                    val vIdx = vw.mVertexId()
                    if (vIdx >= meshVertCount) continue
                    val bd = meshBoneData[vIdx]
                    // Add to first empty slot
                    for (slot in 0..3) {
                        if (bd.weights[slot] < 0.001f) {
                            bd.indices[slot] = boneIdx
                            bd.weights[slot] = vw.mWeight()
                            break
                        }
                    }
                }
            }

            // Normalize weights and add to global list
            for (bd in meshBoneData) {
                val sum = bd.weights.sum()
                if (sum > 0.001f) {
                    for (j in 0..3) bd.weights[j] /= sum
                }
            }
            meshBoneData.forEach { perVertex.add(it) }
        }

        // Map bone names to animation node names (Fox: bone and node have same names)
        allBoneNames.forEach { boneToNode[it] = it }

        if (allBoneNames.isNotEmpty()) {
            val origPos = mutableListOf<org.joml.Vector3f>()
            val origNrm = mutableListOf<org.joml.Vector3f>()
            for (mesh in model.meshes) {
                for (v in mesh.vertices) {
                    origPos.add(org.joml.Vector3f(v.position))
                    origNrm.add(org.joml.Vector3f(v.normal))
                }
            }
            val skinData = com.bingbaihanji.fxgl3d.model.SkinningData(
                allBoneNames, allInvBind, perVertex, origPos, origNrm,
                nodeParentMap, nodeRestLocalMap,
            )
            return skinData to boneToNode
        }
        return null to emptyMap()
    }
}
