package com.bingbaihanji.fxgl3d.core

import com.bingbaihanji.fxgl3d.api.draw.Renderer
import com.bingbaihanji.fxgl3d.api.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.api.loader.ModelWriterRegistry
import com.bingbaihanji.fxgl3d.api.platform.UiDispatcher
import com.bingbaihanji.fxgl3d.api.structure.ImageData
import com.bingbaihanji.fxgl3d.api.structure.RenderFrame
import com.bingbaihanji.fxgl3d.api.structure.RenderStats
import com.bingbaihanji.fxgl3d.core.interaction.RayPicker
import com.bingbaihanji.fxgl3d.core.project.ProjectFile
import com.bingbaihanji.fxgl3d.method.cloud.PointCloudOctree
import com.bingbaihanji.fxgl3d.method.geometry.LODGenerator
import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.RenderMode
import com.bingbaihanji.fxgl3d.model.Vertex
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import org.joml.Vector3f
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

data class ModelLoadedEvent(val sceneObject: SceneObject)
data class ModelGpuReadyEvent(val sceneObject: SceneObject)
data class ModelRemovedEvent(val sceneObject: SceneObject)
data class SelectionChangedEvent(val sceneObject: SceneObject?, val partIndex: Int? = null)
data class LoadErrorEvent(val message: String, val path: String)
data class StatusMessageEvent(val text: String)

/** 请求 UI 侧打开法线可视化（Config 属性由 gui 适配层订阅同步）。 */
object ShowNormalsRequestedEvent

/**
 * 场景管理器：3D 场景的核心编排者。
 * 负责模型加载/卸载、选择管理、相机适配、动画绑定、项目存取。
 * 渲染后端经 [Renderer] 抽象注入；本类不直接接触 JavaFX/OpenGL。
 */
object SceneManager : Disposable {
    lateinit var loaderRegistry: LoaderRegistry
        private set
    lateinit var writerRegistry: ModelWriterRegistry
        private set
    lateinit var camera: ArcballCamera
        private set
    lateinit var renderer: Renderer
        private set
    lateinit var uiDispatcher: UiDispatcher
        private set
    lateinit var settings: SettingsStore
        private set

    val sceneGraph = SceneGraph
    val lighting = LightingState()
    val renderFrameBuilder = RenderFrameBuilder()
    val grid = GridState()
    var trackballRadius: Float = 1.0f
    val animationPlayer = AnimationPlayer
    private var modelCenter = Vector3f(0f, 0f, 0f)

    fun init(
        loaderRegistry: LoaderRegistry,
        writerRegistry: ModelWriterRegistry,
        camera: ArcballCamera,
        renderer: Renderer,
        uiDispatcher: UiDispatcher,
        settings: SettingsStore,
    ) {
        this.loaderRegistry = loaderRegistry
        this.writerRegistry = writerRegistry
        this.camera = camera
        this.renderer = renderer
        this.uiDispatcher = uiDispatcher
        this.settings = settings
        ModelImporter.init(loaderRegistry, camera)
        importer = ModelImporter
        MeasureManager.init(camera, SceneGraph)
        AnimationPlayer.init(renderer)
        TaskRunner.init(uiDispatcher)
    }

    private val selectedObjectRef = AtomicReference<SceneObject?>(null)
    val selectedObject: SceneObject?
        get() = selectedObjectRef.get()

    private val selectedPartRef = AtomicReference<Int?>(null)
    val selectedPartIndex: Int?
        get() = selectedPartRef.get()

    @Volatile
    private var pendingPickSelectPart = true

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

    /** 初始化渲染后端（GL 线程调用）。 */
    fun initGL() {
        renderer.init()
    }

