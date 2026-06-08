package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL11.glPointSize
import org.lwjgl.opengl.GL30.*

/** 几何渲染通道：使用多光源 Phong 着色器渲染不透明和透明物体。 */
class GeometryPass {
    private val shader by lazy { ShaderManager.get("phong_multi_light") }

    /** 对可见物体使用多光源 Phong 模型进行渲染。 */
    fun render(
        objects: List<SceneObject>,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val visible = objects.filter { it.visible }
        if (visible.isEmpty()) return

        shader.use()
        val cfg = Config.render
        shader.setFloat("ambientStrength", cfg.ambientStrength)
        shader.setFloat("emissiveIntensity", cfg.emissiveIntensity)
        shader.setFloat("uPointSize", cfg.pointSize)

        // Fog (Phong uses bool fogEnabled)
        shader.setFloat("fogDensity", cfg.fogDensity)
        shader.setVec3("fogColor",
            cfg.fogColor.red.toFloat(), cfg.fogColor.green.toFloat(), cfg.fogColor.blue.toFloat())
        glUniform1i(shader.getUniform("fogEnabled"), if (cfg.fogMode > 0) 1 else 0)

        for (obj in visible) {
            shader.setMat4("model", obj.transform.getMatrix().toFloatArray())
            shader.setMat4("view", viewMatrix.toFloatArray())
            shader.setMat4("projection", projMatrix.toFloatArray())
            shader.setVec3(
                "baseColor",
                cfg.baseColor.red.toFloat(), cfg.baseColor.green.toFloat(), cfg.baseColor.blue.toFloat()
            )

            for (entry in obj.entries) { val gpuBuf = entry.buffer; val texture = entry.diffuseTexture
                if (cfg.showTexture && texture != null) {
                    shader.setInt("useTexture", 1)
                    texture.bind(0)
                    shader.setInt("diffuseTexture", 0)
                } else {
                    shader.setInt("useTexture", 0)
                }
                if (gpuBuf.renderMode == GL_POINTS) {
                    glPointSize(cfg.pointSize)
                }
                gpuBuf.draw()
            }
        }
    }
}
