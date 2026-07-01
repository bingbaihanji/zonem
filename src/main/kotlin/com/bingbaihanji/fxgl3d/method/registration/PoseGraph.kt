package com.bingbaihanji.fxgl3d.method.registration

import org.joml.Matrix4f
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sin

/** 位姿图全局优化。最小化 Σ ||log(T_j^{-1} * T_ij * T_i)||²。 */
class PoseGraph {

    data class Node(val id: Int, var pose: Matrix4f)
    data class Edge(val srcId: Int, val dstId: Int, val relative: Matrix4f, val weight: Float = 1f)

    private val nodes = LinkedHashMap<Int, Node>()
    private val edges = ArrayList<Edge>()

    fun addNode(id: Int, initialPose: Matrix4f) {
        nodes[id] = Node(id, Matrix4f(initialPose))
    }

    fun addEdge(srcId: Int, dstId: Int, relative: Matrix4f, weight: Float = 1f) {
        edges.add(Edge(srcId, dstId, Matrix4f(relative), weight))
    }

    fun optimize(maxIter: Int = 30, lambda: Float = 0.01f): Map<Int, Matrix4f> {
        if (edges.isEmpty() || nodes.size < 2) return nodes.mapValues { Matrix4f(it.value.pose) }

        val idToIdx = HashMap<Int, Int>()
        for ((idx, id) in nodes.keys.withIndex()) idToIdx[id] = idx
        val n = nodes.size
        var lm = lambda

        for (iter in 0 until maxIter) {
            val H = Array(n * 6) { FloatArray(n * 6) }
            val g = FloatArray(n * 6)
            var totalErr = 0f

            for (edge in edges) {
                val srcIdx = idToIdx[edge.srcId] ?: continue
                val dstIdx = idToIdx[edge.dstId] ?: continue
                val Ti = nodes[edge.srcId]!!.pose
                val Tj = nodes[edge.dstId]!!.pose
                val Tij = edge.relative

                val rel = Matrix4f(Tj).invert().mul(Tij).mul(Ti)
                val t = rel.getTranslation(Vector3f())
                val eTrans = Vector3f(t)
                val cosAngle = (rel.m00() + rel.m11() + rel.m22() - 1f) * 0.5f
                val angle = acos(cosAngle.coerceIn(-1f, 1f))
                val axis = if (abs(angle) > 1e-8f) {
                    val s = 0.5f / sin(angle)
                    Vector3f((rel.m21() - rel.m12()) * s, (rel.m02() - rel.m20()) * s, (rel.m10() - rel.m01()) * s)
                } else Vector3f(0f, 0f, 1f)
                val eOmega = Vector3f(axis).mul(angle)

                val err = eOmega.dot(eOmega) + eTrans.dot(eTrans)
                val w = edge.weight
                totalErr += w * err

                val Ji = adjoint(Matrix4f(Tj).invert().mul(Tij))
                val Jj = adjoint(Matrix4f(Tj).invert())
                for (k in 0 until 36) Jj[k] = -Jj[k]

                // g = -J^T W e (negative for Gauss-Newton normal equations)
                val e = floatArrayOf(eOmega.x, eOmega.y, eOmega.z, eTrans.x, eTrans.y, eTrans.z)
                for (ri in 0..5) {
                    var se = 0f
                    for (k in 0..5) se += Ji[k * 6 + ri] * e[k]
                    g[srcIdx * 6 + ri] -= w * se
                }
                for (ri in 0..5) {
                    var se = 0f
                    for (k in 0..5) se += Jj[k * 6 + ri] * e[k]
                    g[dstIdx * 6 + ri] -= w * se
                }

                for (ri in 0..5) for (ci in 0..5) {
                    var v = 0f
                    for (k in 0..5) v += Ji[k * 6 + ri] * Ji[k * 6 + ci]
                    H[srcIdx * 6 + ri][srcIdx * 6 + ci] += w * v
                }
                for (ri in 0..5) for (ci in 0..5) {
                    var v = 0f
                    for (k in 0..5) v += Jj[k * 6 + ri] * Jj[k * 6 + ci]
                    H[dstIdx * 6 + ri][dstIdx * 6 + ci] += w * v
                }
                for (ri in 0..5) for (ci in 0..5) {
                    var v = 0f
                    for (k in 0..5) v += Ji[k * 6 + ri] * Jj[k * 6 + ci]
                    H[srcIdx * 6 + ri][dstIdx * 6 + ci] += w * v
                    H[dstIdx * 6 + ri][srcIdx * 6 + ci] += w * v
                }
            }

            for (i in 0 until n * 6) H[i][i] += lm

            val dx = solveGauss(H, g, n * 6) ?: break

            for ((_, node) in nodes) {
                val ni = idToIdx[node.id]!!
                val omega = Vector3f(dx[ni * 6], dx[ni * 6 + 1], dx[ni * 6 + 2])
                val dt = Vector3f(dx[ni * 6 + 3], dx[ni * 6 + 4], dx[ni * 6 + 5])
                val theta = omega.length()
                node.pose = if (theta > 1e-10f) {
                    Matrix4f().translate(dt).mul(Matrix4f().rotate(theta, omega.div(theta))).mul(node.pose)
                } else {
                    Matrix4f().translate(dt).mul(node.pose)
                }
            }

            if (totalErr < 1e-6f) break
            lm = maxOf(lm * 0.7f, 1e-8f)
        }

        return nodes.mapValues { Matrix4f(it.value.pose) }
    }

