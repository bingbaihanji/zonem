package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal

/** Loop 细分（三角形网格）。每轮 1→4 分裂。 */
object LoopSubdivision {

    fun subdivide(vertices: FloatArray, indices: IntArray, iterations: Int = 1, signal: TaskSignal = TaskSignal.NONE): Pair<FloatArray, IntArray> {
        var verts = vertices
        var idxs = indices
        repeat(iterations) {
            signal.ensureActive()
            signal.onProgress(it / iterations.toFloat(), "Loop 细分")
            val r = subdivideOnce(verts, idxs); verts = r.first; idxs = r.second
        }
        return Pair(verts, idxs)
    }

    private fun subdivideOnce(vertices: FloatArray, indices: IntArray): Pair<FloatArray, IntArray> {
        val vCount = vertices.size / 3
        val tCount = indices.size / 3

        fun edgeKey(a: Int, b: Int): Long =
            if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()

        // Count edge occurrences for boundary detection
        val edgeCount = HashMap<Long, Int>()
        for (ti in 0 until tCount) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            edgeCount[edgeKey(a, b)] = (edgeCount[edgeKey(a, b)] ?: 0) + 1
            edgeCount[edgeKey(b, c)] = (edgeCount[edgeKey(b, c)] ?: 0) + 1
            edgeCount[edgeKey(c, a)] = (edgeCount[edgeKey(c, a)] ?: 0) + 1
        }

        // Build edge-to-opposite-vertices mapping
        data class EdgeInfo(var opA: Int = -1, var opB: Int = -1)

        val edgeInfo = HashMap<Long, EdgeInfo>()
        for (ti in 0 until tCount) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            for ((v0, v1) in listOf(a to b, b to c, c to a)) {
                val k = edgeKey(v0, v1)
                val info = edgeInfo.getOrPut(k) { EdgeInfo() }
                val opp = listOf(a, b, c).first { it != v0 && it != v1 }
                if (info.opA < 0) info.opA = opp else info.opB = opp
            }
        }

        // Create mid-edge vertices
        val edgeMap = HashMap<Long, Int>()
        val edgeBoundary = HashMap<Long, Boolean>()
        val edgeMidVerts = ArrayList<Float>()

        for (ti in 0 until tCount) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            for ((v0, v1) in listOf(a to b, b to c, c to a)) {
                val k = edgeKey(v0, v1)
                if (k in edgeMap) continue
                val isBoundary = (edgeCount[k] ?: 0) == 1
                edgeBoundary[k] = isBoundary
                edgeMap[k] = vCount + edgeMidVerts.size / 3

                if (isBoundary) {
                    edgeMidVerts.add((vertices[v0 * 3] + vertices[v1 * 3]) * 0.5f)
                    edgeMidVerts.add((vertices[v0 * 3 + 1] + vertices[v1 * 3 + 1]) * 0.5f)
                    edgeMidVerts.add((vertices[v0 * 3 + 2] + vertices[v1 * 3 + 2]) * 0.5f)
                } else {
                    val info = edgeInfo[k]!!
                    val opA = info.opA;
                    val opB = info.opB
                    edgeMidVerts.add(3f / 8f * (vertices[v0 * 3] + vertices[v1 * 3]) + 1f / 8f * (vertices[opA * 3] + vertices[opB * 3]))
                    edgeMidVerts.add(3f / 8f * (vertices[v0 * 3 + 1] + vertices[v1 * 3 + 1]) + 1f / 8f * (vertices[opA * 3 + 1] + vertices[opB * 3 + 1]))
                    edgeMidVerts.add(3f / 8f * (vertices[v0 * 3 + 2] + vertices[v1 * 3 + 2]) + 1f / 8f * (vertices[opA * 3 + 2] + vertices[opB * 3 + 2]))
                }
            }
        }

        // Build neighbor lists for even vertex update
        val neighbors = Array(vCount) { HashSet<Int>() }
        for (ti in 0 until tCount) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            neighbors[a].add(b); neighbors[a].add(c)
            neighbors[b].add(a); neighbors[b].add(c)
            neighbors[c].add(a); neighbors[c].add(b)
        }

        // Update original vertex positions (even vertices)
        val newVerts = ArrayList<Float>()
        for (vi in 0 until vCount) {
            val nbrs = neighbors[vi].toList()
            val n = nbrs.size
            if (n == 0) {
                newVerts.add(vertices[vi * 3]); newVerts.add(vertices[vi * 3 + 1]); newVerts.add(vertices[vi * 3 + 2])
                continue
            }
            val onBoundary = nbrs.any { edgeBoundary[edgeKey(vi, it)] == true }
            if (onBoundary) {
                val bNbrs = nbrs.filter { edgeBoundary[edgeKey(vi, it)] == true }
                if (bNbrs.size < 2) {
                    // Corner vertex: use simple midpoint with any boundary neighbor
                    val sumNbr = if (bNbrs.isNotEmpty()) bNbrs[0] else nbrs[0]
                    newVerts.add(vertices[vi * 3] * 0.75f + vertices[sumNbr * 3] * 0.25f)
                    newVerts.add(vertices[vi * 3 + 1] * 0.75f + vertices[sumNbr * 3 + 1] * 0.25f)
                    newVerts.add(vertices[vi * 3 + 2] * 0.75f + vertices[sumNbr * 3 + 2] * 0.25f)
                } else {
                    newVerts.add(vertices[vi * 3] * 0.75f + (vertices[bNbrs[0] * 3] + vertices[bNbrs[1] * 3]) * 0.125f)
                    newVerts.add(vertices[vi * 3 + 1] * 0.75f + (vertices[bNbrs[0] * 3 + 1] + vertices[bNbrs[1] * 3 + 1]) * 0.125f)
                    newVerts.add(vertices[vi * 3 + 2] * 0.75f + (vertices[bNbrs[0] * 3 + 2] + vertices[bNbrs[1] * 3 + 2]) * 0.125f)
                }
            } else {
                val beta = if (n == 3) 3f / 16f else 3f / (8f * n)
                val oneMinusNBeta = 1f - n * beta
                var sx = vertices[vi * 3] * oneMinusNBeta
                var sy = vertices[vi * 3 + 1] * oneMinusNBeta
                var sz = vertices[vi * 3 + 2] * oneMinusNBeta
                for (nb in nbrs) {
                    sx += vertices[nb * 3] * beta; sy += vertices[nb * 3 + 1] * beta; sz += vertices[nb * 3 + 2] * beta
                }
                newVerts.add(sx); newVerts.add(sy); newVerts.add(sz)
            }
        }

        val allVerts = newVerts + edgeMidVerts

        // Build new indices: each old triangle → 4
        val newIdx = ArrayList<Int>()
        for (ti in 0 until tCount) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            val ab = edgeMap[edgeKey(a, b)]!!;
            val bc = edgeMap[edgeKey(b, c)]!!;
            val ca = edgeMap[edgeKey(c, a)]!!
            newIdx.add(a); newIdx.add(ab); newIdx.add(ca)
            newIdx.add(ab); newIdx.add(b); newIdx.add(bc)
            newIdx.add(ca); newIdx.add(bc); newIdx.add(c)
            newIdx.add(ab); newIdx.add(bc); newIdx.add(ca)
        }

        return Pair(allVerts.toFloatArray(), newIdx.toIntArray())
    }
}
