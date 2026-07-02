package com.bingbaihanji.fxgl3d.method.common

import com.bingbaihanji.fxgl3d.method.common.SparseMatrix
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SparseMatrixTest {

    @Test
    fun `freeze supports interleaved row insertion`() {
        val matrix = SparseMatrix(3, 3)
        matrix.add(2, 1, 5f)
        matrix.add(0, 0, 2f)
        matrix.add(1, 2, 3f)
        matrix.add(0, 2, 4f)
        matrix.freeze()

        val out = FloatArray(3)
        matrix.mul(floatArrayOf(10f, 20f, 30f), out)

        assertContentEquals(floatArrayOf(140f, 90f, 100f), out)
        assertEquals(4, matrix.nnz)
    }
}
