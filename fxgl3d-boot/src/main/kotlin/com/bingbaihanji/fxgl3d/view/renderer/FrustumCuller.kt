package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.controller.SceneObject
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import org.joml.Vector3f

class FrustumCuller {
    private val fi = FrustumIntersection()
    private val worldMin = Vector3f()
    private val worldMax = Vector3f()

    // Pre-allocated corner arrays to avoid per-frame allocations
    private val corners = Array(8) { Vector3f() }
    private val transformed = Array(8) { Vector3f() }

    fun cull(objects: List<SceneObject>, vp: Matrix4f): List<SceneObject> {
        fi.set(vp)
        return objects.filter { isVisible(it) }
    }

    /** 将可见对象就地过滤到可复用的目标列表中（避免每帧分配新列表） */
    fun cullInto(source: List<SceneObject>, vp: Matrix4f, target: MutableList<SceneObject>) {
        fi.set(vp)
        target.clear()
        for (obj in source) {
            if (isVisible(obj)) target.add(obj)
        }
    }

    private fun isVisible(obj: SceneObject): Boolean {
        val (min, max) = obj.model.boundingBox
        val mat = obj.transform.getMatrix()

        corners[0].set(min.x, min.y, min.z); corners[1].set(max.x, min.y, min.z)
        corners[2].set(min.x, max.y, min.z); corners[3].set(max.x, max.y, min.z)
        corners[4].set(min.x, min.y, max.z); corners[5].set(max.x, min.y, max.z)
        corners[6].set(min.x, max.y, max.z); corners[7].set(max.x, max.y, max.z)
        worldMin.set(Float.MAX_VALUE)
        worldMax.set(-Float.MAX_VALUE)
        for (i in 0 until 8) {
            mat.transformPosition(corners[i], transformed[i])
            worldMin.min(transformed[i])
            worldMax.max(transformed[i])
        }
        return fi.testAab(worldMin, worldMax)
    }
}