    fun loadModel(path: String): SceneObject? {
        return try {
            val result = importer.import(path) ?: return null
            val obj = result.sceneObject
            val sourceFile = File(path)
            obj.sourceDir = sourceFile.parentFile?.absolutePath
            obj.sourcePath = sourceFile.absolutePath
            sceneGraph.add(obj)

            modelCenter.set(result.modelCenter)
            trackballRadius = result.trackballRadius

            // Store per-object data for multi-model support
            obj.modelCenter.set(result.modelCenter)
            obj.boundingRadius = result.trackballRadius

            // Rebuild grid: cover ~3x model extent, 40 lines per half-axis
            val halfExtent = result.modelSize * 1.5f
            grid.rebuild(40, halfExtent / 40f)

            // Bind animations from loader result; leave existing animation untouched for non-animated formats
            obj.animations = result.animations
            if (result.animations.isNotEmpty()) {
                animationPlayer.unbindAll()
                animationPlayer.stop()
                animationPlayer.bindObject(obj)
                animationPlayer.currentClip = result.animations.first()
                result.skinningData?.let {
                    obj.skinningData = it
                    animationPlayer.boneToNodeName = result.boneToNode
                }
                animationPlayer.play()
            }

            EventBus.publish(ModelLoadedEvent(obj))
            EventBus.publish(StatusMessageEvent("模型已载入，正在上传 GPU: ${obj.name}"))
            CommandHistory.record(AddObjectCommand(sceneGraph, obj))
            obj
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
            obj.dispose(renderer)
        }
        pendingDisposals.clear()

        for (obj in sceneGraph.allObjects) {
            if (obj.needsGpuUpload) {
                obj.upload(renderer)
                scheduleLodGeneration(obj)
                EventBus.publish(ModelGpuReadyEvent(obj))
                EventBus.publish(StatusMessageEvent("模型已显示: ${obj.name}"))
            }
        }
    }

    /** 每帧 tick：动画、惯性、自动旋转、待上传对象与 GL 任务（渲染器 render 时排空）。 */
    fun tick(deltaTime: Float) {
        animationPlayer.update(deltaTime)
        camera.updateInertia()
        if (settings.autoRotate) {
            camera.rotateAroundTargetY(-settings.autoRotateSpeed)
        }
        processPendingUploads()
    }

    /** 构建并提交一帧渲染（GL 线程调用）。 */
    fun renderFrame(width: Int, height: Int) {
        val selected = selectedObject
        val frame: RenderFrame = renderFrameBuilder.build(
            width, height, camera, sceneGraph, selected, selectedPartIndex,
            settings.current(), lighting, measureManager, grid, suppressOutline,
        )
        // 无选中对象时沿用最近模型的 trackball 中心/半径（保持旧行为）
        if (selected == null) {
            frame.overlay.trackballCenter.set(modelCenter)
            frame.overlay.trackballRadius = trackballRadius
        }
        renderer.render(frame)
    }

    fun getRenderStats(): RenderStats = renderer.getStats()

    /** 读取当前帧缓冲原始像素（必须在 GL 线程调用）；编码保存由界面层负责。 */
    fun captureScreenshot(): ImageData? {
        val image = renderer.readPixels()
        return if (image.width <= 0 || image.height <= 0) null else image
    }

    /** 已注册加载器支持的扩展名（含前导点，如 ".obj"）。 */
    fun supportedExtensions(): List<String> = loaderRegistry.getSupportedExtensions()

    /** 用注入的写出器注册表导出选中对象（按路径扩展名选择格式）。 */
    fun exportModel(obj: SceneObject, path: String): Boolean = try {
        writerRegistry.write(obj.model, obj.transform, path)
        true
    } catch (e: Exception) {
        EventBus.publish(StatusMessageEvent("导出失败: ${e.message}"))
        false
    }

    fun loadEnvironmentMap(path: String) {
        renderer.loadEnvironmentMap(path)
    }

    fun reloadShaders() {
        renderer.getGpuTasks().enqueue { renderer.reloadShaders() }
    }

    fun updateAnimation(deltaTime: Float) {
        animationPlayer.update(deltaTime)
    }

