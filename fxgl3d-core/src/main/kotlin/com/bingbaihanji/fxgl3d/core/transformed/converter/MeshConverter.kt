package com.bingbaihanji.fxgl3d.core.transformed.converter

import com.bingbaihanji.fxgl3d.core.SceneObject
import com.bingbaihanji.fxgl3d.model.Model

/** 处理结果 (Model) → SceneObject 转换器。 */
object MeshConverter {
    fun toSceneObject(model: Model, name: String): SceneObject {
        val obj = SceneObject(model)
        obj.name = name
        obj.prepareGPUData()
        return obj
    }
}
