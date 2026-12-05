package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.view.renderer.Renderer
import org.joml.Vector3f
import kotlin.math.sqrt

data class ModelImportResult(
    val sceneObject: SceneObject,
    val trackballRadius: Float,
    val modelSize: Float,
    val modelCenter: Vector3f,
)

/**
 * 模型导入器：加载模型文件并自动适配相机参数、包围盒和 trackball 半径。
 * 纯 CPU 操作，不涉及 GL 调用，可在任意线程调用。
 */
object ModelImporter {
    private lateinit var loaderRegistry: LoaderRegistry
    private lateinit var camera: ArcballCamera
    private lateinit var renderer: Renderer

    fun init(loaderRegistry: LoaderRegistry, camera: ArcballCamera, renderer: Renderer) {
        this.loaderRegistry = loaderRegistry
        this.camera = camera
        this.renderer = renderer
    }

    fun import(path: String): ModelImportResult? {
        val model = loaderRegistry.load(path)
        val obj = SceneObject(model)
        obj.transform.reset()
        obj.prepareGPUData()

        val (min, max) = model.boundingBox
        val cx = (min.x + max.x) / 2f
        val cy = (min.y + max.y) / 2f
        val cz = (min.z + max.z) / 2f
        val center = Vector3f(cx, cy, cz)
        renderer.modelCenter.set(cx, cy, cz)

        val dx = max.x - min.x
        val dy = max.y - min.y
        val dz = max.z - min.z
        val size = maxOf(dx, dy, dz).coerceAtLeast(0.01f)
        val tbRadius = (sqrt((dx * dx + dy * dy + dz * dz).toDouble()) / 2.0).toFloat()
            .coerceAtLeast(0.01f)
        renderer.trackballRadius = tbRadius

        camera.setTarget(cx, cy, cz)
        camera.minDistance = size * 0.05f
        camera.maxDistance = size * 20f
        if (!camera.clipPlanesLocked) {
            camera.nearPlane = (size * 0.5f).coerceAtLeast(0.01f)
            camera.farPlane = (size * 100f).coerceAtMost(10000f)
        }
        camera.orthographic = false
        camera.updateProjection()
        camera.setDistance(size * 1.5f)

        // 自动检测透明：任意材质 opacity < 1 或有 opacity 贴图
        val hasTransparency = model.materials.any { m ->
            m.opacity < 0.999f || m.opacityTexturePath != null
        }
        obj.isTransparent = hasTransparency

        return ModelImportResult(obj, tbRadius, size, center)
    }
}
