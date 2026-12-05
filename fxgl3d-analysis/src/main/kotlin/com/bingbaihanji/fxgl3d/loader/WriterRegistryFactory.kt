package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.loader.ModelWriterRegistry

/** 创建注册了全部内置导出器的 api 注册中心 */
object WriterRegistryFactory {
    fun create(): ModelWriterRegistry {
        val r = ModelWriterRegistry()
        r.register(ObjWriter())
        r.register(StlWriter())
        return r
    }
}
