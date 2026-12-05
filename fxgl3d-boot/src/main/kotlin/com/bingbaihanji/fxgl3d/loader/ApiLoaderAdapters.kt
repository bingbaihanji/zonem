package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.api.draw.Bounds3
import com.bingbaihanji.fxgl3d.api.loader.LoadedModel
import com.bingbaihanji.fxgl3d.api.loader.ModelInfo as ApiModelInfo
import com.bingbaihanji.fxgl3d.api.loader.ModelLoader as ApiModelLoader
import com.bingbaihanji.fxgl3d.api.loader.LoaderRegistry as ApiLoaderRegistry

/**
 * 把 boot 现有 ModelLoader 适配为 api 的加载器 SPI。
 * glTF 的动画/蒙皮 side-channel 在此聚合成 [LoadedModel]，core 不再强转 GltfLoader。
 */
class ApiModelLoaderAdapter(private val delegate: ModelLoader) : ApiModelLoader {

    override fun getExtensions(): List<String> = delegate.extensions

    override fun load(path: String): LoadedModel {
        val model = delegate.load(path)
        return if (delegate is GltfLoader) {
            LoadedModel(model, delegate.lastAnimations, delegate.lastSkinData, delegate.lastBoneToNode)
        } else {
            LoadedModel.of(model)
        }
    }

    override fun probe(path: String): ApiModelInfo {
        val info = delegate.probe(path)
        return ApiModelInfo(
            info.vertexCount,
            info.triangleCount,
            info.hasNormals,
            info.hasTexCoords,
            info.hasColors,
            Bounds3.of(info.boundingBox.first, info.boundingBox.second),
        )
    }
}

/** 创建注册了全部内置加载器的 api 注册中心。 */
fun createApiLoaderRegistry(): ApiLoaderRegistry {
    val registry = ApiLoaderRegistry()
    registry.register(ApiModelLoaderAdapter(GltfLoader()))
    registry.register(ApiModelLoaderAdapter(ObjLoader()))
    registry.register(ApiModelLoaderAdapter(StlLoader()))
    registry.register(ApiModelLoaderAdapter(PlyLoader()))
    registry.register(ApiModelLoaderAdapter(PcdLoader()))
    return registry
}
