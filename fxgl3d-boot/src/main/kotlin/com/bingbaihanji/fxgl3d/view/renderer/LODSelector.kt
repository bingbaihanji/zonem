package com.bingbaihanji.fxgl3d.view.renderer

import com.bingbaihanji.fxgl3d.model.Transform
import com.bingbaihanji.fxgl3d.util.Config
import org.joml.Vector3f

/** 根据相机距离选择 LOD 级别 */
object LODSelector {

    /**
     * @param radius 对象包围球半径（世界空间）
     * @return LOD 级别：0=全细节, 1=LOD1, 2=LOD2...
     */
    fun selectLOD(transform: Transform, cameraPos: Vector3f, radius: Float): Int {
        val mat = transform.getMatrix()
        val objPos = Vector3f(mat.m30(), mat.m31(), mat.m32())
        val distance = objPos.distance(cameraPos)

        val cfg = Config.render
        for (i in cfg.lodDistances.indices) {
            if (distance < cfg.lodDistances[i] * radius) return i
        }
        return cfg.lodDistances.size
    }
}
