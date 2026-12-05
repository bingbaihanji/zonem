package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import java.io.File

/** 加载器注册中心：将文件扩展名映射到对应的 ModelLoader，提供统一的加载入口 */
class LoaderRegistry {
    private val loaders: MutableMap<String, ModelLoader> = mutableMapOf()

    /** 注册加载器，将其支持的所有扩展名加入映射 */
    fun register(loader: ModelLoader) {
        loader.extensions.forEach { ext ->
            val key = ext.lowercase().let { if (it.startsWith(".")) it else ".$it" }
            loaders[key] = loader
        }
    }

    /** 加载指定路径的模型，返回 Model */
    fun load(path: String): Model {
        val ext = File(path).extension.lowercase()
        val loader = loaders[".$ext"] ?: throw UnsupportedFormatException(ext)
        return loader.load(path)
    }

    /** 探测模型文件信息（顶点数、三角形数等），不加载完整模型 */
    fun probe(path: String): ModelInfo {
        val ext = File(path).extension.lowercase()
        val loader = loaders[".$ext"] ?: throw UnsupportedFormatException(ext)
        return loader.probe(path)
    }

    val supportedExtensions: List<String> get() = loaders.keys.toList()

    /** 根据扩展名获取对应的加载器 */
    fun getLoader(ext: String): ModelLoader? {
        val key = ext.lowercase().let { if (it.startsWith(".")) it else ".$it" }
        return loaders[key]
    }

    companion object {
        /** 创建默认加载器注册中心，注册所有内置格式加载器 */
        fun createWithDefaults(): LoaderRegistry {
            val registry = LoaderRegistry()
            registry.register(GltfLoader())
            registry.register(ObjLoader())
            registry.register(StlLoader())
            registry.register(PlyLoader())
            registry.register(PcdLoader())
            return registry
        }
    }
}
