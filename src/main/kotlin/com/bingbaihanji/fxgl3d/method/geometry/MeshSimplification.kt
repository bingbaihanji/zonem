package com.bingbaihanji.fxgl3d.method.geometry

import java.util.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * QEM（二次误差度量）边折叠网格简化（Garland & Heckbert 1997）。
 * 将网格面数简化到目标比例。
 */
object MeshSimplification {

    /** 简化网格，返回 (新顶点 [x,y,z,...], 新索引 [...]). */
    fun simplify(
        vertices: FloatArray,
        indices: IntArray,
        targetRatio: Float = 0.5f,
    ): Pair<FloatArray, IntArray> {
        if (targetRatio >= 1f || indices.size < 6) return Pair(vertices, indices)

        val targetTris = max(4, (indices.size / 3 * targetRatio).toInt())
        return doSimplify(vertices, indices, targetTris)
    }

    // QEM: 10-float upper-triangular 4x4 symmetric: indices 0..9 map to (0,0),(0,1),(0,2),(0,3),(1,1),(1,2),(1,3),(2,2),(2,3),(3,3)
    private fun qemIdx(r: Int, c: Int): Int {
        val ri = min(r, c);
        val ci = max(r, c)
        return ri * 4 + ci - (ri * (ri + 1)) / 2
    }

    private fun doSimplify(
        srcVert: FloatArray,
        srcIdx: IntArray,
        targetTris: Int,
    ): Pair<FloatArray, IntArray> {
        val vCount = srcVert.size / 3
        val tCount = srcIdx.size / 3

        // Work with mutable copies
        val verts = srcVert.copyOf()
        val vDeleted = BooleanArray(vCount)
        val vQems = Array(vCount) { FloatArray(10) }

        // Build face->vertices adjacency for QEM computation
        val vtxFaceList = Array(vCount) { ArrayList<Int>() }
        for (fi in 0 until tCount) {
            val a = srcIdx[fi * 3];
            val b = srcIdx[fi * 3 + 1];
            val c = srcIdx[fi * 3 + 2]
            vtxFaceList[a].add(fi); vtxFaceList[b].add(fi); vtxFaceList[c].add(fi)
        }

        // Compute initial quadrics per vertex
        for (vi in 0 until vCount) {
            val q = FloatArray(10)
            val seen = HashSet<Int>()
            for (fi in vtxFaceList[vi]) {
                if (!seen.add(fi)) continue
                val a = srcIdx[fi * 3];
                val b = srcIdx[fi * 3 + 1];
                val c = srcIdx[fi * 3 + 2]
                if (a == b || b == c || c == a) continue

                val x1 = srcVert[a * 3];
                val y1 = srcVert[a * 3 + 1];
                val z1 = srcVert[a * 3 + 2]
                val x2 = srcVert[b * 3];
                val y2 = srcVert[b * 3 + 1];
                val z2 = srcVert[b * 3 + 2]
                val x3 = srcVert[c * 3];
                val y3 = srcVert[c * 3 + 1];
                val z3 = srcVert[c * 3 + 2]
                val nx = (y2 - y1) * (z3 - z1) - (z2 - z1) * (y3 - y1)
                val ny = (z2 - z1) * (x3 - x1) - (x2 - x1) * (z3 - z1)
                val nz = (x2 - x1) * (y3 - y1) - (y2 - y1) * (x3 - x1)
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len < 1e-12f) continue
                val rnx = nx / len;
                val rny = ny / len;
                val rnz = nz / len
                val d = -(rnx * x1 + rny * y1 + rnz * z1)

                // Kp = (A, b, c) quadric
                q[qemIdx(0, 0)] += rnx * rnx
                q[qemIdx(0, 1)] += rnx * rny
                q[qemIdx(0, 2)] += rnx * rnz
                q[qemIdx(0, 3)] += rnx * d
                q[qemIdx(1, 1)] += rny * rny
                q[qemIdx(1, 2)] += rny * rnz
                q[qemIdx(1, 3)] += rny * d
                q[qemIdx(2, 2)] += rnz * rnz
                q[qemIdx(2, 3)] += rnz * d
                q[qemIdx(3, 3)] += d * d
            }
            vQems[vi] = q
        }

        // Build edge set
        data class Edge(val v0: Int, val v1: Int, val cost: Float, val bestX: Float, val bestY: Float, val bestZ: Float)

        val edgeSet = HashSet<Long>()
        val pq = PriorityQueue<Edge>(compareBy { it.cost })

        fun addEdge(v0: Int, v1: Int) {
            if (v0 == v1) return
            val key = if (v0 < v1) (v0.toLong() shl 32) or v1.toLong() else (v1.toLong() shl 32) or v0.toLong()
            if (!edgeSet.add(key)) return

            val (cost, bx, by, bz) = computeEdgeCost(vQems, verts, v0, v1)
            pq.add(Edge(v0, v1, cost, bx, by, bz))
        }

        fun hasEdge(v0: Int, v1: Int): Boolean {
            val key = if (v0 < v1) (v0.toLong() shl 32) or v1.toLong() else (v1.toLong() shl 32) or v0.toLong()
            return key in edgeSet
        }

