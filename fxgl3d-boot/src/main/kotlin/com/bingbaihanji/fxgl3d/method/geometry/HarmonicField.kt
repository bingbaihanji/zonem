package com.bingbaihanji.fxgl3d.method.geometry

import org.joml.Vector3f

/** 标量谐波场：在网格上求解 Laplace 方程，用于测地线距离近似、热传播等。 */
object HarmonicField {

    /**
     * 求解标量谐波场 Δu = 0。
     * @param constrained 指定顶点索引及其固定值
     * @param iterations 迭代次数
     */
    fun solve(
        vertices: List<Vector3f>,
        indices: List<Int>,
        constrained: Map<Int, Float>,
        iterations: Int = 100
    ): FloatArray {
        val n = vertices.size
        val adj = buildAdjacency(n, indices)
        val field = FloatArray(n)

        // Initialize constrained values
        constrained.forEach { (idx, v) -> field[idx] = v }

        repeat(iterations) {
            for (i in 0 until n) {
                if (i in constrained) continue
                val neigh = adj[i]
                if (neigh.isEmpty()) continue
                var sum = 0f
                neigh.forEach { sum += field[it] }
                field[i] = sum / neigh.size
            }
        }
        return field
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
