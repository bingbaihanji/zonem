package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f
import java.util.*
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object BallPivoting {

    data class ReconstructedMesh(
        val vertices: List<Vector3f>,
        val indices: List<Int>,
        val normals: List<Vector3f>
    )

    private data class Edge(val a: Int, val b: Int) {
        fun key(): Long = (min(a, b).toLong() shl 32) or (max(a, b).toLong() and 0xffffffffL)
    }

    private data class Candidate(val idx: Int, val score: Float)

    fun reconstruct(points: List<Vector3f>, normals: List<Vector3f>, baseR: Float, signal: TaskSignal = TaskSignal.NONE): ReconstructedMesh {
        if (points.size < 3 || points.size != normals.size) {
            return ReconstructedMesh(emptyList(), emptyList(), emptyList())
        }

        val kd = KdTree(points)
        val triangleKeys = HashSet<Long>()
        val triangles = mutableListOf<IntArray>()
        val coveredVerts = HashSet<Int>(points.size * 2)

        // (radius multiplier, max allowed intruders in ball)
        val passes = arrayOf(
            1.0f to 1, 0.9f to 1, 1.15f to 1,
            1.5f to 2, 2.0f to 3, 3.0f to 4
        )

        for ((passIdx, pass) in passes.withIndex()) {
            val (ratio, maxIntruders) = pass
            signal.ensureActive()
            signal.onProgress(passIdx / passes.size.toFloat(), "Ball-Pivoting")
            val r = baseR * ratio
            val frontEdges = ArrayDeque<Edge>()
            val edgeAdjCount = HashMap<Long, Int>()
            var consecutiveSeedFails = 0
            var safety = 0

            while (safety < points.size * 12) {
                safety++
                if (safety % 1024 == 0) {
                    signal.ensureActive()
                    signal.onProgress((passIdx + safety / (points.size * 12f)) / passes.size, "Ball-Pivoting")
                }
                if (frontEdges.isEmpty()) {
                    val seed = findSeed(points, normals, kd, r, coveredVerts, maxIntruders)
                    if (seed == null) {
                        if (++consecutiveSeedFails > 8) break; continue
                    }
                    consecutiveSeedFails = 0
                    if (!addTriangle(
                            seed.first, seed.second, seed.third, points, normals,
                            triangles, triangleKeys, edgeAdjCount, coveredVerts
                        )
                    ) continue
                    enqueueFrontEdges(seed.first, seed.second, seed.third, edgeAdjCount, frontEdges)
                    continue
                }
                consecutiveSeedFails = 0
                val edge = frontEdges.removeFirst()
                if ((edgeAdjCount[edge.key()] ?: 0) >= 2) continue
                val pivot = tryPivot(points, normals, kd, edge, r, maxIntruders)
                if (pivot != null) {
                    if (addTriangle(
                            edge.a, edge.b, pivot, points, normals,
                            triangles, triangleKeys, edgeAdjCount, coveredVerts
                        )
                    ) {
                        enqueueFrontEdges(edge.a, edge.b, pivot, edgeAdjCount, frontEdges)
                    }
                }
            }
        }

        return buildMesh(points, normals, triangles)
    }

    // ---- helpers ----

    private fun enqueueFrontEdges(a: Int, b: Int, c: Int, ec: HashMap<Long, Int>, fe: ArrayDeque<Edge>) {
        for (e in listOf(Edge(a, b), Edge(b, c), Edge(c, a))) {
            if ((ec[e.key()] ?: 0) < 2) fe.addLast(e)
        }
    }

    private fun addTriangle(
        a: Int, b: Int, c: Int, pts: List<Vector3f>, nrms: List<Vector3f>,
        tri: MutableList<IntArray>, keys: HashSet<Long>, ec: HashMap<Long, Int>, covered: HashSet<Int>
    ): Boolean {
        val ori = orient(a, b, c, pts, nrms)
        if (!keys.add(triKey(ori[0], ori[1], ori[2]))) return false
        tri.add(ori)
        covered.add(ori[0]); covered.add(ori[1]); covered.add(ori[2])
        for ((x, y) in listOf(ori[0] to ori[1], ori[1] to ori[2], ori[2] to ori[0])) {
            ec[Edge(x, y).key()] = (ec[Edge(x, y).key()] ?: 0) + 1
        }
        return true
    }

    // ---- ball center ----

    /** Two ball centres (one on each side of the triangle plane), or null if triangle is too large. */
    private fun ballCenters(
        vA: Vector3f,
        vB: Vector3f,
        vC: Vector3f,
        r: Float,
        circumMul: Float = 1f
    ): Pair<Vector3f, Vector3f>? {
        val ab = Vector3f(vB).sub(vA)
        val ac = Vector3f(vC).sub(vA)
        val n = Vector3f(ab).cross(ac)
        val nLenSq = n.lengthSquared()
        if (nLenSq < 1e-12f) return null

        // circumcenter of triangle
        val ab2 = ab.lengthSquared()
        val ac2 = ac.lengthSquared()
        val terms = Vector3f()
            .add(Vector3f(ac).cross(n).mul(ab2))
            .add(Vector3f(n).cross(ab).mul(ac2))
        val circum = Vector3f(vA).add(terms.mul(1f / (2f * nLenSq)))

        if (circum.distanceSquared(vA) > (r * circumMul) * (r * circumMul)) return null

        val h = sqrt(max(0f, r * r - circum.distanceSquared(vA)))
        val unitN = Vector3f(n).normalize()
        return Vector3f(circum).add(Vector3f(unitN).mul(h)) to
                Vector3f(circum).sub(Vector3f(unitN).mul(h))
    }

    // ---- intruder counting ----

    private fun countIntruders(kd: KdTree, center: Vector3f, r: Float, a: Int, b: Int, c: Int, maxAllowed: Int): Int {
        var count = 0
        for (idx in kd.radiusSearch(center, r * 0.98f)) {
            if (idx != a && idx != b && idx != c) count++
            if (count >= maxAllowed) return count
        }
        return count
    }

    // ---- pivot ----

    private fun tryPivot(
        pts: List<Vector3f>, nrm: List<Vector3f>, kd: KdTree,
        edge: Edge, r: Float, maxIntruders: Int
    ): Int? {
        val vA = pts[edge.a];
        val vB = pts[edge.b]
        val mid = Vector3f(vA).add(vB).mul(0.5f)
        val candidates = kd.radiusSearch(mid, r * 2f)
        if (candidates.isEmpty()) return null

        val r2x2 = (r * 2f) * (r * 2f)
        val ranked = ArrayList<Candidate>(minOf(candidates.size, 64))
        val relaxCircum = maxIntruders >= 3
        val circumMul = if (relaxCircum) 1.6f else 1f
        val minAlign = if (relaxCircum) 0.45f else 0.35f

        for (cIdx in candidates) {
            if (cIdx == edge.a || cIdx == edge.b) continue
            val vC = pts[cIdx]

            val triCross = Vector3f(vB).sub(vA).cross(Vector3f(vC).sub(vA))
            if (triCross.lengthSquared() < 1e-12f) continue

            val triN = Vector3f(triCross).normalize()
            val avgN = Vector3f(nrm[edge.a]).add(nrm[edge.b]).add(nrm[cIdx])
            if (avgN.lengthSquared() < 1e-12f) continue
            avgN.normalize()

            val align = abs(triN.dot(avgN))
            if (align < minAlign) continue

            val (c1, c2) = ballCenters(vA, vB, vC, r, circumMul) ?: continue
            val intruders = min(
                countIntruders(kd, c1, r, edge.a, edge.b, cIdx, maxIntruders + 1),
                countIntruders(kd, c2, r, edge.a, edge.b, cIdx, maxIntruders + 1)
            )
            if (intruders >= maxIntruders + 1) continue

            val dAC = vA.distanceSquared(vC)
            val dBC = vB.distanceSquared(vC)
            val score = (1f - align) * 2f + ((dAC + dBC) * 0.5f) / (r2x2 + 1e-6f) * 0.6f
            ranked.add(Candidate(cIdx, score))
        }
        if (ranked.isEmpty()) return null
        ranked.sortBy { it.score }
        return ranked.first().idx
    }

    // ---- seed ----

    private fun findSeed(
        pts: List<Vector3f>, nrm: List<Vector3f>, kd: KdTree,
        r: Float, covered: HashSet<Int>, maxIntruders: Int
    ): Triple<Int, Int, Int>? {
        val pool = if (covered.isEmpty()) pts.indices.toList()
        else pts.indices.filter { it !in covered }
        if (pool.isEmpty()) return null

        val relaxCircum = maxIntruders >= 3
        val isHoleFill = maxIntruders >= 2
        val cand = if (isHoleFill) pool else pool.shuffled(kotlin.random.Random).take(1600)
        val neighK = if (relaxCircum) 40 else if (isHoleFill) 32 else 18
        val pairMax = if (relaxCircum) 16 else if (isHoleFill) 14 else 8
        val circumMul = if (relaxCircum) 1.6f else 1f
        val allowCoveredNeigh = pool.size <= 30

        for (i in cand) {
            val raw = kd.kNearest(pts[i], neighK + 10).map { it.first }.filter { it != i }
            val neigh = if (!allowCoveredNeigh && covered.isNotEmpty())
                raw.sortedBy { if (it in covered) 1 else 0 } else raw
            if (neigh.size < 2) continue

            for (j in 0 until minOf(neigh.size, pairMax)) {
                for (k in j + 1 until minOf(neigh.size, pairMax)) {
                    val a = i;
                    val b = neigh[j];
                    val c = neigh[k]

                    val triCross = Vector3f(pts[b]).sub(pts[a]).cross(Vector3f(pts[c]).sub(pts[a]))
                    if (triCross.lengthSquared() < 1e-12f) continue

                    val centers = ballCenters(pts[a], pts[b], pts[c], r, circumMul) ?: continue

                    if (circumMul > 1f) {
                        val triN = Vector3f(triCross).normalize()
                        val avgN = Vector3f(nrm[a]).add(nrm[b]).add(nrm[c])
                        if (avgN.lengthSquared() < 1e-12f) continue
                        avgN.normalize()
                        if (abs(triN.dot(avgN)) < 0.5f) continue
                    }

                    val worst = max(
                        countIntruders(kd, centers.first, r, a, b, c, maxIntruders + 1),
                        countIntruders(kd, centers.second, r, a, b, c, maxIntruders + 1)
                    )
                    if (worst < maxIntruders + 1) return Triple(a, b, c)
                }
            }
        }
        return null
    }

    // ---- mesh utilities ----

    private fun triKey(a: Int, b: Int, c: Int): Long {
        val arr = intArrayOf(a, b, c).apply { sort() }
        val x = arr[0].toLong() and 0xffffffffL
        val y = arr[1].toLong() and 0xffffffffL
        val z = arr[2].toLong() and 0xffffffffL
        return (x shl 42) xor (y shl 21) xor z
    }

    private fun orient(a: Int, b: Int, c: Int, pts: List<Vector3f>, nrms: List<Vector3f>): IntArray {
        val triN = Vector3f(pts[b]).sub(pts[a]).cross(Vector3f(pts[c]).sub(pts[a]))
        if (triN.lengthSquared() < 1e-12f) return intArrayOf(a, b, c)
        val avgN = Vector3f(nrms[a]).add(nrms[b]).add(nrms[c])
        if (avgN.lengthSquared() < 1e-12f) return intArrayOf(a, b, c)
        triN.normalize(); avgN.normalize()
        return if (triN.dot(avgN) < 0f) intArrayOf(a, c, b) else intArrayOf(a, b, c)
    }

    private fun buildMesh(verts: List<Vector3f>, nrms: List<Vector3f>, tri: List<IntArray>): ReconstructedMesh {
        if (tri.isEmpty()) return ReconstructedMesh(emptyList(), emptyList(), emptyList())

        val map = IntArray(verts.size) { -1 }
        val outV = mutableListOf<Vector3f>()
        val outN = mutableListOf<Vector3f>()
        for (t in tri) for (vi in t) if (map[vi] < 0) {
            map[vi] = outV.size; outV.add(Vector3f(verts[vi])); outN.add(Vector3f(nrms[vi]))
        }

        val outI = ArrayList<Int>(tri.size * 3)
        for (t in tri) {
            outI.add(map[t[0]]); outI.add(map[t[1]]); outI.add(map[t[2]])
        }

        val fn = Array(outV.size) { Vector3f() }
        for (i in outI.indices step 3) {
            val cn = Vector3f(outV[outI[i + 1]]).sub(outV[outI[i]])
                .cross(Vector3f(outV[outI[i + 2]]).sub(outV[outI[i]]))
            if (cn.lengthSquared() > 1e-12f) {
                cn.normalize(); fn[outI[i]].add(cn); fn[outI[i + 1]].add(cn); fn[outI[i + 2]].add(cn)
            }
        }
        return ReconstructedMesh(outV, outI, fn.map {
            if (it.lengthSquared() < 1e-12f) Vector3f(0f, 1f, 0f) else it.normalize()
        })
    }
}