        // Initial edges
        for (fi in 0 until tCount) {
            val a = srcIdx[fi * 3];
            val b = srcIdx[fi * 3 + 1];
            val c = srcIdx[fi * 3 + 2]
            addEdge(a, b); addEdge(b, c); addEdge(c, a)
        }

        // Build face list (mutable, indexed by face index)
        val faces = Array(tCount) { fi ->
            intArrayOf(srcIdx[fi * 3], srcIdx[fi * 3 + 1], srcIdx[fi * 3 + 2])
        }
        val fDeleted = BooleanArray(tCount)
        var aliveTris = tCount

        // Collapse loop
        while (aliveTris > targetTris && pq.isNotEmpty()) {
            val edge = pq.poll() ?: break
            if (vDeleted[edge.v0] || vDeleted[edge.v1]) continue

            // Check all faces using v0 or v1: does this edge still belong to a live triangle?
            var stillExists = false
            for (fi in vtxFaceList[edge.v0]) {
                if (fDeleted[fi]) continue
                val (a, b, c) = Triple(faces[fi][0], faces[fi][1], faces[fi][2])
                if ((a == edge.v0 && b == edge.v1) || (b == edge.v0 && c == edge.v1) || (c == edge.v0 && a == edge.v1) ||
                    (a == edge.v1 && b == edge.v0) || (b == edge.v1 && c == edge.v0) || (c == edge.v1 && a == edge.v0)
                ) {
                    stillExists = true; break
                }
            }
            if (!stillExists) continue

            // Collapse v0 → bestPos, delete v1
            verts[edge.v0 * 3] = edge.bestX
            verts[edge.v0 * 3 + 1] = edge.bestY
            verts[edge.v0 * 3 + 2] = edge.bestZ
            vDeleted[edge.v1] = true

            // Merge quadrics: Q_v0 = Q_v0 + Q_v1
            val q0 = vQems[edge.v0];
            val q1 = vQems[edge.v1]
            for (k in 0 until 10) q0[k] += q1[k]

            // Remove faces referencing v1, and rewrite v1→v0 in remaining faces
            val affectedVerts = HashSet<Int>()
            for (fi in vtxFaceList[edge.v0]) {
                if (fDeleted[fi]) continue
                val f = faces[fi]
                if (f[0] == edge.v1 || f[1] == edge.v1 || f[2] == edge.v1) {
                    // Face uses v1 — delete it (degenerate after collapse)
                    if (f[0] == edge.v0 || f[1] == edge.v0 || f[2] == edge.v0) {
                        fDeleted[fi] = true; aliveTris--
                    } else {
                        // Rewrite v1 → v0
                        for (k in 0..2) if (f[k] == edge.v1) f[k] = edge.v0
                        affectedVerts.add(f[0]); affectedVerts.add(f[1]); affectedVerts.add(f[2])
                    }
                } else {
                    affectedVerts.add(f[0]); affectedVerts.add(f[1]); affectedVerts.add(f[2])
                }
            }
            // Also handle faces that were in v1's list
            for (fi in vtxFaceList[edge.v1]) {
                if (fDeleted[fi]) continue
                val f = faces[fi]
                if (f[0] == edge.v0 || f[1] == edge.v0 || f[2] == edge.v0) {
                    fDeleted[fi] = true; aliveTris--
                } else {
                    for (k in 0..2) if (f[k] == edge.v1) f[k] = edge.v0
                    affectedVerts.add(f[0]); affectedVerts.add(f[1]); affectedVerts.add(f[2])
                }
            }
            // Merge v1's face list into v0's
            vtxFaceList[edge.v0].addAll(vtxFaceList[edge.v1])

            // Add new edges between v0 and all affected vertices
            affectedVerts.remove(edge.v0)
            for (av in affectedVerts) {
                if (!vDeleted[av] && av != edge.v0) addEdge(edge.v0, av)
            }
        }

        // Build output: gather alive vertices and remap indices
        val vMap = IntArray(vCount) { -1 }
        val newVerts = ArrayList<Float>()
        for (vi in 0 until vCount) {
            if (!vDeleted[vi]) {
                vMap[vi] = newVerts.size / 3
                newVerts.add(verts[vi * 3])
                newVerts.add(verts[vi * 3 + 1])
                newVerts.add(verts[vi * 3 + 2])
            }
        }

        val newIdx = ArrayList<Int>()
        for (fi in 0 until tCount) {
            if (fDeleted[fi]) continue
            val f = faces[fi]
            val a = vMap[f[0]];
            val b = vMap[f[1]];
            val c = vMap[f[2]]
            if (a < 0 || b < 0 || c < 0) continue
            // Skip degenerate triangles
            if (a == b || b == c || c == a) continue
            newIdx.add(a); newIdx.add(b); newIdx.add(c)
        }

