package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.loader.GltfLoader
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.method.cloud.CloudCleaning
import com.bingbaihanji.fxgl3d.method.cloud.CloudClustering
import com.bingbaihanji.fxgl3d.method.cloud.CloudSampling
import com.bingbaihanji.fxgl3d.method.cloud.PointCloudOctree
import com.bingbaihanji.fxgl3d.method.cloud.RansacPlane
import com.bingbaihanji.fxgl3d.method.common.KdTree
import com.bingbaihanji.fxgl3d.method.feature.CurvatureEstimation
import com.bingbaihanji.fxgl3d.method.feature.IssKeypoints
import com.bingbaihanji.fxgl3d.method.feature.PointCloudNormals
import com.bingbaihanji.fxgl3d.method.geometry.*
import com.bingbaihanji.fxgl3d.method.registration.FastGlobalRegistration
import com.bingbaihanji.fxgl3d.method.registration.IcpPlane
import com.bingbaihanji.fxgl3d.method.registration.PoseGraph
import com.bingbaihanji.fxgl3d.model.*
import com.bingbaihanji.fxgl3d.scene.project.ProjectFile
import com.bingbaihanji.fxgl3d.util.*
import com.bingbaihanji.fxgl3d.view.renderer.GridHelper
import com.bingbaihanji.fxgl3d.view.renderer.Renderer
import javafx.application.Platform
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class ModelLoadedEvent(val sceneObject: SceneObject)
data class ModelGpuReadyEvent(val sceneObject: SceneObject)
data class ModelRemovedEvent(val sceneObject: SceneObject)
data class SelectionChangedEvent(val sceneObject: SceneObject?)
data class LoadErrorEvent(val message: String, val path: String)
data class StatusMessageEvent(val text: String)

/**
 * 场景管理器：3D 场景的核心编排者。
 * 负责模型加载/卸载、选择管理、相机适配、动画绑定、项目存取。
 * 通过委托拆分职责：GizmoController（拖拽）、ModelImporter（加载适配）。
 */
object SceneManager : Disposable {
    lateinit var loaderRegistry: LoaderRegistry
        private set
    lateinit var camera: ArcballCamera
        private set
    val sceneGraph = SceneGraph
    val renderer = Renderer(sceneGraph, ArcballCamera)
    val gridHelper = GridHelper()
    var trackballRadius: Float = 1.0f
    val animationPlayer = AnimationPlayer
    private var modelCenter = Vector3f(0f, 0f, 0f)

    fun init(loaderRegistry: LoaderRegistry, camera: ArcballCamera) {
        this.loaderRegistry = loaderRegistry
        this.camera = camera
        ModelImporter.init(loaderRegistry, ArcballCamera, renderer)
        importer = ModelImporter
        MeasureManager.init(ArcballCamera, SceneGraph)
    }

    private val selectedObjectRef = AtomicReference<SceneObject?>(null)
    val selectedObject: SceneObject?
        get() = selectedObjectRef.get()

    @Volatile
    var suppressOutline: Boolean = false

    private val pendingDisposals = mutableListOf<SceneObject>()

    /** 取消对象的待销毁计划（Undo 删除时调用，防止 GPU 数据被误销毁）。 */
    @Synchronized
    fun cancelPendingDisposal(obj: SceneObject) {
        pendingDisposals.remove(obj)
    }

    val gizmo = GizmoController
    val measureManager = MeasureManager
    private lateinit var importer: ModelImporter
    private var pendingGridRebuild = false
    val gpuPicker = GpuPicker()
    private var nextPickId = 1
    private var gridSize = 200
    private var gridStep = 1.0f

    /** 初始化渲染器和网格辅助对象 */
    fun initGL() {
        renderer.init()
        gpuPicker.init()
        gridHelper.init()
        renderer.setOverlayVAOs(gridHelper.vao, gridHelper.indexCount, 0, 0)
    }

