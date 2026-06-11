package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.animation.AnimationPlayer
import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.loader.GltfLoader
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.renderer.Renderer
import com.bingbaihanji.fxgl3d.scene.project.ProjectFile
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.util.GpuPicker
import com.bingbaihanji.fxgl3d.util.RayPicker
import org.joml.Vector3f
import java.io.File

data class ModelLoadedEvent(val sceneObject: SceneObject)
data class ModelRemovedEvent(val sceneObject: SceneObject)
data class SelectionChangedEvent(val sceneObject: SceneObject?)
data class LoadErrorEvent(val message: String, val path: String)

/**
 * 场景管理器：3D 场景的核心编排者。
 * 负责模型加载/卸载、选择管理、相机适配、动画绑定、项目存取。
 * 通过委托拆分职责：GizmoController（拖拽）、ModelImporter（加载适配）。
 */
class SceneManager(
    val loaderRegistry: LoaderRegistry,
    val camera: ArcballCamera,
) : Disposable {
    val sceneGraph = SceneGraph()
    val renderer = Renderer(sceneGraph, camera)
    val gridHelper = GridHelper()
    var trackballRadius: Float = 1.0f
    val animationPlayer = AnimationPlayer()
    private var modelCenter = Vector3f(0f, 0f, 0f)

    var selectedObject: SceneObject? = null
        private set

    @Volatile
    var suppressOutline: Boolean = false

    private val pendingDisposals = mutableListOf<SceneObject>()

    val gizmo = GizmoController()
    private val importer = ModelImporter(loaderRegistry, camera, renderer)
    private var pendingGridRebuild = false
    val gpuPicker = GpuPicker()
    private var nextPickId = 1
    private var gridSize = 200
    private var gridStep = 1.0f

    /** 初始化渲染器和网格辅助对象 */
    fun init() {
        renderer.init()
        gpuPicker.init()
        gridHelper.init()
        renderer.setOverlayVAOs(gridHelper.vao, gridHelper.indexCount, 0, 0)
    }

    fun loadModel(path: String): SceneObject? {
        return try {
            val result = importer.import(path) ?: return null
            result.sceneObject.pickId = nextPickId++
            result.sceneObject.sourceDir = File(path).parentFile?.absolutePath
            sceneGraph.add(result.sceneObject)

            modelCenter.set(result.modelCenter)
            trackballRadius = result.trackballRadius

            // Store per-object data for multi-model support
            result.sceneObject.modelCenter.set(result.modelCenter)
            result.sceneObject.boundingRadius = result.trackballRadius

            // Rebuild grid: cover ~3x model extent, 40 lines per half-axis
            val halfExtent = result.modelSize * 1.5f
            gridSize = 40
            gridStep = halfExtent / 40f
            pendingGridRebuild = true

            // Bind animations from glTF if available; leave existing animation untouched for non-animated formats
            val ext = File(path).extension.lowercase()
            val loader = loaderRegistry.getLoader(ext)
            if (loader is GltfLoader && loader.lastAnimations.isNotEmpty()) {
                animationPlayer.unbindAll()
                animationPlayer.stop()
                result.sceneObject.animations = loader.lastAnimations
                animationPlayer.bindObject(result.sceneObject)
                animationPlayer.currentClip = loader.lastAnimations.first()
                if (loader.lastSkinData != null) {
                    result.sceneObject.skinningData = loader.lastSkinData
                    animationPlayer.boneToNodeName = loader.lastBoneToNode
                }
                animationPlayer.play()
            }

            EventBus.publish(ModelLoadedEvent(result.sceneObject))
            result.sceneObject
        } catch (e: Exception) {
            EventBus.publish(LoadErrorEvent(e.message ?: "Unknown error", path))
            null
        }
    }

    /** Must be called on GL thread (from render loop) */
    @Synchronized
    fun processPendingUploads() {
        // Deferred disposal (safe on GL thread)
        for (obj in pendingDisposals) {
            obj.dispose()
        }
        pendingDisposals.clear()

        for (obj in sceneGraph.allObjects) {
            if (obj.needsGpuUpload) {
                obj.uploadToGPU()
            }
        }

        if (pendingGridRebuild) {
            gridHelper.rebuild(gridSize, gridStep)
            renderer.setOverlayVAOs(gridHelper.vao, gridHelper.indexCount, 0, 0)
            pendingGridRebuild = false
        }
    }

    fun updateAnimation(deltaTime: Float) {
        animationPlayer.update(deltaTime)
    }

    /** 从场景中移除指定模型并触发移除事件。
     * GPU 资源延迟到渲染线程销毁（通过 pendingDisposals）。 */
    fun removeModel(obj: SceneObject) {
        sceneGraph.detach(obj)
        synchronized(this) { pendingDisposals.add(obj) }
        EventBus.publish(ModelRemovedEvent(obj))
        if (selectedObject == obj) selectObject(null)
    }

    /** 选中或取消选中场景对象，触发选中变更事件 */
    fun selectObject(obj: SceneObject?) {
        if (selectedObject === obj) return
        selectedObject = obj
        EventBus.publish(SelectionChangedEvent(obj))
    }

    @Synchronized
    fun clearAll() {
        pendingDisposals.addAll(sceneGraph.detachAll())
        selectObject(null)
        resetCamera()
    }

    fun resetCamera() {
        val near = camera.nearPlane
        val far = camera.farPlane
        val minD = camera.minDistance
        val maxD = camera.maxDistance
        camera.reset()
        camera.nearPlane = near
        camera.farPlane = far
        camera.minDistance = minD
        camera.maxDistance = maxD
        camera.updateProjection()

        val obj = selectedObject
        val worldCenter = obj?.transform?.getMatrix()?.transformPosition(Vector3f(obj.modelCenter))
            ?: Vector3f(modelCenter)
        camera.setTarget(worldCenter.x, worldCenter.y, worldCenter.z)

        val radius = obj?.boundingRadius ?: trackballRadius
        val scale = obj?.transform?.scale?.x ?: 1f
        camera.setDistance(radius * scale * 1.5f)
    }

    /** 请求 GPU 拾取（可从 UI 线程调用，结果在下一帧处理） */
    fun requestPick(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int) {
        gpuPicker.requestPick(screenX, screenY)
    }

    /** 执行待处理的 GPU 拾取请求（必须在 GL 线程调用） */
    fun processPendingPick(viewMatrix: org.joml.Matrix4f, projMatrix: org.joml.Matrix4f, vpW: Int, vpH: Int): SceneObject? {
        val id = gpuPicker.executePick(sceneGraph.allObjects, viewMatrix, projMatrix, vpW, vpH)
        if (id < 0) return null
        return gpuPicker.findObject(id, sceneGraph.allObjects)
    }

    /** 通过屏幕坐标进行射线拾取（CPU 备选），返回被选中的场景对象 */
    fun pick(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int): SceneObject? {
        val (origin, dir) = camera.screenToWorldRay(screenX, screenY, viewportW, viewportH)
        return RayPicker.pick(origin, dir, sceneGraph.allObjects)?.sceneObject
    }


    /** 将当前场景（相机状态和对象变换）保存到项目文件 */
    fun saveProject(path: String) {
        ProjectFile.save(path, camera, sceneGraph.allObjects)
    }

    /** 从项目文件恢复场景状态（相机位置和对象变换） */
    fun loadProject(path: String) {
        val data = ProjectFile.load(path)
        camera.setTarget(data.camera.targetX, data.camera.targetY, data.camera.targetZ)
        camera.setDistance(data.camera.distance)
        for (objData in data.objects) {
            val existingObj = sceneGraph.allObjects.find { it.name == objData.name }
            if (existingObj != null) {
                existingObj.visible = objData.visible
                existingObj.transform.position.set(objData.posX, objData.posY, objData.posZ)
                existingObj.transform.scale.set(objData.scaleX, objData.scaleY, objData.scaleZ)
            }
        }
    }

    override fun dispose() {
        renderer.dispose(); gpuPicker.dispose(); gridHelper.dispose(); sceneGraph.dispose()
    }
}
