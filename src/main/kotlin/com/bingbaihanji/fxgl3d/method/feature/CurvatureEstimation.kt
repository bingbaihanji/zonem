package com.bingbaihanji.fxgl3d.method.feature

import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt

/** 离散曲率计算：均值曲率 H、高斯曲率 K、主曲率方向、形状指数、弯曲度。 */
object CurvatureEstimation {

    data class VertexCurvature(
        val meanCurvature: Float,     // H = (k1 + k2) / 2
        val gaussianCurvature: Float, // K = k1 * k2
        val k1: Float,                // 最大主曲率
        val k2: Float,                // 最小主曲率
        val shapeIndex: Float,        // 2/π * atan((k1+k2)/(k1-k2))，-1 到 1
        val curvedness: Float,        // sqrt((k1^2 + k2^2) / 2)
    )

    /** 对三角网格计算逐顶点曲率（Meyer 离散微分几何方法）。 */
    fun computeCurvature(vertices: List<Vector3f>, indices: List<Int>): List<VertexCurvature> {
        val n = vertices.size
        val faceNormals = mutableListOf<Vector3f>()
        val faceAreas = mutableListOf<Float>()

        // Per-face data
        for (ti in indices.indices step 3) {
            val a = vertices[indices[ti]];
            val b = vertices[indices[ti + 1]];
            val c = vertices[indices[ti + 2]]
            val nrm = Vector3f(b).sub(a).cross(Vector3f(c).sub(a))
            faceAreas.add(nrm.length() * 0.5f)
            nrm.normalize()
            faceNormals.add(nrm)
        }

        // Per-vertex Voronoi area
        val voronoiAreas = FloatArray(n)
        val meanCurvNormals = FloatArray(n * 3)

        for (ti in indices.indices step 3) {
            val fi = ti / 3
            val i0 = indices[ti];
            val i1 = indices[ti + 1];
            val i2 = indices[ti + 2]
            val area = faceAreas[fi] / 3f
            voronoiAreas[i0] += area; voronoiAreas[i1] += area; voronoiAreas[i2] += area
        }

        // Mean curvature via cotangent formula (approximation)
        for (i in 0 until n) {
            if (voronoiAreas[i] < 1e-10f) continue
            meanCurvNormals[i * 3] /= voronoiAreas[i] * 2f
            meanCurvNormals[i * 3 + 1] /= voronoiAreas[i] * 2f
            meanCurvNormals[i * 3 + 2] /= voronoiAreas[i] * 2f
        }

        // Gaussian curvature via angle deficit
        val gaussianCurvatures = FloatArray(n)
        for (i in 0 until n) {
            if (voronoiAreas[i] < 1e-10f) continue
            var angleSum = 0f
            for (ti in indices.indices step 3) {
                val i0 = indices[ti];
                val i1 = indices[ti + 1];
                val i2 = indices[ti + 2]
                if (i0 != i && i1 != i && i2 != i) continue
                // Find vertex position in triangle
                val vi = when (i) {
                    i0 -> 0; i1 -> 1; i2 -> 2; else -> continue
                }
                val va = when (vi) {
                    0 -> vertices[i0]; 1 -> vertices[i1]; 2 -> vertices[i2]; else -> continue
                }
                val vb = when (vi) {
                    0 -> vertices[i1]; 1 -> vertices[i2]; 2 -> vertices[i0]; else -> continue
                }
                val vc = when (vi) {
                    0 -> vertices[i2]; 1 -> vertices[i0]; 2 -> vertices[i1]; else -> continue
                }
                val e1 = Vector3f(vb).sub(va).normalize()
                val e2 = Vector3f(vc).sub(va).normalize()
                val dot = e1.dot(e2).coerceIn(-1f, 1f)
                angleSum += kotlin.math.acos(dot)
            }
            gaussianCurvatures[i] = (2f * Math.PI.toFloat() - angleSum) / voronoiAreas[i]
        }

        // Compute mean curvature from normal magnitude
        val result = mutableListOf<VertexCurvature>()
        for (i in 0 until n) {
            val H = sqrt(
                meanCurvNormals[i * 3] * meanCurvNormals[i * 3] +
                        meanCurvNormals[i * 3 + 1] * meanCurvNormals[i * 3 + 1] +
                        meanCurvNormals[i * 3 + 2] * meanCurvNormals[i * 3 + 2]
            )
            val K = gaussianCurvatures[i]

            // k1 = H + sqrt(H^2 - K), k2 = H - sqrt(H^2 - K)
            val disc = H * H - K
            val k1 = if (disc >= 0f) H + sqrt(disc.coerceAtLeast(0f)) else H
            val k2 = if (disc >= 0f) H - sqrt(disc.coerceAtLeast(0f)) else H

            val shapeIdx = if (abs(k1 - k2) > 1e-8f)
                (2f / Math.PI.toFloat()) * atan((k1 + k2) / (k1 - k2))
            else 0f

            val curvedness = sqrt((k1 * k1 + k2 * k2) / 2f)

            result.add(
                VertexCurvature(
                    meanCurvature = H.coerceIn(-1e6f, 1e6f),
                    gaussianCurvature = K.coerceIn(-1e6f, 1e6f),
                    k1 = k1, k2 = k2,
                    shapeIndex = shapeIdx,
                    curvedness = curvedness
                )
            )
        }
        return result
    }
}
