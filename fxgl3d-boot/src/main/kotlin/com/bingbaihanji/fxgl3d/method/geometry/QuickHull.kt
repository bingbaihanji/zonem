package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import org.joml.Vector3f
import kotlin.math.abs

/** 3D 凸包计算（增量法）。 */
object QuickHull {

    private data class Face(
        val a: Int,
        val b: Int,
        val c: Int,
        val nx: Float,
        val ny: Float,
        val nz: Float,
        val d: Float
    )

    fun convexHull(points: List<Vector3f>, signal: TaskSignal = TaskSignal.NONE): Pair<FloatArray, IntArray> {
        val unique = points.distinct()
        if (unique.size < 4) return buildResult(unique, emptyList())

        // Find 6 extreme points as candidate pool
        val extremes = linkedSetOf<Vector3f>()
        var minX = unique[0];
        var maxX = unique[0]
        var minY = unique[0];
        var maxY = unique[0]
        var minZ = unique[0];
        var maxZ = unique[0]
        for (p in unique) {
            if (p.x < minX.x) minX = p else if (p.x > maxX.x) maxX = p
            if (p.y < minY.y) minY = p else if (p.y > maxY.y) maxY = p
            if (p.z < minZ.z) minZ = p else if (p.z > maxZ.z) maxZ = p
        }
        extremes.addAll(listOf(minX, maxX, minY, maxY, minZ, maxZ))

        // Find 4 non-coplanar points
        // Build vertex list: all unique points (not just extremes)
        val verts = unique.toMutableList()
        // Map extreme points to their indices in verts
        val extremeIdx = extremes.map { verts.indexOf(it) }.filter { it >= 0 }
        val tetra: IntArray = run {
            for (i1 in extremeIdx) for (i2 in extremeIdx) for (i3 in extremeIdx) for (i4 in extremeIdx) {
                if (i1 == i2 || i1 == i3 || i1 == i4 || i2 == i3 || i2 == i4 || i3 == i4) continue
                val n = Vector3f(verts[i2]).sub(verts[i1]).cross(Vector3f(verts[i3]).sub(verts[i1]))
                if (n.length() < 1e-8f) continue
                if (abs(n.dot(Vector3f(verts[i4]).sub(verts[i1]))) > 1e-6f) {
                    return@run intArrayOf(i1, i2, i3, i4)
                }
            }
            // All extreme points are coplanar/collinear — cannot build a 3D hull
            return@run intArrayOf()
        }
        if (tetra.isEmpty()) return emptyHull()

        fun makeFace(a: Int, b: Int, c: Int, inner: Int): Face {
            val p0 = verts[a];
            val p1 = verts[b];
            val p2 = verts[c]
            val nx = (p1.y - p0.y) * (p2.z - p0.z) - (p1.z - p0.z) * (p2.y - p0.y)
            val ny = (p1.z - p0.z) * (p2.x - p0.x) - (p1.x - p0.x) * (p2.z - p0.z)
            val nz = (p1.x - p0.x) * (p2.y - p0.y) - (p1.y - p0.y) * (p2.x - p0.x)
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-10f) return Face(a, b, c, 0f, 0f, 1f, 0f)
            val sf = 1f / len
            var rnx = nx * sf;
            var rny = ny * sf;
            var rnz = nz * sf
            if (rnx * (verts[inner].x - p0.x) + rny * (verts[inner].y - p0.y) + rnz * (verts[inner].z - p0.z) > 0f) {
                rnx = -rnx; rny = -rny; rnz = -rnz
            }
            return Face(a, b, c, rnx, rny, rnz, -(rnx * p0.x + rny * p0.y + rnz * p0.z))
        }

        val faces = ArrayList<Face>()
        val (i0, i1, i2, i3) = tetra
        faces.add(makeFace(i0, i1, i2, i3))
        faces.add(makeFace(i0, i3, i1, i2))
        faces.add(makeFace(i0, i2, i3, i1))
        faces.add(makeFace(i1, i3, i2, i0))

