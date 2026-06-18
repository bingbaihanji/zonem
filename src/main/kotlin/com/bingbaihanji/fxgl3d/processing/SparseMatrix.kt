package com.bingbaihanji.fxgl3d.processing

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * CSR（Compressed Sparse Row）格式稀疏矩阵 + 共轭梯度求解器。
 * 被 Poisson 曲面重建、Laplacian 变形、位姿图优化共享。
 */
class SparseMatrix(val rows: Int, val cols: Int) {

    private val rowStarts = IntArray(rows + 1)
    private val colList = ArrayList<Int>()
    private val valList = ArrayList<Float>()
    private var frozen = false

    /** 累加值（组装阶段使用）。调用 [freeze] 后不再允许 add。 */
    fun add(row: Int, col: Int, value: Float) {
        check(!frozen) { "Matrix frozen; cannot add." }
        check(row in 0 until rows && col in 0 until cols)
        colList.add(col)
        valList.add(value)
        rowStarts[row + 1]++
    }

    /** 锁定结构并构建 CSR 行偏移。之后可求解。 */
    fun freeze() {
        if (frozen) return
        for (i in 1..rows) rowStarts[i] += rowStarts[i - 1]
        frozen = true
    }

    /** 矩阵-向量乘法 y = A * x。 */
    fun mul(x: FloatArray, out: FloatArray) {
        out.fill(0f)
        for (r in 0 until rows) {
            var s = 0f
            for (k in rowStarts[r] until rowStarts[r + 1]) s += valList[k] * x[colList[k]]
            out[r] = s
        }
    }

    /** A^T * x（若方阵且对称则等价于 mul）。 */
    fun mulTranspose(x: FloatArray, out: FloatArray) {
        out.fill(0f)
        for (r in 0 until rows) {
            for (k in rowStarts[r] until rowStarts[r + 1]) {
                out[colList[k]] += valList[k] * x[r]
            }
        }
    }

    /**
     * 共轭梯度法求解 Ax = b（A 须为 SPD）。
     * @param rhs 右端向量
     * @param maxIter 最大迭代次数
     * @param tol 相对残差容限
     * @param diagPrecond 是否使用对角预条件（Jacobi）
     */
    fun solveCG(
        rhs: FloatArray,
        maxIter: Int = 200,
        tol: Float = 1e-6f,
        diagPrecond: Boolean = true,
    ): FloatArray {
        check(frozen) { "Matrix must be frozen before solving." }
        check(rhs.size == rows)

        val x = FloatArray(rows)
        val r = rhs.copyOf()
        val d = FloatArray(rows)
        val q = FloatArray(rows)
        val MInv = if (diagPrecond) buildDiagPrecond() else null

        // 初始残差与搜索方向
        if (MInv != null) {
            for (i in 0 until rows) d[i] = MInv[i] * r[i]
        } else {
            r.copyInto(d)
        }
        var deltaNew = dot(r, d)
        val delta0 = deltaNew
        val tol2 = tol * tol * delta0

        for (iter in 0 until maxIter) {
            mul(d, q)
            val alpha = deltaNew / dot(d, q)
            for (i in 0 until rows) x[i] += alpha * d[i]
            for (i in 0 until rows) r[i] -= alpha * q[i]

            if (MInv != null) {
                for (i in 0 until rows) q[i] = MInv[i] * r[i]
            } else {
                r.copyInto(q)
            }
            val deltaOld = deltaNew
            deltaNew = dot(r, q)
            if (deltaNew <= tol2) break

            val beta = deltaNew / deltaOld
            for (i in 0 until rows) d[i] = q[i] + beta * d[i]
        }
        return x
    }

    /** 构建对角预条件 M^-1：M_ii = 1 / A_ii。 */
    fun buildDiagPrecond(): FloatArray {
        val diag = FloatArray(rows)
        for (r in 0 until rows) {
            for (k in rowStarts[r] until rowStarts[r + 1]) {
                if (colList[k] == r) { diag[r] = 1f / maxOf(valList[k], 1e-12f); break }
            }
        }
        return diag
    }

    val nnz: Int get() = valList.size

    /** 获取 CSR 三元组（用于外部消费）。 */
    fun csrData(): Triple<IntArray, IntArray, FloatArray> {
        check(frozen)
        return Triple(rowStarts, colList.toIntArray(), valList.toFloatArray())
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    companion object {
        /** 从 COO 列表直接构建 CSR（一次性，无需 add/freeze）。 */
        fun fromCOO(rows: Int, cols: Int, entries: List<Triple<Int, Int, Float>>): SparseMatrix {
            val m = SparseMatrix(rows, cols)
            for ((r, c, v) in entries) {
                m.colList.add(c); m.valList.add(v); m.rowStarts[r + 1]++
            }
            for (i in 1..rows) m.rowStarts[i] += m.rowStarts[i - 1]
            m.frozen = true
            return m
        }
    }
}
