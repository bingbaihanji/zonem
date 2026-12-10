package com.bingbaihanji.zonem.draw.opengl.pass

import com.bingbaihanji.zonem.draw.opengl.ShaderManager
import com.bingbaihanji.zonem.api.structure.RenderFrame
import com.bingbaihanji.zonem.api.structure.RenderItem
import com.bingbaihanji.zonem.api.structure.RenderSubMesh
import com.bingbaihanji.zonem.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.zonem.draw.opengl.graphics.MaterialTextures
import com.bingbaihanji.zonem.util.toFloatArray
import com.bingbaihanji.zonem.draw.opengl.ShadowMap
import org.lwjgl.opengl.GL11.glPointSize
import org.lwjgl.opengl.GL30.*

/** 几何渲染通道：使用 Blinn-Phong 多光源着色器渲染 RenderFrame 中的可见项。 */
class GeometryPass(
    private val shadowMap: ShadowMap?,
) {
    private val shader by lazy { ShaderManager.get("phong_multi_light") }
    private var dummyTex2D = 0
    private var dummyCreated = false

    // Reusable arrays to avoid per-frame allocations
    private val dirDirs = FloatArray(16)
    private val dirCols = FloatArray(16)
    private val ptPos = FloatArray(32)
    private val ptCols = FloatArray(32)
    private val shadowFlagVec4 = FloatArray(16)
    private val modelArr = FloatArray(16)
    private val viewArr = FloatArray(16)
    private val projArr = FloatArray(16)

    private fun bindDummy(unit: Int) {
        glActiveTexture(GL_TEXTURE0 + unit)
        glBindTexture(GL_TEXTURE_2D, dummyTex2D)
    }

    private fun ensureDummy() {
        if (dummyCreated) return
        dummyTex2D = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, dummyTex2D)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, 1, 1, 0, GL_RGB, GL_FLOAT, floatArrayOf(0f, 0f, 0f))
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        dummyCreated = true
    }

    fun render(frame: RenderFrame, items: List<RenderItem>) {
        if (items.isEmpty()) return

        shader.use()
        val settings = frame.settings
        val pipeline = settings.pipeline
        val debug = settings.debug
        val fog = settings.fog
        val colors = settings.colors

        shader.setFloat("ambientStrength", settings.lighting.ambientStrength)
        shader.setFloat("emissiveIntensity", settings.lighting.emissiveIntensity)
        // 点云化:三角形网格强制按顶点绘制(对齐 Android SceneMode POINTCLOUD)
        val forcePointCloud = debug.showPointCloud
        // 点径对齐 Android(3px@1080p)的视觉比例;桌面窗口更小,默认约 1.6px,可由“点云大小”调节
        val effectivePointSize = if (forcePointCloud) maxOf(1.0f, debug.pointSize * 2.0f) else debug.pointSize
        shader.setFloat("uPointSize", effectivePointSize)
        shader.setInt("outputLinear", if (pipeline.postProcessing) 1 else 0)
        shader.setVec3("camPos", frame.cameraPosition.x, frame.cameraPosition.y, frame.cameraPosition.z)

        // Fog
        shader.setInt("fogMode", fog.fogMode)
        shader.setFloat("fogDensity", fog.fogDensity)
        shader.setVec3("fogColor", colors.fogColor.r, colors.fogColor.g, colors.fogColor.b)

        // Clipping plane (world space)
        shader.setInt("clipEnabled", if (pipeline.clipPlaneEnabled) 1 else 0)
        shader.setVec4(
            "clipPlane",
            pipeline.clipNormalX, pipeline.clipNormalY, pipeline.clipNormalZ, -pipeline.clipOffset
        )

        // Directional lights
        val dirLights = frame.directionalLights
        for (i in dirLights.indices) {
            val d = dirLights[i].direction
            dirDirs[i * 4] = d.x; dirDirs[i * 4 + 1] = d.y; dirDirs[i * 4 + 2] = d.z
            val c = dirLights[i].color
            dirCols[i * 4] = c.r
            dirCols[i * 4 + 1] = c.g
            dirCols[i * 4 + 2] = c.b
            dirCols[i * 4 + 3] = dirLights[i].intensity
        }
        shader.setVec4Array("dirDirections", dirDirs)
        shader.setVec4Array("dirColors", dirCols)
        shader.setInt("numDirLights", dirLights.size)

        // Point lights
        val ptLights = frame.pointLights
        for (i in ptLights.indices) {
            val p = ptLights[i].position
            ptPos[i * 4] = p.x
            ptPos[i * 4 + 1] = p.y
            ptPos[i * 4 + 2] = p.z
            val c = ptLights[i].color
            ptCols[i * 4] = c.r
            ptCols[i * 4 + 1] = c.g
            ptCols[i * 4 + 2] = c.b
            ptCols[i * 4 + 3] = ptLights[i].intensity
        }
        shader.setVec4Array("pointPositions", ptPos)
        shader.setVec4Array("pointColors", ptCols)
        shader.setInt("numPointLights", ptLights.size)

        // Shadow
        ensureDummy()
        shader.setMat4(
            "lightSpaceMatrix",
            shadowMap?.lightSpaceMatrices?.getOrNull(0)?.toFloatArray() ?: FloatArray(16)
        )
        // Phong shader 的 shadowMap 是 sampler2D；ShadowMap 是 2D_ARRAY，
        // 不能把 array 纹理绑到该 sampler 的纹理单元，否则绘制触发 GL_INVALID_OPERATION。
        glActiveTexture(GL_TEXTURE2)
        glBindTexture(GL_TEXTURE_2D_ARRAY, 0)
        glBindTexture(GL_TEXTURE_2D, dummyTex2D)
        shader.setInt("shadowMap", 2)

        val shadowFlags = IntArray(4) { i ->
            if (i < dirLights.size && dirLights[i].castsShadows) 1 else 0
        }
        for (i in shadowFlags.indices) shadowFlagVec4[i * 4] = shadowFlags[i].toFloat()
        shader.setVec4Array("dirCastsShadows", shadowFlagVec4)

        shader.setMat4("view", frame.viewMatrix.get(viewArr))
        shader.setMat4("projection", frame.projectionMatrix.get(projArr))

        // 一次性绑定 dummy 并设置 sampler uniform（后续仅在实际有纹理时覆盖绑定）
        bindDummy(6); shader.setInt("normalMap", 6)
        bindDummy(10); shader.setInt("specularMap", 10)
        bindDummy(11); shader.setInt("opacityMap", 11)

        for (item in items) {
            item.modelMatrix.get(modelArr)
            shader.setMat4("model", modelArr)
            shader.setVec3("baseColor", colors.baseColor.r, colors.baseColor.g, colors.baseColor.b)

            for (index in 0 until item.subMeshCount) {
                val sub = item.getSubMesh(index)
                val mesh = sub.getActiveMesh() as? GPUBuffer ?: continue
                val textureOwner = sub.baseMesh ?: mesh
                val material = sub.material

                // Diffuse (unit 0)
                val texture = MaterialTextures.acquire(textureOwner, material.diffuseTexturePath, sRGB = true)
                if (pipeline.showTexture && texture != null) {
                    shader.setInt("useTexture", 1)
                    texture.bind(0)
                    shader.setInt("diffuseTexture", 0)
                } else {
                    shader.setInt("useTexture", 0)
                }

                // Normal map (unit 6)
                val nTex = MaterialTextures.acquire(textureOwner, material.normalTexturePath, sRGB = false)
                shader.setInt("hasNormalMap", if (nTex != null) 1 else 0)
                if (nTex != null) {
                    glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, nTex.id)
                }

                // Specular (unit 10)
                val specTex = MaterialTextures.acquire(textureOwner, material.specularTexturePath, sRGB = true)
                shader.setInt("hasSpecularMap", if (specTex != null) 1 else 0)
                if (specTex != null) {
                    glActiveTexture(GL_TEXTURE10); glBindTexture(GL_TEXTURE_2D, specTex.id)
                }

                // Opacity (unit 11)
                val opTex = MaterialTextures.acquire(textureOwner, material.opacityTexturePath, sRGB = false)
                shader.setInt("hasOpacityMap", if (opTex != null) 1 else 0)
                if (opTex != null) {
                    glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, opTex.id)
                }

                shader.setFloat("opacityFactor", material.opacity)
                shader.setFloat("shininessFactor", material.shininess)
                val sc = material.specularColor
                shader.setVec3("specularColor", sc.r, sc.g, sc.b)
                shader.setFloat("normalScale", material.normalBumpMultiplier)

                // 透明混合
                val needsBlend = material.opacity < 0.999f || material.opacityTexturePath != null
                if (needsBlend) {
                    glEnable(GL_BLEND)
                    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                    glDepthMask(false)
                }

                if (forcePointCloud || mesh.renderMode == GL_POINTS) {
                    glPointSize(effectivePointSize)
                }
                mesh.draw(if (forcePointCloud) GL_POINTS else null)

                if (needsBlend) {
                    glDepthMask(true)
                    glDisable(GL_BLEND)
                }
            }
        }

        glActiveTexture(GL_TEXTURE0)
    }

    fun dispose() {
        if (dummyTex2D != 0) {
            glDeleteTextures(dummyTex2D); dummyTex2D = 0
        }
    }
}