    /** 已调度 LOD 生成的对象（避免重复提交后台任务） */
    private val lodScheduled =
        java.util.Collections.newSetFromMap(ConcurrentHashMap<SceneObject, Boolean>())

    /** 进行中的 LOD 后台任务句柄（用于定点取消） */
    private val lodTasks = ConcurrentHashMap<SceneObject, TaskRunner.TaskHandle>()

    /**
     * 后台线程为大网格/大点云生成 LOD 数据，完成后经渲染器 GPU 任务队列在 GL 线程挂到 MeshEntry。
     * 三角形网格（≥5000 面）用 QEM 简化生成 50%/25% 两级；
     * 点云（≥10 万点）用八叉树代表点抽样生成 1/4、1/16 两级索引 LOD（共享主 VBO）。
     * 走 TaskRunner 后台槽：可取消、可报进度，但不阻塞用户任务。
     */
    fun scheduleLodGeneration(obj: SceneObject) {
        if (!settings.current().pipeline.lodEnabled) return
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
                    renderer.getGpuTasks().enqueue { obj.attachLodBuffers(renderer, data) }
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

    /** 选中或取消选中场景对象（整个实体），触发选中变更事件 */
    fun selectObject(obj: SceneObject?) {
        val previous = selectedObjectRef.getAndSet(obj)
        val previousPart = selectedPartRef.getAndSet(null)
        if (previous === obj && previousPart == null) return
        EventBus.publish(SelectionChangedEvent(obj, null))
    }

    /** 选中场景对象中的某个部件；部件下标非法时退化为选中实体 */
    fun selectPart(obj: SceneObject, partIndex: Int) {
        if (partIndex !in obj.model.parts.indices) {
            selectObject(obj)
            return
        }
        val previous = selectedObjectRef.getAndSet(obj)
        val previousPart = selectedPartRef.getAndSet(partIndex)
        if (previous === obj && previousPart == partIndex) return
        EventBus.publish(SelectionChangedEvent(obj, partIndex))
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
        // 恢复默认网格尺寸并递增版本，渲染器据此重建 VAO
        grid.rebuild(200, 1.0f)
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

    /** 请求 GPU 拾取（可从 UI 线程调用，结果在下一帧处理）；selectPart=false 时拾取整个实体。 */
    fun requestPick(
        screenX: Float,
        screenY: Float,
        viewportW: Int,
        viewportH: Int,
        selectPart: Boolean = true,
    ) {
        pendingPickSelectPart = selectPart
        renderer.requestPick(screenX.toInt(), screenY.toInt())
    }

    /** 执行待处理的 GPU 拾取请求（必须在 GL 线程调用）。 */
    fun processPendingPick() {
        val id = renderer.pollPickId()
        if (id < 0) return
        val selectPart = pendingPickSelectPart
        val target = sceneGraph.resolvePick(id) ?: return
        if (uiDispatcher.isUiThread()) {
            applyPick(target, selectPart)
        } else {
            uiDispatcher.post { applyPick(target, selectPart) }
        }
    }

    private fun applyPick(target: PickTarget, selectPart: Boolean) {
        val obj = target.sceneObject
        val partIndex = if (selectPart) target.partIndex else null
        val same = obj === selectedObject && partIndex == selectedPartIndex
        if (same) {
            selectObject(null)
        } else if (partIndex != null) {
            selectPart(obj, partIndex)
        } else {
            selectObject(obj)
        }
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
        camera.setPose(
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
        // Auto-enable normals visualization when estimating normals
        if (suffix == "normals") {
            settings.update { it.withDebug(it.debug.toBuilder().showNormals(true).build()) }
            EventBus.publish(ShowNormalsRequestedEvent)
        }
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
        synchronized(this) {
            pendingDisposals.forEach { it.dispose(renderer) }
            pendingDisposals.clear()
        }
        sceneGraph.allObjects.forEach { it.dispose(renderer) }
        sceneGraph.dispose()
        renderer.dispose()
    }
}