        fun visible(f: Face, pt: Vector3f): Boolean = f.nx * pt.x + f.ny * pt.y + f.nz * pt.z + f.d > 1e-8f

        // Add all remaining points incrementally
        for (vi in verts.indices) {
            if (vi % 1024 == 0) {
                signal.ensureActive()
                signal.onProgress(vi / verts.size.toFloat(), "QuickHull")
            }
            if (vi == i0 || vi == i1 || vi == i2 || vi == i3) continue
            val pt = verts[vi]

            // Find visible faces via DFS
            val visFaces = HashSet<Int>()
            val queue = ArrayDeque<Int>()
            for (fi in faces.indices) if (visible(faces[fi], pt)) {
                queue.add(fi); visFaces.add(fi); break
            }
            if (queue.isEmpty()) continue
            while (queue.isNotEmpty()) {
                val fi = queue.removeFirst()
                val f = faces[fi]
                for (nbrFi in faces.indices) {
                    if (nbrFi in visFaces) continue
                    val nf = faces[nbrFi]
                    // Adjacency: share 2 vertices
                    val shared = (if (nf.a == f.a || nf.a == f.b || nf.a == f.c) 1 else 0) +
                            (if (nf.b == f.a || nf.b == f.b || nf.b == f.c) 1 else 0) +
                            (if (nf.c == f.a || nf.c == f.b || nf.c == f.c) 1 else 0)
                    if (shared < 2) continue
                    if (visible(nf, pt)) {
                        visFaces.add(nbrFi); queue.add(nbrFi)
                    }
                }
            }

            // Find horizon edges: shared by exactly one visible face
            data class Edge(val v0: Int, val v1: Int) {
                fun key(): Long =
                    if (v0 < v1) (v0.toLong() shl 32) or v1.toLong() else (v1.toLong() shl 32) or v0.toLong()
            }

            val horizonEdges = LinkedHashSet<Edge>()
            val edgeCount = HashMap<Long, Int>()
            for (fi in visFaces) {
                val f = faces[fi]
                for (e in listOf(Edge(f.a, f.b), Edge(f.b, f.c), Edge(f.c, f.a))) {
                    val k = e.key(); edgeCount[k] = (edgeCount[k] ?: 0) + 1
                }
            }
            for ((k, cnt) in edgeCount) if (cnt == 1) {
                val lo = (k and 0xFFFFFFFFL).toInt();
                val hi = ((k shr 32) and 0xFFFFFFFFL).toInt()
                horizonEdges.add(Edge(lo, hi))
            }

            // Remove visible faces (reverse order)
            for (fi in visFaces.sortedDescending()) faces.removeAt(fi)

            // Create new faces from horizon edges to pt
            for (e in horizonEdges) {
                faces.add(makeFace(e.v0, e.v1, vi, /* inner reference: use opposite point on hull */ i0))
            }
        }

        return buildResult(verts, faces)
    }

    private fun buildResult(verts: List<Vector3f>, faces: List<Face>): Pair<FloatArray, IntArray> {
        val used = HashSet<Int>()
        for (f in faces) {
            used.add(f.a); used.add(f.b); used.add(f.c)
        }

        val idxMap = HashMap<Int, Int>()
        val outV = ArrayList<Float>()
        for (vi in used.sorted()) {
            idxMap[vi] = outV.size / 3
            val p = verts[vi]; outV.add(p.x); outV.add(p.y); outV.add(p.z)
        }

        val outI = ArrayList<Int>()
        for (f in faces) {
            val (a, b, c) = listOf(f.a, f.b, f.c).map { idxMap[it]!! }
            outI.add(a); outI.add(b); outI.add(c)
        }
        return Pair(outV.toFloatArray(), outI.toIntArray())
    }

    private fun emptyHull(): Pair<FloatArray, IntArray> = Pair(FloatArray(0), IntArray(0))
}
