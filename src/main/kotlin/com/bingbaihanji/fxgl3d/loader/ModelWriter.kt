package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Transform

/** 模型导出器接口 */
interface ModelWriter {
    val extension: String
    fun write(model: Model, path: String) = write(model, Transform(), path)
    fun write(model: Model, transform: Transform, path: String)
}
