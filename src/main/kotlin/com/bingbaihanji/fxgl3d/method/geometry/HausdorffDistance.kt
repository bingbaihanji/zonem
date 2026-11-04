package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.common.KdTree
import org.joml.Vector3f
import kotlin.math.sqrt

/** Hausdorff 距离计算。 */
object HausdorffDistance {

    /**
     * 计算两个网格/点云之间的 Hausdorff 距离。
     * @return (max distance, mean distance, RMS distance)
     */
    fun compute(source: List<Vector3f>, target: List<Vector3f>, signal: TaskSignal = TaskSignal.NONE): Triple<Float, Float, Float> {
        val targetKd = KdTree(target)
        var maxDist = 0f;
        var sum = 0f;
        var sumSq = 0f

        for ((si, p) in source.withIndex()) {
            if (si % 1024 == 0) {
                signal.ensureActive()
                signal.onProgress(si / source.size.toFloat(), "Hausdorff")
            }
            val nearest = targetKd.nearest(p)
            val dist = if (nearest != null) sqrt(nearest.second) else 0f
            if (dist > maxDist) maxDist = dist
            sum += dist; sumSq += dist * dist
        }
        val mean = sum / source.size
        val rms = sqrt(sumSq / source.size)
        return Triple(maxDist, mean, rms)
    }

    /** 双向 Hausdorff 距离。 */
    fun computeBidirectional(a: List<Vector3f>, b: List<Vector3f>, signal: TaskSignal = TaskSignal.NONE): Triple<Float, Float, Float> {
        val (maxAB, meanAB, rmsAB) = compute(a, b, signal)
        val (maxBA, meanBA, rmsBA) = compute(b, a, signal)
        return Triple(maxOf(maxAB, maxBA), (meanAB + meanBA) / 2f, maxOf(rmsAB, rmsBA))
    }
}
