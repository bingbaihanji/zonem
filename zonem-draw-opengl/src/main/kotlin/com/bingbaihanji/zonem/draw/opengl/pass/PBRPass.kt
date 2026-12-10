package com.bingbaihanji.zonem.draw.opengl.pass

import com.bingbaihanji.zonem.draw.opengl.ShaderManager
import com.bingbaihanji.zonem.api.structure.RenderFrame
import com.bingbaihanji.zonem.api.structure.RenderItem
import com.bingbaihanji.zonem.draw.opengl.graphics.EnvironmentMap
import com.bingbaihanji.zonem.draw.opengl.graphics.GPUBuffer
import com.bingbaihanji.zonem.draw.opengl.graphics.MaterialTextures
import com.bingbaihanji.zonem.util.toFloatArray
import com.bingbaihanji.zonem.draw.opengl.ShadowMap
import org.lwjgl.opengl.GL11.glPointSize
import org.lwjgl.opengl.GL30.*

/** 基于物理的渲染（PBR）通道，支持 IBL、阴影与多光源。 */
class PBRPass(
    private val shadowMap: ShadowMap?,
    private val envMap: EnvironmentMap?,
) {
    private val shader by lazy { ShaderManager.get("pbr") }
    private var dummyCubemap = 0
    private var dummyTex2D = 0
    private var dummiesCreated = false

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

    private fun ensureDummyTextures() {
        if (dummiesCreated) return
        // 1x1 black cubemap (must use sized internal format for core profile)
        dummyCubemap = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, dummyCubemap)
        for (i in 0 until 6) {
            glTexImage2D(
                GL_TEXTURE_CUBE_MAP_POSITIVE_X + i,
                0,
                GL_RGB16F,  // sized HDR format
                1, 1, 0,
                GL_RGB, GL_FLOAT,
                floatArrayOf(0f, 0f, 0f)
            )
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        // 1x1 black 2D
        dummyTex2D = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, dummyTex2D)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, 1, 1, 0, GL_RGB, GL_FLOAT, floatArrayOf(0f, 0f, 0f))
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        dummiesCreated = true
    }

    /** 使用 PBR 着色器渲染场景，设置相机、光照、阴影与 IBL 参数。 */
    fun render(frame: RenderFrame, items: List<RenderItem>) {
        if (items.isEmpty()) return

        shader.use()
        val settings = frame.settings
        val pipeline = settings.pipeline
        val debug = settings.debug
        val fog = settings.fog
        val colors = settings.colors

        // 点云化:三角形网格强制按顶点绘制(对齐 Android SceneMode POINTCLOUD)
        val forcePointCloud = debug.showPointCloud
        // 点径对齐 Android(3px@1080p)的视觉比例;桌面窗口更小,默认约 1.6px,可由“点云大小”调节
        val effectivePointSize = if (forcePointCloud) maxOf(1.0f, debug.pointSize * 2.0f) else debug.pointSize
        shader.setFloat("uPointSize", effectivePointSize)
        shader.setInt("outputLinear", if (pipeline.postProcessing) 1 else 0)

        // Camera
        shader.setVec3("camPos", frame.cameraPosition.x, frame.cameraPosition.y, frame.cameraPosition.z)

        // Fog
        shader.setInt("fogMode", fog.fogMode)
        shader.setFloat("fogDensity", fog.fogDensity)
        shader.setFloat("fogHeightFalloff", fog.fogHeightFalloff)
        shader.setVec3("fogColor", colors.fogColor.r, colors.fogColor.g, colors.fogColor.b)

        // Clipping plane (world space)
        shader.setInt("clipEnabled", if (pipeline.clipPlaneEnabled) 1 else 0)
        shader.setVec4(
            "clipPlane",
            pipeline.clipNormalX, pipeline.clipNormalY, pipeline.clipNormalZ, -pipeline.clipOffset
        )

        // Ambient
        val ambient = frame.ambientColor
        shader.setVec3("ambientColor", ambient.r, ambient.g, ambient.b)
        shader.setFloat("ambientIntensity", settings.lighting.ambientStrength)
        shader.setFloat("emissiveIntensity", settings.lighting.emissiveIntensity)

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

        ensureDummyTextures()

        // Shadow (CSM — use dummy if not available)
        val sm = shadowMap
        if (sm != null && sm.depthArray != 0) {
            for (c in 0 until sm.lightSpaceMatrices.size) {
                shader.setMat4("lightSpaceMatrices[$c]", sm.lightSpaceMatrices[c].toFloatArray())
            }
            glUniform4f(
                shader.getUniform("cascadeSplits"),
                sm.cascadeSplits.getOrElse(0) { 1f },
                sm.cascadeSplits.getOrElse(1) { 10f },
                sm.cascadeSplits.getOrElse(2) { 50f },
                sm.cascadeSplits.getOrElse(3) { 100f })
            glActiveTexture(GL_TEXTURE2)
            sm.bind(2)
            shader.setInt("shadowMap", 2)
        } else {
            for (c in 0 until 3) shader.setMat4("lightSpaceMatrices[$c]", FloatArray(16))
            glUniform4f(shader.getUniform("cascadeSplits"), 1f, 10f, 50f, 100f)
            glActiveTexture(GL_TEXTURE2)
            glBindTexture(GL_TEXTURE_2D_ARRAY, dummyTex2D)
            shader.setInt("shadowMap", 2)
        }

        // IBL (always bind samplers — use dummy if not loaded)
        val hasIBL = envMap?.isLoaded == true
        shader.setInt("useIBL", if (hasIBL) 1 else 0)
        glActiveTexture(GL_TEXTURE3)
        glBindTexture(GL_TEXTURE_CUBE_MAP, if (hasIBL) envMap!!.irradianceMap else dummyCubemap)
        shader.setInt("irradianceMap", 3)
        glActiveTexture(GL_TEXTURE4)
        glBindTexture(GL_TEXTURE_CUBE_MAP, if (hasIBL) envMap!!.prefilterMap else dummyCubemap)
        shader.setInt("prefilterMap", 4)
        glActiveTexture(GL_TEXTURE5)
        glBindTexture(GL_TEXTURE_2D, if (hasIBL) envMap!!.brdfLUT else dummyTex2D)
        shader.setInt("brdfLUT", 5)

        // Shadow-casting flags for directional lights
        val shadowFlags = IntArray(4) { i ->
            if (i < dirLights.size && dirLights[i].castsShadows) 1 else 0
        }
        for (i in shadowFlags.indices) shadowFlagVec4[i * 4] = shadowFlags[i].toFloat()
        shader.setVec4Array("dirCastsShadows", shadowFlagVec4)

        shader.setMat4("view", frame.viewMatrix.get(viewArr))
        shader.setMat4("projection", frame.projectionMatrix.get(projArr))

        // 一次性绑定 dummy 并设置所有可选纹理单元的 sampler uniform
        bindDummy(6); shader.setInt("normalMap", 6)
        bindDummy(7); shader.setInt("metallicRoughnessMap", 7)
        bindDummy(8); shader.setInt("aoMap", 8)
        bindDummy(9); shader.setInt("emissiveMap", 9)
        bindDummy(10); shader.setInt("specularMap", 10)
        bindDummy(11); shader.setInt("opacityMap", 11)
        bindDummy(12); shader.setInt("roughnessMap", 12)
        bindDummy(13); shader.setInt("metallicMap", 13)

        for (item in items) {
            shader.setInt("useMaterialOverride", if (item.isMaterialOverride) 1 else 0)
            item.modelMatrix.get(modelArr)
            shader.setMat4("model", modelArr)
            shader.setVec3("baseColor", colors.baseColor.r, colors.baseColor.g, colors.baseColor.b)

            for (index in 0 until item.subMeshCount) {
                val sub = item.getSubMesh(index)
                val mesh = sub.getActiveMesh() as? GPUBuffer ?: continue
                val textureOwner = sub.baseMesh ?: mesh
                val material = sub.material

                // Diffuse (unit 0)
                val diffTex = MaterialTextures.acquire(textureOwner, material.diffuseTexturePath, sRGB = true)
                if (pipeline.showTexture && diffTex != null) {
                    shader.setInt("useTexture", 1)
                    diffTex.bind(0)
                    shader.setInt("diffuseTexture", 0)
                } else {
                    shader.setInt("useTexture", 0)
                    glActiveTexture(GL_TEXTURE0)
                    glBindTexture(GL_TEXTURE_2D, dummyTex2D)
                }

                // Normal map (unit 6) — sampler already set, only override if present
                val nTex = MaterialTextures.acquire(textureOwner, material.normalTexturePath, sRGB = false)
                shader.setInt("hasNormalMap", if (nTex != null) 1 else 0)
                if (nTex != null) {
                    glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, nTex.id)
                }

                // MetallicRoughness (unit 7)
                val mrTex = MaterialTextures.acquire(textureOwner, material.metallicRoughnessTexturePath, sRGB = false)
                shader.setInt("hasMetallicRoughnessMap", if (mrTex != null) 1 else 0)
                if (mrTex != null) {
                    glActiveTexture(GL_TEXTURE7); glBindTexture(GL_TEXTURE_2D, mrTex.id)
                }

                // AO (unit 8)
                val aoTex = MaterialTextures.acquire(textureOwner, material.aoTexturePath, sRGB = false)
                shader.setInt("hasAoMap", if (aoTex != null) 1 else 0)
                if (aoTex != null) {
                    glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, aoTex.id)
                }

                // Emissive (unit 9)
                val emTex = MaterialTextures.acquire(textureOwner, material.emissiveTexturePath, sRGB = true)
                shader.setInt("hasEmissiveMap", if (emTex != null) 1 else 0)
                if (emTex != null) {
                    glActiveTexture(GL_TEXTURE9); glBindTexture(GL_TEXTURE_2D, emTex.id)
                }

                // Emissive factor from material
                val ef = material.emissiveFactor
                shader.setVec3("emissiveFactor", ef.r, ef.g, ef.b)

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

                // Roughness (unit 12)
                val roughTex = MaterialTextures.acquire(textureOwner, material.roughnessTexturePath, sRGB = false)
                shader.setInt("hasRoughnessMap", if (roughTex != null) 1 else 0)
                if (roughTex != null) {
                    glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, roughTex.id)
                }

                // Metallic (unit 13)
                val metTex = MaterialTextures.acquire(textureOwner, material.metallicTexturePath, sRGB = false)
                shader.setInt("hasMetallicMap", if (metTex != null) 1 else 0)
                if (metTex != null) {
                    glActiveTexture(GL_TEXTURE13); glBindTexture(GL_TEXTURE_2D, metTex.id)
                }

                // 材质标量
                shader.setFloat("opacityFactor", material.opacity)
                shader.setFloat("shininess", material.shininess)
                shader.setFloat("normalScale", material.normalBumpMultiplier)
                shader.setInt("useSpecularWorkflow", if (material.hasSpecularSourceMaterial) 1 else 0)

                // PBR scalar params (fallback when no texture)
                shader.setFloat("metallic", material.metallic)
                shader.setFloat("roughness", material.roughness)
                shader.setFloat("ao", material.ao)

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
        if (dummyCubemap != 0) {
            glDeleteTextures(dummyCubemap); dummyCubemap = 0
        }
    }
}
