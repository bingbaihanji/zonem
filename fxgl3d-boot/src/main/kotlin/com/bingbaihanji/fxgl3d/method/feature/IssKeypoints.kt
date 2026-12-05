package com.bingbaihanji.fxgl3d.method.feature

import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f

/** ISS（固有形状签名）关键点检测。 */
object IssKeypoints {

    /**
     * @param salientRadius 用于协方差分析的邻域半径
     * @param nonMaxRadius 非极大抑制半径
     * @param gamma21 λ2/λ1 阈值（< 1），过滤退化/平面区域
     * @param gamma32 λ3/λ2 阈值（< 1），要求显著形状变化
     * @param minNeighbors 有效邻域最小点数
     */
    fun detect(
        points: List<Vector3f>,
        salientRadius: Float,
        nonMaxRadius: Float,
        gamma21: Float = 0.975f,
        gamma32: Float = 0.975f,
        minNeighbors: Int = 5,
    ): IntArray {
        if (points.size < minNeighbors) return IntArray(0)

        val kd = KdTree(points)
        val candidates = ArrayList<Pair<Int, Float>>() // (index, λ3) sorted descending for NMS

        for (i in points.indices) {
            val neighbors = kd.radiusSearch(points[i], salientRadius)
            if (neighbors.size < minNeighbors) continue

            // Compute 3×3 covariance of neighbor positions
            // Compute centroid and covariance in one pass
            var cx = 0f;
            var cy = 0f;
            var cz = 0f
            for (ni in neighbors) {
                val p = points[ni]; cx += p.x; cy += p.y; cz += p.z
            }
            val invN = 1f / neighbors.size; cx *= invN; cy *= invN; cz *= invN

            var cov00 = 0f;
            var cov01 = 0f;
            var cov02 = 0f
            var cov11 = 0f;
            var cov12 = 0f;
            var cov22 = 0f
            for (ni in neighbors) {
                val p = points[ni]
                val dx = p.x - cx;
                val dy = p.y - cy;
                val dz = p.z - cz
                cov00 += dx * dx; cov01 += dx * dy; cov02 += dx * dz
                cov11 += dy * dy; cov12 += dy * dz; cov22 += dz * dz
            }
            cov00 *= invN; cov01 *= invN; cov02 *= invN
            cov11 *= invN; cov12 *= invN; cov22 *= invN

            // Jacobi eigenvalue decomposition (3×3 symmetric)
            val evals = eigenDecompose3x3(cov00, cov01, cov02, cov11, cov12, cov22)
            evals.sortDescending()
            val l1 = evals[0];
            val l2 = evals[1];
            val l3 = evals[2]

            if (l1 < 1e-12f) continue
            if (l2 / l1 >= gamma21) continue // too planar
            if (l2 < 1e-12f) continue
            if (l3 / l2 >= gamma32) continue // not distinctive enough

            candidates.add(i to l3)
        }

        // Sort by λ3 descending (most distinctive first)
        candidates.sortByDescending { it.second }

        // Non-maximum suppression
        val selected = ArrayList<Int>()
        val suppressed = BooleanArray(points.size)
        for ((idx, _) in candidates) {
            if (suppressed[idx]) continue
            selected.add(idx)
            // Suppress neighbors within nonMaxRadius
            val nbrs = kd.radiusSearch(points[idx], nonMaxRadius)
            for (n in nbrs) suppressed[n] = true
        }

        return selected.toIntArray()
    }

    /** Jacobi eigenvalue decomposition for 3×3 symmetric matrix. Returns unordered eigenvalues. */
    private fun eigenDecompose3x3(
        a00: Float, a01: Float, a02: Float,
        a11: Float, a12: Float, a22: Float,
    ): FloatArray {
        var m00 = a00;
        var m01 = a01;
        var m02 = a02
        var m11 = a11;
        var m12 = a12;
        var m22 = a22

        for (sweep in 0 until 10) {
            var maxOff = 0f;
            var p = 0;
            var q = 1

            // Find largest off-diagonal
            val abs01 = kotlin.math.abs(m01)
            val abs02 = kotlin.math.abs(m02)
            val abs12 = kotlin.math.abs(m12)

            if (abs01 > abs02 && abs01 > abs12) {
                maxOff = abs01; p = 0; q = 1
            } else if (abs02 > abs12) {
                maxOff = abs02; p = 0; q = 2
            } else {
                maxOff = abs12; p = 1; q = 2
            }

            if (maxOff < 1e-12f) break

            val app: Float;
            val aqq: Float;
            val apq: Float
            when {
                p == 0 && q == 1 -> {
                    app = m00; aqq = m11; apq = m01
                }

                p == 0 && q == 2 -> {
                    app = m00; aqq = m22; apq = m02
                }

                else -> {
                    app = m11; aqq = m22; apq = m12
                }
            }

            val theta = 0.5f * kotlin.math.atan2(2f * apq, aqq - app)
            val c = kotlin.math.cos(theta);
            val s = kotlin.math.sin(theta)

            // Apply rotation
            fun rotate(i: Int, j: Int) {
                val aii = when {
                    i == 0 && j == 1 -> m00; i == 0 && j == 2 -> m00; else -> m11
                }
                val ajj = when {
                    i == 0 && j == 1 -> m11; i == 0 && j == 2 -> m22; else -> m22
                }
                val aij = when {
                    i == 0 && j == 1 -> m01; i == 0 && j == 2 -> m02; else -> m12
                }

                val newII = c * c * aii + 2f * c * s * aij + s * s * ajj
                val newJJ = s * s * aii - 2f * c * s * aij + c * c * ajj
                val zeroIJ = (c * c - s * s) * aij + c * s * (ajj - aii)

                when {
                    i == 0 && j == 1 -> {
                        m00 = newII; m11 = newJJ; m01 = zeroIJ
                    }

                    i == 0 && j == 2 -> {
                        m00 = newII; m22 = newJJ; m02 = zeroIJ
                    }

                    else -> {
                        m11 = newII; m22 = newJJ; m12 = zeroIJ
                    }
                }

                // Update cross-terms
                val k = 3 - i - j
                if (k == 2) {
                    val mi2 = c * m02 + s * m12; m12 = -s * m02 + c * m12; m02 = mi2
                } else if (k == 1) {
                    val mi1 = c * m01 + s * m12; m12 = -s * m01 + c * m12; m01 = mi1
                } else {
                    val mi0 = c * m01 + s * m02; m02 = -s * m01 + c * m02; m01 = mi0
                }
            }
            rotate(p, q)
        }

        return floatArrayOf(m00, m11, m22)
    }
}
