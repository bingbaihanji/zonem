package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.graphics.EnvironmentMap
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import com.bingbaihanji.fxgl3d.view.renderer.LightManager
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.view.renderer.ShadowMap
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.glPointSize
import org.lwjgl.opengl.GL30.*

/** 基于物理的渲染（PBR）通道，支持 IBL、阴影与多光源。 */
class PBRPass(
    private val lightManager: LightManager,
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
    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        cameraPos: Vector3f,
    ) {
        val visible = objects.filter { it.visible }
        if (visible.isEmpty()) return

        shader.use()
        val cfg = Config.render
        shader.setFloat("uPointSize", cfg.pointSize)
        shader.setInt("outputLinear", if (cfg.postProcessing) 1 else 0)

        // Camera
        shader.setVec3("camPos", cameraPos.x, cameraPos.y, cameraPos.z)

        // Fog
        shader.setInt("fogMode", cfg.fogMode)
        shader.setFloat("fogDensity", cfg.fogDensity)
        shader.setFloat("fogHeightFalloff", cfg.fogHeightFalloff)
        shader.setVec3(
            "fogColor",
            cfg.fogColor.red.toFloat(), cfg.fogColor.green.toFloat(), cfg.fogColor.blue.toFloat()
        )

        // Clipping plane (world space)
        shader.setInt("clipEnabled", if (cfg.clipPlaneEnabled) 1 else 0)
        shader.setVec4("clipPlane", cfg.clipNormalX, cfg.clipNormalY, cfg.clipNormalZ, -cfg.clipOffset)

        // Ambient
        val ambient = lightManager.ambientColor
        shader.setVec3("ambientColor", ambient.x, ambient.y, ambient.z)
        shader.setFloat("ambientIntensity", cfg.ambientStrength)
        shader.setFloat("emissiveIntensity", cfg.emissiveIntensity)

        // Directional lights
        val dirLights = lightManager.directionalLights
        for (i in dirLights.indices) {
            val d = dirLights[i].direction
            dirDirs[i * 4] = d.x; dirDirs[i * 4 + 1] = d.y; dirDirs[i * 4 + 2] = d.z
            dirCols[i * 4] = dirLights[i].color.x
            dirCols[i * 4 + 1] = dirLights[i].color.y
            dirCols[i * 4 + 2] = dirLights[i].color.z
            dirCols[i * 4 + 3] = dirLights[i].intensity
        }
        shader.setVec4Array("dirDirections", dirDirs)
        shader.setVec4Array("dirColors", dirCols)
        shader.setInt("numDirLights", dirLights.size)

        // Point lights
        val ptLights = lightManager.pointLights
        for (i in ptLights.indices) {
            ptPos[i * 4] = ptLights[i].position.x
            ptPos[i * 4 + 1] = ptLights[i].position.y
            ptPos[i * 4 + 2] = ptLights[i].position.z
            ptCols[i * 4] = ptLights[i].color.x
            ptCols[i * 4 + 1] = ptLights[i].color.y
            ptCols[i * 4 + 2] = ptLights[i].color.z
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
        glBindTexture(GL_TEXTURE_CUBE_MAP, if (hasIBL) envMap.irradianceMap else dummyCubemap)
        shader.setInt("irradianceMap", 3)
        glActiveTexture(GL_TEXTURE4)
        glBindTexture(GL_TEXTURE_CUBE_MAP, if (hasIBL) envMap.prefilterMap else dummyCubemap)
        shader.setInt("prefilterMap", 4)
        glActiveTexture(GL_TEXTURE5)
        glBindTexture(GL_TEXTURE_2D, if (hasIBL) envMap.brdfLUT else dummyTex2D)
        shader.setInt("brdfLUT", 5)

        // Shadow-casting flags for directional lights
        val shadowFlags = IntArray(4) { i ->
            if (i < dirLights.size && dirLights[i].castsShadows) 1 else 0
        }
        for (i in shadowFlags.indices) shadowFlagVec4[i * 4] = shadowFlags[i].toFloat()
        shader.setVec4Array("dirCastsShadows", shadowFlagVec4)

        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        // 一次性绑定 dummy 并设置所有可选纹理单元的 sampler uniform
        bindDummy(6); shader.setInt("normalMap", 6)
        bindDummy(7); shader.setInt("metallicRoughnessMap", 7)
        bindDummy(8); shader.setInt("aoMap", 8)
        bindDummy(9); shader.setInt("emissiveMap", 9)
        bindDummy(10); shader.setInt("specularMap", 10)
        bindDummy(11); shader.setInt("opacityMap", 11)
        bindDummy(12); shader.setInt("roughnessMap", 12)
        bindDummy(13); shader.setInt("metallicMap", 13)

        val modelArr = FloatArray(16)
        for (obj in visible) {
            shader.setInt("useMaterialOverride", if (obj.materialOverride) 1 else 0)
            obj.transform.getMatrix().get(modelArr)
            shader.setMat4("model", modelArr)
            shader.setVec3(
                "baseColor",
                cfg.baseColor.red.toFloat(),
                cfg.baseColor.green.toFloat(),
                cfg.baseColor.blue.toFloat()
            )

            // Select LOD level（关闭 LOD 时复位 activeLOD，避免残留低细节缓冲区）
            if (Config.render.lodEnabled && obj.entries.any { it.lodBuffers != null }) {
                val radius = obj.boundingRadius
                val lodLevel =
                    com.bingbaihanji.fxgl3d.view.renderer.LODSelector.selectLOD(obj.transform, cameraPos, radius)
                for (entry in obj.entries) entry.activeLOD = lodLevel
            } else {
                for (entry in obj.entries) entry.activeLOD = 0
            }

            for (entry in obj.entries) {
                // entry 顺序不对应 model.meshes（空网格被跳过），必须用记录的原始下标
                val meshMatIdx = obj.model.meshes.getOrNull(entry.meshIndex)?.materialIndex ?: -1
                val mat = if (meshMatIdx in obj.model.materials.indices) obj.model.materials[meshMatIdx] else null
                val gpuBuf = entry.getActiveBuffer()

                // Diffuse (unit 0)
                val diffTex = entry.diffuseTexture
                if (cfg.showTexture && diffTex != null) {
                    shader.setInt("useTexture", 1)
                    diffTex.bind(0)
                    shader.setInt("diffuseTexture", 0)
                } else {
                    shader.setInt("useTexture", 0)
                    glActiveTexture(GL_TEXTURE0)
                    glBindTexture(GL_TEXTURE_2D, dummyTex2D)
                }

                // Normal map (unit 6) — sampler already set, only override if present
                val nTex = entry.normalTexture
                shader.setInt("hasNormalMap", if (nTex != null) 1 else 0)
                if (nTex != null) {
                    glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, nTex.id)
                }

                // MetallicRoughness (unit 7)
                val mrTex = entry.metallicRoughnessTexture
                shader.setInt("hasMetallicRoughnessMap", if (mrTex != null) 1 else 0)
                if (mrTex != null) {
                    glActiveTexture(GL_TEXTURE7); glBindTexture(GL_TEXTURE_2D, mrTex.id)
                }

                // AO (unit 8)
                val aoTex = entry.aoTexture
                shader.setInt("hasAoMap", if (aoTex != null) 1 else 0)
                if (aoTex != null) {
                    glActiveTexture(GL_TEXTURE8); glBindTexture(GL_TEXTURE_2D, aoTex.id)
                }

                // Emissive (unit 9)
                val emTex = entry.emissiveTexture
                shader.setInt("hasEmissiveMap", if (emTex != null) 1 else 0)
                if (emTex != null) {
                    glActiveTexture(GL_TEXTURE9); glBindTexture(GL_TEXTURE_2D, emTex.id)
                }

                // Emissive factor from material
                val ef = mat?.emissiveFactor ?: org.joml.Vector3f(0f, 0f, 0f)
                shader.setVec3("emissiveFactor", ef.x, ef.y, ef.z)

                // Specular (unit 10)
                val specTex = entry.specularTexture
                shader.setInt("hasSpecularMap", if (specTex != null) 1 else 0)
                if (specTex != null) {
                    glActiveTexture(GL_TEXTURE10); glBindTexture(GL_TEXTURE_2D, specTex.id)
                }

                // Opacity (unit 11)
                val opTex = entry.opacityTexture
                shader.setInt("hasOpacityMap", if (opTex != null) 1 else 0)
                if (opTex != null) {
                    glActiveTexture(GL_TEXTURE11); glBindTexture(GL_TEXTURE_2D, opTex.id)
                }

                // Roughness (unit 12)
                val roughTex = entry.roughnessTexture
                shader.setInt("hasRoughnessMap", if (roughTex != null) 1 else 0)
                if (roughTex != null) {
                    glActiveTexture(GL_TEXTURE12); glBindTexture(GL_TEXTURE_2D, roughTex.id)
                }

                // Metallic (unit 13)
                val metTex = entry.metallicTexture
                shader.setInt("hasMetallicMap", if (metTex != null) 1 else 0)
                if (metTex != null) {
                    glActiveTexture(GL_TEXTURE13); glBindTexture(GL_TEXTURE_2D, metTex.id)
                }

                // 材质标量
                shader.setFloat("opacityFactor", entry.opacity)
                shader.setFloat("shininess", entry.shininess)
                shader.setFloat("normalScale", entry.normalBumpMultiplier)
                shader.setInt("useSpecularWorkflow", if (entry.hasSpecularSourceMaterial) 1 else 0)

                // PBR scalar params (fallback when no texture)
                shader.setFloat("metallic", mat?.metallic ?: 0.0f)
                shader.setFloat("roughness", mat?.roughness ?: 0.5f)
                shader.setFloat("ao", mat?.ao ?: 1.0f)

                // 透明混合
                val needsBlend = entry.opacity < 0.999f || entry.opacityTexture != null
                if (needsBlend) {
                    glEnable(GL_BLEND)
                    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
                    glDepthMask(false)
                }

                if (gpuBuf.renderMode == GL_POINTS) {
                    glPointSize(cfg.pointSize)
                }
                gpuBuf.draw()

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