    /** SE(3) adjoint matrix: 6×6 in column-major (row index first in flat array). */
    private fun adjoint(T: Matrix4f): FloatArray {
        val r00 = T.m00();
        val r01 = T.m01();
        val r02 = T.m02()
        val r10 = T.m10();
        val r11 = T.m11();
        val r12 = T.m12()
        val r20 = T.m20();
        val r21 = T.m21();
        val r22 = T.m22()
        val tx = T.m30();
        val ty = T.m31();
        val tz = T.m32()

        // [t]× * R (top-right 3×3 block)
        val b00 = ty * r20 - tz * r10;
        val b01 = ty * r21 - tz * r11;
        val b02 = ty * r22 - tz * r12
        val b10 = tz * r00 - tx * r20;
        val b11 = tz * r01 - tx * r21;
        val b12 = tz * r02 - tx * r22
        val b20 = tx * r10 - ty * r00;
        val b21 = tx * r11 - ty * r01;
        val b22 = tx * r12 - ty * r02

        return floatArrayOf(
            r00, r01, r02, b00, b01, b02,
            r10, r11, r12, b10, b11, b12,
            r20, r21, r22, b20, b21, b22,
            0f, 0f, 0f, r00, r01, r02,
            0f, 0f, 0f, r10, r11, r12,
            0f, 0f, 0f, r20, r21, r22,
        )
    }

    private fun solveGauss(A: Array<FloatArray>, b: FloatArray, n: Int): FloatArray? {
        val aug = Array(n) { i -> FloatArray(n + 1) { j -> if (j < n) A[i][j] else b[i] } }
        for (col in 0 until n) {
            var maxRow = col;
            var maxVal = abs(aug[col][col])
            for (row in col + 1 until n) if (abs(aug[row][col]) > maxVal) {
                maxVal = abs(aug[row][col]); maxRow = row
            }
            if (maxVal < 1e-12f) return null
            val tmp = aug[col]; aug[col] = aug[maxRow]; aug[maxRow] = tmp
            val pivVal = aug[col][col]
            for (row in col + 1 until n) {
                val factor = aug[row][col] / pivVal
                for (j in col..n) aug[row][j] -= factor * aug[col][j]
            }
        }
        val x = FloatArray(n)
        for (i in n - 1 downTo 0) {
            var sum = aug[i][n]
            for (j in i + 1 until n) sum -= aug[i][j] * x[j]
            x[i] = sum / aug[i][i]
        }
        return x
    }
}
