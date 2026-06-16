package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import org.joml.Vector3f

/**
 * Gizmo 拖拽状态机。
 * 管理 Translate Gizmo 的轴拖拽交互：拖拽开始 → 计算位移 → 拖拽结束。
 */
class GizmoController {
    var isDragging = false
        private set

    private var axis = -1
    private var startPos = Vector3f()
    private var targetObj: SceneObject? = null

    fun startDrag(axis: Int, obj: SceneObject) {
        isDragging = true
        this.axis = axis
        startPos.set(obj.transform.position)
        targetObj = obj
    }

    fun update(screenX: Float, screenY: Float, camera: ArcballCamera) {
        val obj = targetObj ?: return
        val (origin, dir) = camera.screenToWorldRay(screenX, screenY, 800, 600)
        val axisVec = when (axis) {
            0 -> Vector3f(1f, 0f, 0f)
            1 -> Vector3f(0f, 1f, 0f)
            else -> Vector3f(0f, 0f, 1f)
        }
        val delta = dir.dot(axisVec) * 10f
        obj.transform.position.set(startPos).add(axisVec.mul(delta, Vector3f()))
        obj.transform.markDirty()
    }

    fun endDrag() {
        isDragging = false
        axis = -1
        targetObj = null
    }
}
