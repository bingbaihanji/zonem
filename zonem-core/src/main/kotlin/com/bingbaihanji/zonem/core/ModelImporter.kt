package com.bingbaihanji.zonem.core

import com.bingbaihanji.zonem.api.loader.LoaderRegistry
import com.bingbaihanji.zonem.model.AnimationClip
import com.bingbaihanji.zonem.model.SkinningData
import org.joml.Vector3f
import kotlin.math.sqrt

/** 导入结果：场景对象 + 动画/蒙皮数据 + 包围盒与相机适配参数。 */
data class ImportResult(
    val sceneObject: SceneObject,
    val animations: List<AnimationClip>,
    val skinningData: SkinningData?,
    val boneToNode: Map<String, String>,
    val modelCenter: Vector3f,
    val trackballRadius: Float,
    val modelSize: Float,
)

/**
 * 模型导入器：加载模型文件并自动适配相机参数、包围盒和 trackball 半径。
 * 纯 CPU 操作，不涉及 GL 调用，可在任意线程调用。
 */
object ModelImporter {
    private lateinit var loaderRegistry: LoaderRegistry
    private lateinit var camera: ArcballCamera

    fun init(loaderRegistry: LoaderRegistry, camera: ArcballCamera) {
        this.loaderRegistry = loaderRegistry
        this.camera = camera
    }

    fun import(path: String): ImportResult? {
        val loaded = loaderRegistry.load(path)
        val model = loaded.model
        val obj = SceneObject(model)
        obj.transform.reset()
        obj.prepareGPUData()

        val (min, max) = model.boundingBox
        val cx = (min.x + max.x) / 2f
        val cy = (min.y + max.y) / 2f
        val cz = (min.z + max.z) / 2f
        val center = Vector3f(cx, cy, cz)

        val dx = max.x - min.x
        val dy = max.y - min.y
        val dz = max.z - min.z
        val size = maxOf(dx, dy, dz).coerceAtLeast(0.01f)
        val tbRadius = (sqrt((dx * dx + dy * dy + dz * dz).toDouble()) / 2.0).toFloat()
            .coerceAtLeast(0.01f)

        camera.setTarget(cx, cy, cz)
        // 与 Android 端 CameraProfile 对齐:允许贴近观察,近裁面不再在模型内部切掉画面
        camera.minDistance = (size * 0.02f).coerceAtLeast(0.0001f)
        camera.maxDistance = (size * 20f).coerceAtLeast(size * 1.5f)
        if (!camera.clipPlanesLocked) {
            camera.nearPlane = (size * 0.01f).coerceIn(0.00001f, 0.1f)
            camera.farPlane = (size * 100f).coerceIn(1f, 10000f)
        }
        camera.orthographic = false
        camera.updateProjection()
        camera.setDistance(size * 1.5f)

        // 自动检测透明：BLEND(alphaMode=2) 必定透明；opacity<1 或 opacity 贴图仅作为
        // 旧 MTL/OBJ 资产与桌面 OpenGL 回退路径的兼容判据。MASK(alphaMode=1) 由片元
        // 按 alphaCutoff 镂空，不会因该标志被整体跳过；逐材质队列由渲染器按 alphaMode 决定。
        val hasTransparency = model.materials.any { m ->
            m.alphaMode == 2 || m.opacity < 0.999f || m.opacityTexturePath != null
        }
        obj.isTransparent = hasTransparency

        return ImportResult(
            sceneObject = obj,
            animations = loaded.animations,
            skinningData = loaded.skinningData,
            boneToNode = loaded.boneToNode,
            modelCenter = center,
            trackballRadius = tbRadius,
            modelSize = size,
        )
    }
}
