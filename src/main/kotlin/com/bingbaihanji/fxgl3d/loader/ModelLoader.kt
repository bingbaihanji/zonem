package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

/** 模型信息：顶点数、三角形数及属性检测结果 */
data class ModelInfo(
    val vertexCount: Int,
    val triangleCount: Int,
    val hasNormals: Boolean,
    val hasTexCoords: Boolean,
    val hasColors: Boolean,
    val boundingBox: AABB = AABB(Vector3f(), Vector3f()),
)

/** 模型加载异常 */
class ModelLoadException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** 不支持的格式异常 */
class UnsupportedFormatException(ext: String) : RuntimeException("Unsupported format: $ext")

/** 模型加载器接口：所有格式加载器需实现 load（加载模型）和 probe（探测信息） */
interface ModelLoader {
    // 文件后缀名
    val extensions: List<String>

    // 加载函数加载解析模型返回 com.bingbaihanji.fxgl3d.model.Model 模型数据
    fun load(path: String): Model

    // 模型信息：顶点数、三角形数及属性检测结果
    fun probe(path: String): ModelInfo
}
