package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.structure.RenderItem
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

    /** 将可见项就地过滤到可复用的目标列表中（避免每帧分配新列表） */
    fun cullInto(source: List<RenderItem>, vp: Matrix4f, target: MutableList<RenderItem>) {
        fi.set(vp)
        target.clear()
        for (item in source) {
            if (isVisible(item)) target.add(item)
        }
    }

    private fun isVisible(item: RenderItem): Boolean {
        val b = item.bounds
        if (b.isEmpty()) return true
        val mat = item.modelMatrix

        corners[0].set(b.minX, b.minY, b.minZ); corners[1].set(b.maxX, b.minY, b.minZ)
        corners[2].set(b.minX, b.maxY, b.minZ); corners[3].set(b.maxX, b.maxY, b.minZ)
        corners[4].set(b.minX, b.minY, b.maxZ); corners[5].set(b.maxX, b.minY, b.maxZ)
        corners[6].set(b.minX, b.maxY, b.maxZ); corners[7].set(b.maxX, b.maxY, b.maxZ)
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