    fun loadModel(path: String): SceneObject? {
        return try {
            val result = importer.import(path) ?: return null
            result.sceneObject.pickId = nextPickId++
            val sourceFile = File(path)
            result.sceneObject.sourceDir = sourceFile.parentFile?.absolutePath
            result.sceneObject.sourcePath = sourceFile.absolutePath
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
            EventBus.publish(StatusMessageEvent("模型已载入，正在上传 GPU: ${result.sceneObject.name}"))
            CommandHistory.record(AddObjectCommand(sceneGraph, result.sceneObject))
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
                scheduleLodGeneration(obj)
                EventBus.publish(ModelGpuReadyEvent(obj))
                EventBus.publish(StatusMessageEvent("模型已显示: ${obj.name}"))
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

    /** 已调度 LOD 生成的对象（避免重复提交后台任务） */
    private val lodScheduled =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<SceneObject, Boolean>())

    /** 进行中的 LOD 后台任务句柄（用于定点取消） */
    private val lodTasks = java.util.concurrent.ConcurrentHashMap<SceneObject, TaskRunner.TaskHandle>()

    /**
     * 后台线程为大网格/大点云生成 LOD 数据，完成后经 GlTaskQueue 在 GL 线程挂到 MeshEntry。
     * 三角形网格（≥5000 面）用 QEM 简化生成 50%/25% 两级；
     * 点云（≥10 万点）用八叉树代表点抽样生成 1/4、1/16 两级索引 LOD（共享主 VBO）。
     * 走 TaskRunner 后台槽：可取消、可报进度，但不阻塞用户任务。
     */
    fun scheduleLodGeneration(obj: SceneObject) {
        if (!Config.render.lodEnabled) return
        if (!lodScheduled.add(obj)) return
        val handle = TaskRunner.submitBackground("LOD: ${obj.name}") { signal ->
            try {
                val data = mutableMapOf<Int, MutableList<SceneObject.LodLevelData>>()
                for ((meshIndex, mesh) in obj.model.meshes.withIndex()) {
                    signal.ensureActive()
                    when (mesh.renderMode) {
                        RenderMode.TRIANGLES -> {
                            if (mesh.indices.size / 3 < 5000) continue
                            val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f), signal)
                            for (lod in lods) {
                                if (lod.indices.size >= mesh.indices.size) continue  // 简化无效
                                data.getOrPut(meshIndex) { mutableListOf() }.add(
                                    SceneObject.LodLevelData(
                                        SceneObject.packVertexData(lod.vertices),
                                        SceneObject.packIndexData(lod.indices),
                                        lod.vertices.size, lod.indices.size,
                                    )
                                )
                            }
                        }

                        RenderMode.POINTS -> {
                            if (mesh.vertices.size < 100_000) continue
                            val octree = PointCloudOctree(mesh.vertices.map { it.position })
                            for (target in intArrayOf(mesh.vertices.size / 4, mesh.vertices.size / 16)) {
                                signal.ensureActive()
                                if (target < 1000) continue
                                val sampled = octree.sampleRepresentatives(target)
                                data.getOrPut(meshIndex) { mutableListOf() }.add(
                                    SceneObject.LodLevelData(
                                        null, SceneObject.packIndexData(sampled.toList()),
                                        mesh.vertices.size, sampled.size,
                                    )
                                )
                            }
                        }

                        else -> {}
                    }
                }
                if (data.isNotEmpty()) {
                    signal.ensureActive()
                    GlTaskQueue.submit(Runnable { obj.attachLodBuffers(data) })
                }
            } catch (e: InterruptedException) {
                throw e   // 取消交回 runGuarded → CANCELLED 语义
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                lodTasks.remove(obj)
            }
        }
        lodTasks[obj] = handle
    }

    /** 从场景中移除指定模型并触发移除事件。
     * GPU 资源延迟到渲染线程销毁（通过 pendingDisposals）。 */
    fun removeModel(obj: SceneObject) {
        lodTasks.remove(obj)?.cancel()   // 停掉该对象的 LOD 后台任务
        sceneGraph.detach(obj)
        synchronized(this) { pendingDisposals.add(obj) }
        lodScheduled.remove(obj)
        CommandHistory.record(RemoveObjectCommand(sceneGraph, this, obj))
        EventBus.publish(ModelRemovedEvent(obj))
        if (selectedObject == obj) selectObject(null)
    }

    /** 选中或取消选中场景对象，触发选中变更事件 */
    fun selectObject(obj: SceneObject?) {
        val previous = selectedObjectRef.getAndSet(obj)
        if (previous === obj) return
        EventBus.publish(SelectionChangedEvent(obj))
    }

    @Synchronized
    fun clearAll() {
        TaskRunner.cancelBackground()   // 停掉全部 LOD 后台任务
        lodTasks.clear()
        lodScheduled.clear()
        pendingDisposals.addAll(sceneGraph.detachAll())
        CommandHistory.clear()
        selectObject(null)
        resetCamera()
    }

    fun resetCamera() {
        val near = ArcballCamera.nearPlane
        val far = ArcballCamera.farPlane
        val minD = ArcballCamera.minDistance
        val maxD = ArcballCamera.maxDistance
        ArcballCamera.reset()
        ArcballCamera.nearPlane = near
        ArcballCamera.farPlane = far
        ArcballCamera.minDistance = minD
        ArcballCamera.maxDistance = maxD
        ArcballCamera.updateProjection()

        val obj = selectedObject
        val worldCenter = obj?.transform?.getMatrix()?.transformPosition(Vector3f(obj.modelCenter))
            ?: Vector3f(modelCenter)
        ArcballCamera.setTarget(worldCenter.x, worldCenter.y, worldCenter.z)

        val radius = obj?.boundingRadius ?: trackballRadius
        val scale = obj?.transform?.scale?.x ?: 1f
        ArcballCamera.setDistance(radius * scale * 1.5f)
    }

    /** 请求 GPU 拾取（可从 UI 线程调用，结果在下一帧处理） */
    fun requestPick(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int) {
        gpuPicker.requestPick(screenX, screenY)
    }

    /** 执行待处理的 GPU 拾取请求（必须在 GL 线程调用） */
    fun processPendingPick(
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
        vpW: Int,
        vpH: Int
    ): SceneObject? {
        val id = gpuPicker.executePick(sceneGraph.allObjects, viewMatrix, projMatrix, vpW, vpH)
        if (id < 0) return null
        return gpuPicker.findObject(id, sceneGraph.allObjects)
    }

    /** 通过屏幕坐标进行射线拾取（CPU 备选），返回被选中的场景对象 */
    fun pick(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int): SceneObject? {
        val (origin, dir) = ArcballCamera.screenToWorldRay(screenX, screenY, viewportW, viewportH)
        return RayPicker.pick(origin, dir, sceneGraph.allObjects)?.sceneObject
    }


    /** 将当前场景（相机状态和对象变换）保存到项目文件 */
    fun saveProject(path: String) {
        ProjectFile.save(path, ArcballCamera, sceneGraph.allObjects)
    }

    /** 从项目文件恢复场景状态（相机位置/旋转和对象变换），尝试重新加载模型。 */
    fun loadProject(path: String) {
        val data = ProjectFile.load(path)
        for (objData in data.objects) {
            var existingObj = sceneGraph.allObjects.find {
                objData.id.isNotBlank() && it.persistentId == objData.id
            } ?: sceneGraph.allObjects.find {
                objData.path.isNotBlank() && it.sourcePath == File(objData.path).absolutePath
            }
            // Try to reload from saved path if object not already in scene
            if (existingObj == null && objData.path.isNotBlank()) {
                val modelPath = resolveProjectModelPath(objData.path, objData.name)
                if (modelPath != null) {
                    val loaded = loadModel(modelPath)
                    if (loaded != null) {
                        if (objData.id.isNotBlank()) loaded.persistentId = objData.id
                        existingObj = loaded
                    }
                }
            }
            if (existingObj != null) {
                existingObj.visible = objData.visible
                existingObj.transform.position.set(objData.posX, objData.posY, objData.posZ)
                existingObj.transform.rotation.set(objData.quatX, objData.quatY, objData.quatZ, objData.quatW)
                existingObj.transform.scale.set(objData.scaleX, objData.scaleY, objData.scaleZ)
                existingObj.transform.markDirty()
            }
        }
        val camData = data.camera
        ArcballCamera.setPose(
            camData.targetX, camData.targetY, camData.targetZ,
            camData.distance,
            camData.quatX, camData.quatY, camData.quatZ, camData.quatW,
        )
        EventBus.publish(StatusMessageEvent("项目已恢复: ${data.objects.size} 个对象"))
    }

    private fun resolveProjectModelPath(savedPath: String, objectName: String): String? {
        val savedFile = File(savedPath)
        if (savedFile.isFile) return savedFile.absolutePath
        if (savedFile.isDirectory) {
            val byName = savedFile.resolve(objectName)
            if (byName.isFile) return byName.absolutePath
            val stem = savedFile.listFiles()?.firstOrNull { file ->
                file.isFile &&
                        file.nameWithoutExtension == objectName &&
                        loaderRegistry.getLoader(file.extension) != null
            }
            if (stem != null) return stem.absolutePath
        }
        return null
    }

    internal fun addPointCloudResult(
        obj: SceneObject,
        positions: List<Vector3f>,
        normals: List<Vector3f>,
        suffix: String
    ) {
        val verts = positions.mapIndexed { i, p ->
            Vertex(
                position = p,
                normal = normals.getOrElse(i) { Vector3f(0f, 1f, 0f) })
        }
        val indices = verts.indices.toList()
        val mesh = Mesh(
            vertices = verts,
            indices = indices,
            renderMode = RenderMode.POINTS
        )
        val model = Model(name = "${obj.name}_$suffix", meshes = listOf(mesh))
        val newObj = SceneObject(model).also {
            it.sourceDir = obj.sourceDir
            it.prepareGPUData()
        }
        sceneGraph.add(newObj)
        CommandHistory.record(AddObjectCommand(sceneGraph, newObj))
        selectObject(newObj)
        // Auto-enable normals visualization when estinating normals
        if (suffix == "normals") Config.update { it.copy(showNormals = true) }
        EventBus.publish(ModelLoadedEvent(newObj))
    }

    internal fun addMeshResult(obj: SceneObject, mesh: Mesh, suffix: String) {
        val model = Model(name = "${obj.name}_$suffix", meshes = listOf(mesh))
        val newObj = SceneObject(model).also { it.sourceDir = obj.sourceDir; it.prepareGPUData() }
        sceneGraph.add(newObj)
        CommandHistory.record(AddObjectCommand(sceneGraph, newObj))
        selectObject(newObj)
        EventBus.publish(ModelLoadedEvent(newObj))
    }


    override fun dispose() {
        renderer.dispose(); gpuPicker.dispose(); gridHelper.dispose(); sceneGraph.dispose()
        com.bingbaihanji.fxgl3d.graphics.TextureCache.clear()
    }
}
