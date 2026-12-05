package com.bingbaihanji.fxgl3d.view.renderer.pass

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import com.bingbaihanji.fxgl3d.view.renderer.LightManager
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.view.renderer.ShadowMap
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL11.glPointSize
import org.lwjgl.opengl.GL30.*

/** 几何渲染通道：使用 Blinn-Phong 多光源着色器渲染物体。 */
class GeometryPass(
    private val lightManager: LightManager,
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
        shader.setFloat("ambientStrength", cfg.ambientStrength)
        shader.setFloat("emissiveIntensity", cfg.emissiveIntensity)
        shader.setFloat("uPointSize", cfg.pointSize)
        shader.setInt("outputLinear", if (cfg.postProcessing) 1 else 0)
        shader.setVec3("camPos", cameraPos.x, cameraPos.y, cameraPos.z)

        // Fog
        shader.setInt("fogMode", cfg.fogMode)
        shader.setFloat("fogDensity", cfg.fogDensity)
        shader.setVec3(
            "fogColor",
            cfg.fogColor.red.toFloat(), cfg.fogColor.green.toFloat(), cfg.fogColor.blue.toFloat()
        )

        // Clipping plane (world space)
        shader.setInt("clipEnabled", if (cfg.clipPlaneEnabled) 1 else 0)
        shader.setVec4("clipPlane", cfg.clipNormalX, cfg.clipNormalY, cfg.clipNormalZ, -cfg.clipOffset)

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

        // Shadow
        ensureDummy()
        shader.setMat4(
            "lightSpaceMatrix",
            shadowMap?.lightSpaceMatrices?.getOrNull(0)?.toFloatArray() ?: FloatArray(16)
        )
        glActiveTexture(GL_TEXTURE2)
        if (shadowMap != null) shadowMap.bind(2) else glBindTexture(GL_TEXTURE_2D, dummyTex2D)
        shader.setInt("shadowMap", 2)

        val shadowFlags = IntArray(4) { i ->
            if (i < dirLights.size && dirLights[i].castsShadows) 1 else 0
        }
        for (i in shadowFlags.indices) shadowFlagVec4[i * 4] = shadowFlags[i].toFloat()
        shader.setVec4Array("dirCastsShadows", shadowFlagVec4)

        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        // 一次性绑定 dummy 并设置 sampler uniform（后续仅在实际有纹理时覆盖绑定）
        bindDummy(6); shader.setInt("normalMap", 6)
        bindDummy(10); shader.setInt("specularMap", 10)
        bindDummy(11); shader.setInt("opacityMap", 11)

        val modelArr = FloatArray(16)
        for (obj in visible) {
            obj.transform.getMatrix().get(modelArr)
            shader.setMat4("model", modelArr)
            shader.setVec3(
                "baseColor",
                cfg.baseColor.red.toFloat(), cfg.baseColor.green.toFloat(), cfg.baseColor.blue.toFloat()
            )

            // Select LOD level（关闭 LOD 时复位 activeLOD，避免残留低细节缓冲区）
            if (com.bingbaihanji.fxgl3d.util.Config.render.lodEnabled && obj.entries.any { it.lodBuffers != null }) {
                val lodLevel =
                    com.bingbaihanji.fxgl3d.view.renderer.LODSelector.selectLOD(
                        obj.transform,
                        cameraPos,
                        obj.boundingRadius
                    )
                for (entry in obj.entries) entry.activeLOD = lodLevel
            } else {
                for (entry in obj.entries) entry.activeLOD = 0
            }

            for (entry in obj.entries) {
                // entry 顺序不对应 model.meshes（空网格被跳过），必须用记录的原始下标
                val meshMatIdx = obj.model.meshes.getOrNull(entry.meshIndex)?.materialIndex ?: -1
                val mat = if (meshMatIdx in obj.model.materials.indices) obj.model.materials[meshMatIdx] else null
                val gpuBuf = entry.getActiveBuffer();
                val texture = entry.diffuseTexture
                if (cfg.showTexture && texture != null) {
                    shader.setInt("useTexture", 1)
                    texture.bind(0)
                    shader.setInt("diffuseTexture", 0)
                } else {
                    shader.setInt("useTexture", 0)
                }

                // Normal map (unit 6)
                val nTex = entry.normalTexture
                shader.setInt("hasNormalMap", if (nTex != null) 1 else 0)
                if (nTex != null) {
                    glActiveTexture(GL_TEXTURE6); glBindTexture(GL_TEXTURE_2D, nTex.id)
                }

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

                shader.setFloat("opacityFactor", entry.opacity)
                shader.setFloat("shininessFactor", entry.shininess)
                shader.setVec3(
                    "specularColor",
                    mat?.specularColor?.x ?: 1f,
                    mat?.specularColor?.y ?: 1f,
                    mat?.specularColor?.z ?: 1f
                )
                shader.setFloat("normalScale", entry.normalBumpMultiplier)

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
    }
}
