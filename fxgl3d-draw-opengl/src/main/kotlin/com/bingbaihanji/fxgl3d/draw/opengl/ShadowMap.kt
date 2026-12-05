package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import com.bingbaihanji.fxgl3d.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.opengl.GL30.*

/** 级联阴影映射 (CSM)，3 级联使用 GL_TEXTURE_2D_ARRAY 存储，每层 1024×1024。 */
class ShadowMap(
    private val cascadeCount: Int = 3,
    private val cascadeRes: Int = 1024,
) : Disposable {
    var depthArray = 0
        private set
    private var depthFBO = 0
    private val shader by lazy { ShaderManager.get("shadow") }

    /** 每个级联的光源空间矩阵（lightProj × lightView） */
    val lightSpaceMatrices = Array(cascadeCount) { Matrix4f() }

    /** 级联分割深度 [near, split1, split2, far] */
    val cascadeSplits = FloatArray(cascadeCount + 1)

    /** 计算对数+线性混合的级联分割距离 */
    fun computeCascadeSplits(near: Float, far: Float, lambda: Float = 0.75f) {
        for (i in 0..cascadeCount) {
            val p = i.toFloat() / cascadeCount
            val logSplit = near * Math.pow((far / near).toDouble(), p.toDouble()).toFloat()
            val linearSplit = near + (far - near) * p
            cascadeSplits[i] = lambda * logSplit + (1f - lambda) * linearSplit
        }
    }

    fun init() {
        depthArray = glGenTextures()
        glBindTexture(GL_TEXTURE_2D_ARRAY, depthArray)
        glTexImage3D(
            GL_TEXTURE_2D_ARRAY, 0, GL_DEPTH_COMPONENT,
            cascadeRes, cascadeRes, cascadeCount, 0,
            GL_DEPTH_COMPONENT, GL_FLOAT, null as java.nio.FloatBuffer?
        )
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_BORDER)
        glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_BORDER)
        val borderColor = floatArrayOf(1f, 1f, 1f, 1f)
        glTexParameterfv(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_BORDER_COLOR, borderColor)

        depthFBO = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, depthFBO)
        glDrawBuffer(GL_NONE)
        glReadBuffer(GL_NONE)
        glBindFramebuffer(GL_FRAMEBUFFER, 0)

        // 不要把 2D_ARRAY 绑定遗留在默认纹理单元 0 上，否则 sampler2D 与它混用
        glBindTexture(GL_TEXTURE_2D_ARRAY, 0)
        glActiveTexture(GL_TEXTURE0)
    }

    /** 为所有级联从光源视角渲染深度图。 */
    fun renderDepthMap(
        items: List<RenderItem>,
        lightDir: Vector3f,
        cameraPos: Vector3f,
        cameraForward: Vector3f,
        cameraUp: Vector3f,
        cameraRight: Vector3f,
        near: Float,
        far: Float,
        hNear: Float,
        hFar: Float,
    ) {
        computeCascadeSplits(near, far)

        // Save previous GL state
        val prevFBO = glGetInteger(GL_FRAMEBUFFER_BINDING)
        val prevVp = org.lwjgl.BufferUtils.createIntBuffer(4)
        glGetIntegerv(GL_VIEWPORT, prevVp)

        glBindFramebuffer(GL_FRAMEBUFFER, depthFBO)
        glViewport(0, 0, cascadeRes, cascadeRes)
        glCullFace(GL_FRONT)

        for (c in 0 until cascadeCount) {
            val splitNear = cascadeSplits[c]
            val splitFar = cascadeSplits[c + 1]

            // Compute frustum corners for this cascade slice
            val corners =
                getFrustumCorners(cameraPos, cameraForward, cameraUp, cameraRight, splitNear, splitFar, hNear, hFar)

            // Transform to light space and compute tight ortho projection
            val lightView = Matrix4f().lookAt(
                Vector3f(0f, 0f, 0f),  // light position at origin for directional
                Vector3f(lightDir).negate(),  // look direction (toward light source)
                Vector3f(0f, 1f, 0f)
            )

            // Find AABB of frustum corners in light view space
            var minX = Float.MAX_VALUE;
            var maxX = -Float.MAX_VALUE
            var minY = Float.MAX_VALUE;
            var maxY = -Float.MAX_VALUE
            var minZ = Float.MAX_VALUE;
            var maxZ = -Float.MAX_VALUE

            val tmp = Vector4f()
            for (corner in corners) {
                corner.mul(lightView, tmp)
                if (tmp.x < minX) minX = tmp.x; if (tmp.x > maxX) maxX = tmp.x
                if (tmp.y < minY) minY = tmp.y; if (tmp.y > maxY) maxY = tmp.y
                if (tmp.z < minZ) minZ = tmp.z; if (tmp.z > maxZ) maxZ = tmp.z
            }

            // Extend Z range to include potential occluders behind the camera
            val zMult = 10f
            minZ = if (minZ < 0f) minZ * zMult else minZ / zMult
            maxZ = if (maxZ < 0f) maxZ / zMult else maxZ * zMult

            val lightProj = Matrix4f().ortho(minX, maxX, minY, maxY, minZ, maxZ)

            lightProj.mul(lightView, lightSpaceMatrices[c])

            // Attach the cascade layer
            glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, depthArray, 0, c)
            glClear(GL_DEPTH_BUFFER_BIT)

            shader.use()
            shader.setMat4("lightSpaceMatrix", lightSpaceMatrices[c].toFloatArray())
            val modelArr = FloatArray(16)
            for (item in items) {
                if (!item.isVisible) continue
                item.modelMatrix.get(modelArr)
                shader.setMat4("model", modelArr)
                for (i in 0 until item.subMeshCount) {
                    val mesh = item.getSubMesh(i).baseMesh as? GPUBuffer ?: continue
                    mesh.draw()
                }
            }
        }

        glCullFace(GL_BACK)
        glBindFramebuffer(GL_FRAMEBUFFER, prevFBO)
        glViewport(prevVp[0], prevVp[1], prevVp[2], prevVp[3])
    }

    /** 获取相机视锥体在给定深度区间的 8 个角点（世界空间） */
    private fun getFrustumCorners(
        center: Vector3f,
        forward: Vector3f,
        up: Vector3f,
        right: Vector3f,
        near: Float,
        far: Float,
        hNear: Float,
        hFar: Float,
    ): Array<Vector4f> {
        val nc = Vector3f(center).fma(near, forward, Vector3f())
        val fc = Vector3f(center).fma(far, forward, Vector3f())

        val rNear = Vector3f(right).mul(hNear)
        val rFar = Vector3f(right).mul(hFar)
        val uNear = Vector3f(up).mul(hNear)
        val uFar = Vector3f(up).mul(hFar)

        return arrayOf(
            Vector4f(Vector3f(nc).sub(rNear).add(uNear), 1f),
            Vector4f(Vector3f(nc).add(rNear).add(uNear), 1f),
            Vector4f(Vector3f(nc).add(rNear).sub(uNear), 1f),
            Vector4f(Vector3f(nc).sub(rNear).sub(uNear), 1f),
            Vector4f(Vector3f(fc).sub(rFar).add(uFar), 1f),
            Vector4f(Vector3f(fc).add(rFar).add(uFar), 1f),
            Vector4f(Vector3f(fc).add(rFar).sub(uFar), 1f),
            Vector4f(Vector3f(fc).sub(rFar).sub(uFar), 1f),
        )
    }

    /** 将阴影深度纹理数组绑定到指定纹理单元。 */
    fun bind(unit: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D_ARRAY, depthArray)
    }

    override fun dispose() {
        glDeleteTextures(depthArray)
        glDeleteFramebuffers(depthFBO)
    }
}
