package com.bingbaihanji.fxgl3d.animation

import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f

/** Per-vertex bone influence data */
data class VertexBoneData(
    val indices: IntArray = IntArray(4) { 0 },
    val weights: FloatArray = FloatArray(4) { 0f },
)

/** Skeletal animation skinning data — holds bone info and computes deformed vertices */
class SkinningData(
    val boneNames: List<String>,
    val inverseBindMatrices: List<Matrix4f>,
    val perVertexBoneData: List<VertexBoneData>,
    val originalPositions: List<Vector3f>,
    val originalNormals: List<Vector3f>,
    /** nodeName → parentName (empty string = scene root) */
    val nodeParentMap: Map<String, String> = emptyMap(),
    /** nodeName → rest-pose local transform (Assimp node.mTransformation, column-major) */
    val nodeRestLocalMap: Map<String, Matrix4f> = emptyMap(),
) {
    val boneCount: Int get() = boneNames.size
    val vertexCount: Int get() = originalPositions.size

    /** Compute skinned positions and normals using bone matrices */
    fun skin(boneMatrices: Array<Matrix4f>): Pair<FloatArray, FloatArray> {
        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val tmpPos = Vector3f()
        val tmpNrm = Vector3f()
        val tmpNrm2 = Vector3f()

        for (i in 0 until vertexCount) {
            val bd = perVertexBoneData[i]
            val origPos = originalPositions[i]
            val origNrm = originalNormals[i]

            tmpPos.set(0f, 0f, 0f)
            tmpNrm.set(0f, 0f, 0f)

            for (j in 0..3) {
                val weight = bd.weights[j]
                if (weight < 0.001f) continue
                val boneIdx = bd.indices[j]
                if (boneIdx >= boneMatrices.size) continue
                val mat = boneMatrices[boneIdx]

                mat.transformPosition(origPos, tmpNrm2)
                tmpPos.add(tmpNrm2.x * weight, tmpNrm2.y * weight, tmpNrm2.z * weight)

                mat.transformDirection(origNrm, tmpNrm2)
                tmpNrm.add(tmpNrm2.x * weight, tmpNrm2.y * weight, tmpNrm2.z * weight)
            }

            positions[i * 3] = tmpPos.x
            positions[i * 3 + 1] = tmpPos.y
            positions[i * 3 + 2] = tmpPos.z
            normals[i * 3] = if (tmpNrm.lengthSquared() > 1e-6f) tmpNrm.normalize().x else 0f
            normals[i * 3 + 1] = if (tmpNrm.lengthSquared() > 1e-6f) tmpNrm.normalize().y else 0f
            normals[i * 3 + 2] = if (tmpNrm.lengthSquared() > 1e-6f) tmpNrm.normalize().z else 1f
        }
        return Pair(positions, normals)
    }
}
