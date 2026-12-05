package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.loader.LoaderRegistry

/** 创建注册了全部内置加载器的 api 注册中心 */
object LoaderRegistryFactory {
    fun create(): LoaderRegistry {
        val r = LoaderRegistry()
        r.register(GltfLoader())
        r.register(ObjLoader())
        r.register(StlLoader())
        r.register(PlyLoader())
        r.register(PcdLoader())
        return r
    }
}
