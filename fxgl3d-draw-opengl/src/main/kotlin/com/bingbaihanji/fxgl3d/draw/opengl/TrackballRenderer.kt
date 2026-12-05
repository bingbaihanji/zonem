package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderFrame
import com.bingbaihanji.fxgl3d.api.structure.RenderItem
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f

/**
 * Trackball 球体渲染器。
 * 在选中对象周围绘制旋转参考球（由 3 个轴对齐的经纬圆组成）。
 */
class TrackballRenderer(private val trackball: TrackballSphere) {
    fun render(frame: RenderFrame, selected: RenderItem?) {
        val shader = ShaderManager.get("overlay_simple")
        shader.use()
        val overlay = frame.overlay
        val center = overlay.trackballCenter
        val scale = (selected?.scaleX ?: 1f).coerceAtLeast(0.01f)
        val model = Matrix4f().translate(center).scale(overlay.trackballRadius * scale)
        shader.setMat4("model", model.toFloatArray())
        shader.setMat4("view", frame.viewMatrix.toFloatArray())
        shader.setMat4("projection", frame.projectionMatrix.toFloatArray())
        trackball.draw()
    }
}
