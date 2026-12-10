package com.bingbaihanji.zonem.core.transformed.converter

import com.bingbaihanji.zonem.core.SceneObject
import com.bingbaihanji.zonem.model.Model

/** 处理结果 (Model) → SceneObject 转换器。 */
object MeshConverter {
    fun toSceneObject(model: Model, name: String): SceneObject {
        val obj = SceneObject(model)
        obj.name = name
        obj.prepareGPUData()
        return obj
    }
}
