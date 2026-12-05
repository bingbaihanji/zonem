package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import org.joml.Vector3f

/** 网格平滑算法集合：Laplacian、Taubin、HC Laplacian、Unsharp Masking。 */
object MeshSmoothing {

    /** Uniform Laplacian 平滑（迭代 [iterations] 次，强度 [lambda]）。 */
    fun laplacianSmooth(
        vertices: List<Vector3f>,
        indices: List<Int>,
        iterations: Int = 5,
        lambda: Float = 0.5f,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<Vector3f> {
        val adj = buildAdjacency(vertices.size, indices)
        var result = vertices.map { Vector3f(it) }
        repeat(iterations) {
            signal.ensureActive()
            signal.onProgress(it / iterations.toFloat(), "平滑")
            val next = result.mapIndexed { i, v ->
                val neigh = adj[i]
                if (neigh.isEmpty()) v
                else {
                    val centroid = Vector3f(); neigh.forEach { centroid.add(result[it]) }
                    centroid.div(neigh.size.toFloat())
                    Vector3f(v).add(Vector3f(centroid).sub(v).mul(lambda))
                }
            }
            result = next
        }
        return result
    }

    /** Taubin λ/μ 平滑（无体积收缩，迭代 [iterations] 次）。 */
    fun taubinSmooth(
        vertices: List<Vector3f>,
        indices: List<Int>,
        iterations: Int = 5,
        lambda: Float = 0.5f,
        mu: Float = -0.53f,
        signal: TaskSignal = TaskSignal.NONE,
    ): List<Vector3f> {
        val adj = buildAdjacency(vertices.size, indices)
        var result = vertices.map { Vector3f(it) }
        repeat(iterations) {
            signal.ensureActive()
            signal.onProgress(it / iterations.toFloat(), "平滑")
            // Positive pass
            result = laplacianStep(result, adj, lambda)
            // Negative pass
            result = laplacianStep(result, adj, mu)
        }
        return result
    }

    private fun laplacianStep(verts: List<Vector3f>, adj: List<List<Int>>, lambda: Float): List<Vector3f> {
        return verts.mapIndexed { i, v ->
            val neigh = adj[i]
            if (neigh.isEmpty()) v
            else {
                val centroid = Vector3f(); neigh.forEach { centroid.add(verts[it]) }
                centroid.div(neigh.size.toFloat())
                Vector3f(v).add(Vector3f(centroid).sub(v).mul(lambda))
            }
        }
    }

    /** Unsharp Masking：增强几何特征。mask = original - smoothed; result = original + strength * mask */
    fun unsharpMask(original: List<Vector3f>, smoothed: List<Vector3f>, strength: Float = 1f): List<Vector3f> {
        return original.mapIndexed { i, v ->
            val mask = Vector3f(v).sub(smoothed[i])
            Vector3f(v).add(mask.mul(strength))
        }
    }

    /** 重新计算逐顶点法线（面加权平均）。 */
    fun recomputeNormals(vertices: List<Vector3f>, indices: List<Int>): List<Vector3f> {
        val normals = Array(vertices.size) { Vector3f() }
        for (ti in indices.indices step 3) {
            val a = vertices[indices[ti]];
            val b = vertices[indices[ti + 1]];
            val c = vertices[indices[ti + 2]]
            val fn = Vector3f(b).sub(a).cross(Vector3f(c).sub(a)).normalize()
            normals[indices[ti]].add(fn)
            normals[indices[ti + 1]].add(fn)
            normals[indices[ti + 2]].add(fn)
        }
        return normals.map { it.normalize() }
    }

    private fun buildAdjacency(n: Int, indices: List<Int>): List<List<Int>> {
        val adj = Array(n) { mutableSetOf<Int>() }
        for (ti in indices.indices step 3) {
            val a = indices[ti];
            val b = indices[ti + 1];
            val c = indices[ti + 2]
            adj[a].add(b); adj[a].add(c); adj[b].add(a); adj[b].add(c); adj[c].add(a); adj[c].add(b)
        }
        return adj.map { it.toList() }
    }
}
