package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.view.renderer.TrackballSphere
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f

/**
 * Trackball 球体渲染器。
 * 在选中对象周围绘制旋转参考球（由 3 个轴对齐的经纬圆组成）。
 */
class TrackballRenderer(private val trackball: TrackballSphere) {
    fun render(
        selectedObject: SceneObject?,
        modelCenter: Vector3f,
        trackballRadius: Float,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val shader = ShaderManager.get("overlay_simple")
        shader.use()
        // Use per-object data when available, fall back to global
        val obj = selectedObject
        val center = if (obj != null) obj.modelCenter else modelCenter
        val pos = if (obj != null)
            obj.transform.getMatrix().transformPosition(Vector3f(center))
        else
            Vector3f(center)
        val radius = obj?.boundingRadius ?: trackballRadius
        val scl = radius * (obj?.transform?.scale?.x ?: 1f).coerceAtLeast(0.01f)
        val model = Matrix4f().translate(pos).scale(scl)
        shader.setMat4("model", model.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())
        trackball.draw()
    }
}
