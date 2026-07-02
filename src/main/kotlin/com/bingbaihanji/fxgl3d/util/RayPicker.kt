package com.bingbaihanji.fxgl3d.util

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.min

/** 射线拾取工具，通过射线与场景对象求交实现点击选择 */
object RayPicker {

    data class HitResult(
        val sceneObject: SceneObject,
        val meshIndex: Int,
        val distance: Float,
        val point: Vector3f,
    )

    /** 从射线原点沿方向发射射线，检测与场景中可见对象的交点 */
    fun pick(
        rayOrigin: Vector3f,
        rayDir: Vector3f,
        objects: List<SceneObject>,
    ): HitResult? {
        var best: HitResult? = null

        for (obj in objects) {
            if (!obj.visible) continue

            val (bbMin, bbMax) = obj.model.boundingBox
            val transformed = obj.transform.getMatrix()

            val corners = arrayOf(
                Vector3f(bbMin.x, bbMin.y, bbMin.z),
                Vector3f(bbMin.x, bbMin.y, bbMax.z),
                Vector3f(bbMin.x, bbMax.y, bbMin.z),
                Vector3f(bbMin.x, bbMax.y, bbMax.z),
                Vector3f(bbMax.x, bbMin.y, bbMin.z),
                Vector3f(bbMax.x, bbMin.y, bbMax.z),
                Vector3f(bbMax.x, bbMax.y, bbMin.z),
                Vector3f(bbMax.x, bbMax.y, bbMax.z),
            )
            val tMin = Vector3f(Float.MAX_VALUE)
            val tMax = Vector3f(-Float.MAX_VALUE)
            for (c in corners) {
                val wc = c.mulPosition(transformed, Vector3f())
                tMin.min(wc)
                tMax.max(wc)
            }

            if (!rayIntersectsAABB(rayOrigin, rayDir, tMin, tMax)) continue

            for ((mi, mesh) in obj.model.meshes.withIndex()) {
                val verts = mesh.vertices
                val indices = mesh.indices
                if (indices.isEmpty()) continue

                for (ti in indices.indices step 3) {
                    if (ti + 2 >= indices.size) break
                    val i0 = indices[ti]
                    val i1 = indices[ti + 1]
                    val i2 = indices[ti + 2]
                    val v0 = transformVertex(verts[i0], transformed)
                    val v1 = transformVertex(verts[i1], transformed)
                    val v2 = transformVertex(verts[i2], transformed)

                    val dist = rayTriangleIntersect(rayOrigin, rayDir, v0, v1, v2)
                    if (dist != null && dist > 0.001f) {
                        if (best == null || dist < best.distance) {
                            best = HitResult(obj, mi, dist, Vector3f(rayOrigin).add(rayDir.mul(dist, Vector3f())))
                        }
                    }
                }
            }
        }
        return best
    }

    private fun transformVertex(v: Vertex, mat: org.joml.Matrix4f): Vector3f =
        v.position.mulPosition(mat, Vector3f())

    /** 射线与三角形求交，返回交点距离，无交点则返回 null */
    fun rayTriangleIntersect(
        orig: Vector3f, dir: Vector3f,
        v0: Vector3f, v1: Vector3f, v2: Vector3f,
    ): Float? {
        val eps = 1e-6f
        val edge1 = Vector3f(v1).sub(v0)
        val edge2 = Vector3f(v2).sub(v0)
        val h = Vector3f(dir).cross(edge2)
        val a = edge1.dot(h)
        if (a > -eps && a < eps) return null

        val f = 1f / a
        val s = Vector3f(orig).sub(v0)
        val u = f * s.dot(h)
        if (u < 0f || u > 1f) return null

        val q = Vector3f(s).cross(edge1)
        val v = f * dir.dot(q)
        if (v < 0f || u + v > 1f) return null

        val t = f * edge2.dot(q)
        return if (t > eps) t else null
    }

    /** 射线与轴对齐包围盒求交检测 */
    fun rayIntersectsAABB(
        origin: Vector3f, dir: Vector3f,
        bbMin: Vector3f, bbMax: Vector3f,
    ): Boolean {
        var tMin = Float.NEGATIVE_INFINITY
        var tMax = Float.POSITIVE_INFINITY

        for (i in 0..2) {
            val o = origin[i]
            val d = dir[i]
            val bMin = bbMin[i]
            val bMax = bbMax[i]
            if (kotlin.math.abs(d) < 1e-6f) {
                if (o < bMin || o > bMax) return false
            } else {
                var t1 = (bMin - o) / d
                var t2 = (bMax - o) / d
                if (t1 > t2) {
                    val tmp = t1; t1 = t2; t2 = tmp
                }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return false
            }
        }
        return tMax >= 0f
    }
}
