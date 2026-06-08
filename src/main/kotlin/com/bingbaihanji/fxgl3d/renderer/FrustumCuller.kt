package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.FrustumIntersection
import org.joml.Matrix4f
import org.joml.Vector3f

class FrustumCuller {
    private val fi = FrustumIntersection()
    private val worldMin = Vector3f()
    private val worldMax = Vector3f()

    fun cull(objects: List<SceneObject>, vp: Matrix4f): List<SceneObject> {
        fi.set(vp)
        return objects.filter { isVisible(it) }
    }

    private fun isVisible(obj: SceneObject): Boolean {
        val (min, max) = obj.model.boundingBox
        val mat = obj.transform.getMatrix()

        val corners = arrayOf(
            Vector3f(min.x, min.y, min.z), Vector3f(max.x, min.y, min.z),
            Vector3f(min.x, max.y, min.z), Vector3f(max.x, max.y, min.z),
            Vector3f(min.x, min.y, max.z), Vector3f(max.x, min.y, max.z),
            Vector3f(min.x, max.y, max.z), Vector3f(max.x, max.y, max.z),
        )
        worldMin.set(Float.MAX_VALUE)
        worldMax.set(-Float.MAX_VALUE)
        for (c in corners) {
            mat.transformPosition(c, c)
            worldMin.min(c)
            worldMax.max(c)
        }
        return fi.testAab(worldMin, worldMax)
    }
}