        return newVerts.toFloatArray() to newIdx.toIntArray()
    }

    private data class EdgeCost(val cost: Float, val bx: Float, val by: Float, val bz: Float)

    private fun computeEdgeCost(
        vQems: Array<FloatArray>, verts: FloatArray,
        v0: Int, v1: Int,
    ): EdgeCost {
        // Combined quadric
        val q = FloatArray(10)
        for (k in 0 until 10) q[k] = vQems[v0][k] + vQems[v1][k]

        // Solve for optimal position: 4x4 system
        val m = floatArrayOf(
            q[qemIdx(0, 0)], q[qemIdx(0, 1)], q[qemIdx(0, 2)], q[qemIdx(0, 3)],
            q[qemIdx(1, 0)], q[qemIdx(1, 1)], q[qemIdx(1, 2)], q[qemIdx(1, 3)],
            q[qemIdx(2, 0)], q[qemIdx(2, 1)], q[qemIdx(2, 2)], q[qemIdx(2, 3)],
            0f, 0f, 0f, 1f,
        )

        val det = det3x3(m)
        val bx: Float;
        val by: Float;
        val bz: Float

        if (abs(det) > 1e-9f) {
            // Solve 3x3 upper-left
            val rhs0 = -m[3];
            val rhs1 = -m[7];
            val rhs2 = -m[11]
            bx =
                (rhs0 * (m[5] * m[10] - m[6] * m[9]) + m[1] * (m[6] * rhs2 - rhs1 * m[10]) + m[2] * (rhs1 * m[9] - m[5] * rhs2)) / det
            by =
                (m[0] * (rhs1 * m[10] - m[6] * rhs2) + rhs0 * (m[6] * m[9] - m[2] * m[10]) + m[2] * (m[1] * rhs2 - rhs1 * m[9])) / det
            bz =
                (m[0] * (m[5] * rhs2 - rhs1 * m[9]) + m[1] * (rhs0 * m[9] - m[2] * rhs2) + rhs0 * (m[1] * m[10] - m[5] * m[2])) / det
        } else {
            // Fallback to midpoint
            bx = (verts[v0 * 3] + verts[v1 * 3]) * 0.5f
            by = (verts[v0 * 3 + 1] + verts[v1 * 3 + 1]) * 0.5f
            bz = (verts[v0 * 3 + 2] + verts[v1 * 3 + 2]) * 0.5f
        }

        // Compute cost v^T Q v
        val cost = q[qemIdx(0, 0)] * bx * bx + q[qemIdx(1, 1)] * by * by + q[qemIdx(2, 2)] * bz * bz +
                2f * q[qemIdx(0, 1)] * bx * by + 2f * q[qemIdx(0, 2)] * bx * bz + 2f * q[qemIdx(0, 3)] * bx +
                2f * q[qemIdx(1, 2)] * by * bz + 2f * q[qemIdx(1, 3)] * by + 2f * q[qemIdx(2, 3)] * bz +
                q[qemIdx(3, 3)]

        // Check midpoint and endpoints as fallback — pick best
        val mx = (verts[v0 * 3] + verts[v1 * 3]) * 0.5f
        val my = (verts[v0 * 3 + 1] + verts[v1 * 3 + 1]) * 0.5f
        val mz = (verts[v0 * 3 + 2] + verts[v1 * 3 + 2]) * 0.5f
        val mCost = evalQem(q, mx, my, mz)

        val cost0 = evalQem(q, verts[v0 * 3], verts[v0 * 3 + 1], verts[v0 * 3 + 2])
        val cost1 = evalQem(q, verts[v1 * 3], verts[v1 * 3 + 1], verts[v1 * 3 + 2])

        return when {
            mCost < cost && mCost <= cost0 && mCost <= cost1 -> EdgeCost(mCost, mx, my, mz)
            cost0 <= cost && cost0 <= mCost && cost0 <= cost1 -> EdgeCost(
                cost0,
                verts[v0 * 3],
                verts[v0 * 3 + 1],
                verts[v0 * 3 + 2]
            )

            cost1 <= cost && cost1 <= mCost && cost1 <= cost0 -> EdgeCost(
                cost1,
                verts[v1 * 3],
                verts[v1 * 3 + 1],
                verts[v1 * 3 + 2]
            )

            else -> EdgeCost(cost, bx, by, bz)
        }
    }

    private fun evalQem(q: FloatArray, x: Float, y: Float, z: Float): Float =
        q[qemIdx(0, 0)] * x * x + q[qemIdx(1, 1)] * y * y + q[qemIdx(2, 2)] * z * z +
                2f * q[qemIdx(0, 1)] * x * y + 2f * q[qemIdx(0, 2)] * x * z + 2f * q[qemIdx(0, 3)] * x +
                2f * q[qemIdx(1, 2)] * y * z + 2f * q[qemIdx(1, 3)] * y + 2f * q[qemIdx(2, 3)] * z +
                q[qemIdx(3, 3)]

    private fun det3x3(m: FloatArray): Float =
        m[0] * (m[5] * m[10] - m[6] * m[9]) -
                m[1] * (m[4] * m[10] - m[6] * m[8]) +
                m[2] * (m[4] * m[9] - m[5] * m[8])

}
