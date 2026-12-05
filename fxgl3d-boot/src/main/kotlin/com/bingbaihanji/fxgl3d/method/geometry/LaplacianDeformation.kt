package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.SparseMatrix
import org.joml.Vector3f

/**
 * Laplacian 网格变形（微分坐标法，Sorkine et al. 2004）。
 * 通过指定手柄顶点的新位置来自然地变形网格。
 */
object LaplacianDeformation {

    fun deform(
        vertices: FloatArray,
        indices: IntArray,
        handles: IntArray,
        handleTargets: Array<Vector3f>,
        lambda: Float = 10f,
        signal: TaskSignal = TaskSignal.NONE,
    ): FloatArray {
        val n = vertices.size / 3

        // Precompute cotangent Laplacian entries and voronoi areas
        val mat = SparseMatrix(n, n)
        val area = FloatArray(n)
        val delta = Array(n) { Vector3f() }

        for (ti in 0 until indices.size / 3) {
            val a = indices[ti * 3];
            val b = indices[ti * 3 + 1];
            val c = indices[ti * 3 + 2]
            val pa = getV(vertices, a);
            val pb = getV(vertices, b);
            val pc = getV(vertices, c)
            val ab = Vector3f(pb).sub(pa);
            val ac = Vector3f(pc).sub(pa)
            val faceArea = 0.5f * ab.cross(ac).length()
            val area3 = faceArea / 3f
            area[a] += area3; area[b] += area3; area[c] += area3

            fun cotOpposite(va: Vector3f, vb: Vector3f, vo: Vector3f): Float {
                val e1 = Vector3f(va).sub(vo);
                val e2 = Vector3f(vb).sub(vo)
                val cosV = e1.dot(e2) / (e1.length() * e2.length() + 1e-10f)
                val sinV = e1.cross(e2).length() / (e1.length() * e2.length() + 1e-10f)
                return 0.5f * cosV / (sinV + 1e-10f)
            }

            val wAB = cotOpposite(pa, pb, pc)
            val wBC = cotOpposite(pb, pc, pa)
            val wCA = cotOpposite(pc, pa, pb)

            mat.add(a, a, wAB + wCA); mat.add(a, b, -wAB); mat.add(a, c, -wCA)
            mat.add(b, b, wAB + wBC); mat.add(b, a, -wAB); mat.add(b, c, -wBC)
            mat.add(c, c, wBC + wCA); mat.add(c, a, -wCA); mat.add(c, b, -wBC)
        }

        mat.freeze()

        // Compute differential coordinates: δ_i = (1/A_i) * L_cot * v_i
        // Multiply Laplacian by vertex positions
        val (lr, lc, lv) = mat.csrData()
        for (i in 0 until n) {
            var sx = 0f;
            var sy = 0f;
            var sz = 0f
            for (k in lr[i] until lr[i + 1]) {
                val j = lc[k];
                val w = lv[k]
                val px = w * vertices[j * 3];
                val py = w * vertices[j * 3 + 1];
                val pz = w * vertices[j * 3 + 2]
                // For the diagonal entry (j==i), this is w_ii * v_i (positive sum of weights)
                // For off-diagonal entries (j!=i), this is -w_ij * v_j
                sx += px; sy += py; sz += pz
            }
            val invArea = if (area[i] > 1e-10f) 1f / area[i] else 1f
            delta[i] = Vector3f(sx * invArea, sy * invArea, sz * invArea)
        }

        // Solve (L + λH) * x' = δ + λ * handleTargets
        val newVerts = FloatArray(vertices.size)

        // Build system once, solve per coordinate
        val system = SparseMatrix(n, n)
        for (i in 0 until n) for (k in lr[i] until lr[i + 1]) system.add(i, lc[k], lv[k])
        for (hi in handles) system.add(hi, hi, lambda)
        system.freeze()

        for (dim in 0..2) {
            val rhs = FloatArray(n)
            for (i in 0 until n) {
                rhs[i] = when (dim) {
                    0 -> delta[i].x; 1 -> delta[i].y; else -> delta[i].z
                }
            }
            for (hi in handles.indices) {
                val idx = handles[hi]
                rhs[idx] += lambda * when (dim) {
                    0 -> handleTargets[hi].x; 1 -> handleTargets[hi].y; else -> handleTargets[hi].z
                }
            }
            val sol = system.solveCG(rhs, maxIter = 500, signal = signal)
            for (i in 0 until n) newVerts[i * 3 + dim] = sol[i]
        }

        return newVerts
    }

    private fun getV(vertices: FloatArray, i: Int): Vector3f =
        Vector3f(vertices[i * 3], vertices[i * 3 + 1], vertices[i * 3 + 2])
}
