package com.bingbaihanji.fxgl3d.processing

import org.joml.Vector3f
import kotlin.math.*

/**
 * Poisson 曲面重建（Kazhdan et al. 2006 简化版 — 规则网格）。
 * 从带法线的点云重建三角形网格。
 */
object PoissonReconstruction {

    /**
     * @param points 输入点云
     * @param normals 每点法线（须已归一化且朝向一致）
     * @param depth 八叉树深度，等效网格分辨率 2^depth
     * @param padRatio 包围盒外扩比例
     */
    fun reconstruct(
        points: List<Vector3f>,
        normals: List<Vector3f>,
        depth: Int = 7,
        padRatio: Float = 0.1f,
    ): Pair<FloatArray, IntArray> {
        require(points.size >= 10) { "Need at least 10 points" }
        require(points.size == normals.size)

        // Bounding box
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (p in points) {
            if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
            if (p.z < minZ) minZ = p.z; if (p.z > maxZ) maxZ = p.z
        }

        val dx = (maxX - minX) * padRatio; val dy = (maxY - minY) * padRatio; val dz = (maxZ - minZ) * padRatio
        val ox = minX - dx; val oy = minY - dy; val oz = minZ - dz
        val sx = maxX + dx; val sy = maxY + dy; val sz = maxZ + dz

        val maxSize = max(max(sx - ox, sy - oy), sz - oz)
        val cellSize = maxSize / (1 shl depth)
        val nx = (1 shl depth) + 1; val ny = (1 shl depth) + 1; val nz = (1 shl depth) + 1
        val totalVerts = nx * ny * nz

        // Accumulate vector field and weights at grid vertices
        val vecX = FloatArray(totalVerts)
        val vecY = FloatArray(totalVerts)
        val vecZ = FloatArray(totalVerts)
        val weights = FloatArray(totalVerts)

        val invCell = 1f / cellSize
        for (pi in points.indices) {
            val p = points[pi]; val n = normals[pi]
            val gx = (p.x - ox) * invCell; val gy = (p.y - oy) * invCell; val gz = (p.z - oz) * invCell
            val ix = gx.toInt().coerceIn(0, nx - 2)
            val iy = gy.toInt().coerceIn(0, ny - 2)
            val iz = gz.toInt().coerceIn(0, nz - 2)
            val fx = gx - ix; val fy = gy - iy; val fz = gz - iz

            for (dzIdx in 0..1) {
                val wz = if (dzIdx == 0) 1f - fz else fz
                val k = iz + dzIdx
                if (k < 0 || k >= nz) continue
                for (dyIdx in 0..1) {
                    val wy = if (dyIdx == 0) 1f - fy else fy
                    val j = iy + dyIdx
                    if (j < 0 || j >= ny) continue
                    for (dxIdx in 0..1) {
                        val wx = if (dxIdx == 0) 1f - fx else fx
                        val i = ix + dxIdx
                        if (i < 0 || i >= nx) continue
                        val w = wx * wy * wz
                        val idx = (k * ny + j) * nx + i
                        vecX[idx] += n.x * w; vecY[idx] += n.y * w; vecZ[idx] += n.z * w
                        weights[idx] += w
                    }
                }
            }
        }

        // Normalize vector field
        for (i in 0 until totalVerts) {
            if (weights[i] > 1e-10f) {
                val invW = 1f / weights[i]
                vecX[i] *= invW; vecY[i] *= invW; vecZ[i] *= invW
            }
        }

        // Divergence: ∇·V at each grid vertex using central differences
        val divergence = FloatArray(totalVerts)
        for (iz in 0 until nz) {
            for (iy in 0 until ny) {
                for (ix in 0 until nx) {
                    val idx = (iz * ny + iy) * nx + ix
                    // Central differences of V
                    val vx1 = if (ix + 1 < nx) vecX[iz * ny * nx + iy * nx + ix + 1] else 0f
                    val vx0 = if (ix > 0) vecX[iz * ny * nx + iy * nx + ix - 1] else 0f
                    val vy1 = if (iy + 1 < ny) vecY[iz * ny * nx + (iy + 1) * nx + ix] else 0f
                    val vy0 = if (iy > 0) vecY[iz * ny * nx + (iy - 1) * nx + ix] else 0f
                    val vz1 = if (iz + 1 < nz) vecZ[(iz + 1) * ny * nx + iy * nx + ix] else 0f
                    val vz0 = if (iz > 0) vecZ[(iz - 1) * ny * nx + iy * nx + ix] else 0f
                    divergence[idx] = (vx1 - vx0 + vy1 - vy0 + vz1 - vz0) / (2f * cellSize)
                }
            }
        }

        // Build sparse Laplacian system (7-point stencil) — interior vertices only
        // idx → systemRow mapping
        val rowMap = IntArray(totalVerts) { -1 }
        var nRows = 0
        for (iz in 1 until nz - 1) {
            for (iy in 1 until ny - 1) {
                for (ix in 1 until nx - 1) {
                    rowMap[(iz * ny + iy) * nx + ix] = nRows++
                }
            }
        }

        val h2 = cellSize * cellSize
        val mat = SparseMatrix(nRows, nRows)
        val rhs = FloatArray(nRows)

        for (iz in 1 until nz - 1) {
            for (iy in 1 until ny - 1) {
                for (ix in 1 until nx - 1) {
                    val idx = (iz * ny + iy) * nx + ix
                    val row = rowMap[idx]
                    if (row < 0) continue

                    mat.add(row, row, -6f)

                    fun addNbr(ni: Int, nj: Int, nk: Int) {
                        val nIdx = (nk * ny + nj) * nx + ni
                        val nRow = rowMap[nIdx]
                        if (nRow >= 0) mat.add(row, nRow, 1f) // interior neighbor
                        // boundary neighbors: fixed at 0, contributes 0 to Laplacian
                    }
                    addNbr(ix + 1, iy, iz); addNbr(ix - 1, iy, iz)
                    addNbr(ix, iy + 1, iz); addNbr(ix, iy - 1, iz)
                    addNbr(ix, iy, iz + 1); addNbr(ix, iy, iz - 1)

                    rhs[row] = divergence[idx] * h2
                }
            }
        }

        mat.freeze()

        // Solve
        val solution = mat.solveCG(rhs, maxIter = 400, tol = 1e-5f)

        // Build full grid values (boundary = 0, interior from solution)
        val gridValues = FloatArray(totalVerts)
        for (i in 0 until totalVerts) {
            val row = rowMap[i]
            gridValues[i] = if (row >= 0) solution[row] else 0f
        }

        // Compute iso level as average value at input points
        var isoSum = 0f; var isoCount = 0
        for (pi in points.indices) {
            val p = points[pi]
            val gx = (p.x - ox) * invCell; val gy = (p.y - oy) * invCell; val gz = (p.z - oz) * invCell
            val ix = gx.toInt().coerceIn(0, nx - 2)
            val iy = gy.toInt().coerceIn(0, ny - 2)
            val iz = gz.toInt().coerceIn(0, nz - 2)
            val fx = gx - ix; val fy = gy - iy; val fz = gz - iz
            var valAtP = 0f
            for (dzI in 0..1) for (dyI in 0..1) for (dxI in 0..1) {
                val wx = if (dxI == 0) 1f - fx else fx
                val wy = if (dyI == 0) 1f - fy else fy
                val wz = if (dzI == 0) 1f - fz else fz
                val idx = ((iz + dzI) * ny + (iy + dyI)) * nx + (ix + dxI)
                val gv = gridValues.getOrElse(idx) { 0f }
                valAtP += gv * wx * wy * wz
            }
            isoSum += valAtP; isoCount++
        }
        val isoLevel = if (isoCount > 0) isoSum / isoCount else 0f

        // Marching cubes
        val grid = MarchingCubes.Grid(ox, oy, oz, cellSize, nx, ny, nz)
        return MarchingCubes.extract(grid, gridValues, isoLevel)
    }

    /** 建议八叉树深度。 */
    fun suggestDepth(points: List<Vector3f>): Int {
        val n = points.size
        return when {
            n < 500 -> 5
            n < 2000 -> 6
            n < 10000 -> 7
            n < 50000 -> 8
            else -> 9
        }
    }
}
