package com.bingbaihanji.fxgl3d.method.common

/**
 * CSR（Compressed Sparse Row）格式稀疏矩阵 + 共轭梯度求解器。
 * 被 Poisson 曲面重建、Laplacian 变形、位姿图优化共享。
 */
class SparseMatrix(val rows: Int, val cols: Int) {

    private val rowStarts = IntArray(rows + 1)
    private var colData = IntArray(16)
    private var valData = FloatArray(16)
    private var rowData = IntArray(16) // stored during add for correct freeze ordering
    private var entryCount = 0
    private var frozen = false

    /** 累加值（组装阶段使用）。调用 [freeze] 后不再允许 add。支持跨行交错写入。 */
    fun add(row: Int, col: Int, value: Float) {
        check(!frozen) { "Matrix frozen; cannot add." }
        check(row in 0 until rows && col in 0 until cols)
        ensureCapacity(entryCount + 1)
        colData[entryCount] = col
        valData[entryCount] = value
        rowData[entryCount] = row
        entryCount++
        rowStarts[row + 1]++
    }

    /** 锁定结构并按行重排为 CSR 格式（处理非按行序写入的数据）。 */
    fun freeze() {
        if (frozen) return
        for (i in 1..rows) rowStarts[i] += rowStarts[i - 1]
        // Reorder by row using insertion pointers
        val sortedCols = IntArray(entryCount)
        val sortedVals = FloatArray(entryCount)
        val pos = IntArray(rows) { i -> rowStarts[i] } // insertion pointer per row
        for (i in 0 until entryCount) {
            val r = rowData[i]
            val dst = pos[r]++
            sortedCols[dst] = colData[i]
            sortedVals[dst] = valData[i]
        }
        colData = sortedCols
        valData = sortedVals
        rowData = IntArray(0) // no longer needed
        frozen = true
    }

    /** 矩阵-向量乘法 y = A * x。 */
    fun mul(x: FloatArray, out: FloatArray) {
        out.fill(0f)
        for (r in 0 until rows) {
            var s = 0f
            for (k in rowStarts[r] until rowStarts[r + 1]) s += valData[k] * x[colData[k]]
            out[r] = s
        }
    }

    /** A^T * x（若方阵且对称则等价于 mul）。 */
    fun mulTranspose(x: FloatArray, out: FloatArray) {
        out.fill(0f)
        for (r in 0 until rows) {
            for (k in rowStarts[r] until rowStarts[r + 1]) {
                out[colData[k]] += valData[k] * x[r]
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
        signal: TaskSignal = TaskSignal.NONE,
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
            signal.ensureActive()
            signal.onProgress(iter.toFloat() / maxIter, "")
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
                if (colData[k] == r) {
                    diag[r] = 1f / maxOf(valData[k], 1e-12f); break
                }
            }
        }
        return diag
    }

    val nnz: Int get() = entryCount

    /** 获取 CSR 三元组（用于外部消费）。 */
    fun csrData(): Triple<IntArray, IntArray, FloatArray> {
        check(frozen)
        return Triple(rowStarts, colData.copyOf(entryCount), valData.copyOf(entryCount))
    }

    private fun ensureCapacity(required: Int) {
        if (required <= colData.size) return
        var newSize = colData.size
        while (newSize < required) newSize *= 2
        colData = colData.copyOf(newSize)
        valData = valData.copyOf(newSize)
        rowData = rowData.copyOf(newSize)
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    companion object {
        /** 从 COO 列表构建 CSR（通过 add/freeze 保证正确的行排序）。 */
        fun fromCOO(rows: Int, cols: Int, entries: List<Triple<Int, Int, Float>>): SparseMatrix {
            val m = SparseMatrix(rows, cols)
            for ((r, c, v) in entries) m.add(r, c, v)
            m.freeze()
            return m
        }
    }
}
