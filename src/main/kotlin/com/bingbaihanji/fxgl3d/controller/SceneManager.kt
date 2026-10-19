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

    @Volatile
    private var currentTask: Future<*>? = null
    private val taskVersion = AtomicLong(0)
    private val processingExecutor: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "FXGL3D-Processing").apply { isDaemon = true }
    }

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

    /**
     * 后台线程为大网格/大点云生成 LOD 数据，完成后经 GlTaskQueue 在 GL 线程挂到 MeshEntry。
     * 三角形网格（≥5000 面）用 QEM 简化生成 50%/25% 两级；
     * 点云（≥10 万点）用八叉树代表点抽样生成 1/4、1/16 两级索引 LOD（共享主 VBO）。
     */
    fun scheduleLodGeneration(obj: SceneObject) {
        if (!Config.render.lodEnabled) return
        if (!lodScheduled.add(obj)) return
        processingExecutor.submit {
            try {
                val data = mutableMapOf<Int, MutableList<SceneObject.LodLevelData>>()
                for ((meshIndex, mesh) in obj.model.meshes.withIndex()) {
                    when (mesh.renderMode) {
                        RenderMode.TRIANGLES -> {
                            if (mesh.indices.size / 3 < 5000) continue
                            val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f))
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
                    GlTaskQueue.submit(Runnable { obj.attachLodBuffers(data) })
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    /** 从场景中移除指定模型并触发移除事件。
     * GPU 资源延迟到渲染线程销毁（通过 pendingDisposals）。 */
    fun removeModel(obj: SceneObject) {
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

    // ---- Point cloud processing (Phase 2) ----

    fun processSelectedCloudNormals() {
        val obj = selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        if (positions.isEmpty()) return
        runProcessing("估算法线中...") {
            val result = PointCloudNormals.estimateNormals(positions)
            runOnFx { addPointCloudResult(obj, positions, result, "normals") }
        }
    }

    fun processSelectedCloudSmoothNormals() {
        val obj = selectedObject ?: return
        val (positions, norms) = extractPointCloud(obj)
        if (positions.isEmpty()) return
        runProcessing("平滑法线中...") {
            val result = PointCloudNormals.smoothNormals(positions, norms)
            runOnFx { addPointCloudResult(obj, positions, result, "smoothed_normals") }
        }
    }

    fun processSelectedCloudClean() {
        val obj = selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        if (positions.isEmpty()) return
        runProcessing("清理点云中...") {
            val deduped = CloudCleaning.removeDuplicates(positions)
            val cleaned = CloudCleaning.removeOutliers(deduped)
            val defaultNorms = cleaned.map { Vector3f(0f, 1f, 0f) }
            runOnFx { addPointCloudResult(obj, cleaned, defaultNorms, "cleaned") }
        }
    }

    fun processSelectedCloudSample() {
        val obj = selectedObject ?: return
        val (positions, norms) = extractPointCloud(obj)
        if (positions.isEmpty()) return
        runProcessing("采样点云中...") {
            val sampled = CloudSampling.voxelGridSample(positions, 0.05f)
            val sampledNorms = norms.take(sampled.size)
            runOnFx { addPointCloudResult(obj, sampled, sampledNorms, "sampled") }
        }
    }

    fun reconstructSurface() {
        val obj = selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        if (positions.size < 3) return

        val sourceNormals = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.normal) } }
        val sourceDir = obj.sourceDir
        val baseName = obj.name
        val graph = sceneGraph

        runProcessing("Ball-Pivoting") {
            val normals =
                if (hasValidNormals(sourceNormals)) sourceNormals else PointCloudNormals.estimateNormals(positions)
            ensureActive()
            val ballRadius = suggestBallRadius(positions)
            publishStatus("BPA: ${positions.size} pts, r=%.4f".format(ballRadius))
            val mesh = BallPivoting.reconstruct(positions, normals, ballRadius)
            ensureActive()
            val triCount = mesh.indices.size / 3
            if (triCount == 0) {
                publishStatus("BPA: 0 triangles - try [Estimate Normals] first")
                return@runProcessing
            }
            val vertices = mesh.vertices.mapIndexed { i, p ->
                Vertex(position = p, normal = mesh.normals.getOrElse(i) { Vector3f(0f, 1f, 0f) })
            }
            runOnFx {
                addMeshResult(obj, Mesh(vertices = vertices, indices = mesh.indices), "reconstructed")
                publishStatus("BPA: $triCount triangles")
            }
        }
    }

    fun reconstructSurfacePoisson() {
        val obj = selectedObject ?: return
        val (positions, sourceNormals) = extractPointCloud(obj)
        if (positions.size < 10) {
            publishStatus("Poisson: need ≥10 points")
            return
        }
        val sourceDir = obj.sourceDir
        val baseName = obj.name
        val graph = sceneGraph

        runProcessing("Poisson 重建准备中...") {
            try {
                publishStatus("Poisson: ${positions.size} pts, 估算法线中...")
                val normals = if (hasValidNormals(sourceNormals)) sourceNormals
                else PointCloudNormals.estimateNormals(positions)
                ensureActive()
                val depth = PoissonReconstruction.suggestDepth(positions)
                publishStatus("Poisson: octree depth=$depth, 求解中...")
                val (verts, indices) = PoissonReconstruction.reconstruct(positions, normals, depth)
                ensureActive()
                val triCount = indices.size / 3
                if (triCount == 0) {
                    publishStatus("Poisson: 0 triangles — try estimating normals first")
                    return@runProcessing
                }
                runOnFx {
                    val idxList = indices.toList()
                    val vertexList = (0 until verts.size / 3).map { i ->
                        Vertex(position = Vector3f(verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2]))
                    }
                    val allPos = vertexList.map { it.position }
                    val recalcNorms = MeshSmoothing.recomputeNormals(allPos, idxList)
                    val finalVerts =
                        vertexList.mapIndexed { i, v -> Vertex(position = v.position, normal = recalcNorms[i]) }
                    val finalMesh = Mesh(vertices = finalVerts, indices = idxList)
                    val model = Model(name = "${baseName}_poisson", meshes = listOf(finalMesh))
                    val newObj = SceneObject(model).also { it.sourceDir = sourceDir; it.prepareGPUData() }
                    graph.add(newObj)
                    CommandHistory.record(AddObjectCommand(graph, newObj))
                    selectObject(newObj)
                    EventBus.publish(ModelLoadedEvent(newObj))
                    publishStatus("Poisson: $triCount triangles (depth=$depth)")
                }
            } catch (e: Exception) {
                publishStatus("Poisson failed: ${e.message}")
            }
        }
    }

    fun simplifySelectedMesh(targetRatio: Float = 0.5f) {
        val obj = selectedObject ?: return
        if (obj.model.meshes.any { it.renderMode == RenderMode.POINTS }) {
            publishStatus("简化仅支持三角网格")
            return
        }
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        if (indices.size < 6) return
        val srcTriCount = indices.size / 3
        runProcessing("QEM 简化中...") {
            try {
                val vertArr = FloatArray(positions.size * 3) { i ->
                    positions[i / 3].let {
                        when (i % 3) {
                            0 -> it.x; 1 -> it.y; else -> it.z
                        }
                    }
                }
                val (newVerts, newIdx) = MeshSimplification.simplify(vertArr, indices.toIntArray(), targetRatio)
                ensureActive()
                val triCount = newIdx.size / 3
                if (triCount < 1) {
                    publishStatus("QEM: 0 triangles"); return@runProcessing
                }
                runOnFx {
                    val vertList = (0 until newVerts.size / 3).map { i ->
                        Vertex(position = Vector3f(newVerts[i * 3], newVerts[i * 3 + 1], newVerts[i * 3 + 2]))
                    }
                    val recalcNorms = MeshSmoothing.recomputeNormals(
                        vertList.map { it.position }, newIdx.toList()
                    )
                    val finalVerts =
                        vertList.mapIndexed { i, v -> Vertex(position = v.position, normal = recalcNorms[i]) }
                    val mesh = Mesh(vertices = finalVerts, indices = newIdx.toList())
                    addMeshResult(obj, mesh, "simplified_%.0f".format(targetRatio * 100))
                    publishStatus("QEM: $srcTriCount → $triCount triangles (${"%.0f".format(targetRatio * 100)}%)")
                }
            } catch (e: Exception) {
                publishStatus("QEM failed: ${e.message}")
            }
        }
    }

    fun splitSelectedByComponents() {
        val obj = selectedObject ?: return
        if (obj.model.meshes.any { it.renderMode == RenderMode.POINTS }) {
            publishStatus("连通分量仅支持三角网格")
            return
        }
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        if (indices.size < 3) return
        val srcDir = obj.sourceDir;
        val baseName = obj.name;
        val graph = sceneGraph
        runProcessing("分离连通分量中...") {
            try {
                val vertArr = FloatArray(positions.size * 3) { i ->
                    positions[i / 3].let {
                        when (i % 3) {
                            0 -> it.x; 1 -> it.y; else -> it.z
                        }
                    }
                }
                val components = ConnectedComponents.splitByComponents(vertArr, indices.toIntArray())
                ensureActive()
                if (components.size <= 1) {
                    publishStatus("连通分量: 1 component (already connected)"); return@runProcessing
                }
                runOnFx {
                    val created = mutableListOf<SceneObject>()
                    for (ci in components.indices) {
                        val (cVerts, cIdx) = components[ci]
                        val vList = (0 until cVerts.size / 3).map { i ->
                            Vertex(position = Vector3f(cVerts[i * 3], cVerts[i * 3 + 1], cVerts[i * 3 + 2]))
                        }
                        val norms = MeshSmoothing.recomputeNormals(
                            vList.map { it.position }, cIdx.toList()
                        )
                        val fVerts = vList.mapIndexed { i, v -> Vertex(position = v.position, normal = norms[i]) }
                        val mesh = Mesh(vertices = fVerts, indices = cIdx.toList())
                        val model = Model(name = "${baseName}_comp$ci", meshes = listOf(mesh))
                        val newObj = SceneObject(model).also { it.sourceDir = srcDir; it.prepareGPUData() }
                        graph.add(newObj)
                        created.add(newObj)
                        if (ci == 0) selectObject(newObj)
                        EventBus.publish(ModelLoadedEvent(newObj))
                    }
                    CommandHistory.record(AddObjectsCommand(graph, created, "分离连通分量 (${created.size} 个)"))
                    publishStatus("连通分量: ${components.size} components")
                }
            } catch (e: Exception) {
                publishStatus("连通分量失败: ${e.message}")
            }
        }
    }

    fun clusterSelectedCloud(eps: Float = 0.05f, minPts: Int = 10) {
        val obj = selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        if (positions.isEmpty()) return
        val srcDir = obj.sourceDir;
        val baseName = obj.name;
        val graph = sceneGraph
        val pointsList = positions.toList()
        runProcessing("DBSCAN 聚类中...") {
            try {
                val (clusters, noise) = CloudClustering.dbscan(pointsList, eps, minPts)
                ensureActive()
                runOnFx {
                    val created = mutableListOf<SceneObject>()
                    // Noise cluster
                    if (noise.isNotEmpty()) {
                        val noiseVerts = noise.map { i ->
                            Vertex(position = Vector3f(pointsList[i]), color = floatArrayOf(1f, 0f, 0f, 1f))
                        }
                        val noiseMesh = Mesh(
                            vertices = noiseVerts,
                            indices = noiseVerts.indices.toList(),
                            renderMode = RenderMode.POINTS
                        )
                        val noiseModel = Model(name = "${baseName}_noise", meshes = listOf(noiseMesh))
                        val noiseObj = SceneObject(noiseModel).also { it.sourceDir = srcDir; it.prepareGPUData() }
                        graph.add(noiseObj)
                        created.add(noiseObj)
                        EventBus.publish(ModelLoadedEvent(noiseObj))
                    }
                    for ((ci, cluster) in clusters.withIndex()) {
                        val cVerts = cluster.map { i ->
                            Vertex(position = Vector3f(pointsList[i]))
                        }
                        val cMesh =
                            Mesh(vertices = cVerts, indices = cVerts.indices.toList(), renderMode = RenderMode.POINTS)
                        val cModel = Model(name = "${baseName}_cluster$ci", meshes = listOf(cMesh))
                        val cObj = SceneObject(cModel).also { it.sourceDir = srcDir; it.prepareGPUData() }
                        graph.add(cObj)
                        created.add(cObj)
                        if (ci == 0) selectObject(cObj)
                        EventBus.publish(ModelLoadedEvent(cObj))
                    }
                    CommandHistory.record(AddObjectsCommand(graph, created, "DBSCAN 聚类 (${clusters.size} 类)"))
                    val noiseText = if (noise.isNotEmpty()) " + ${noise.size} noise" else ""
                    publishStatus("DBSCAN: ${clusters.size} clusters$noiseText (eps=$eps)")
                }
            } catch (e: Exception) {
                publishStatus("DBSCAN failed: ${e.message}")
            }
        }
    }

    private fun extractPointCloud(obj: SceneObject): Pair<List<Vector3f>, List<Vector3f>> {
        val positions = mutableListOf<Vector3f>()
        val normals = mutableListOf<Vector3f>()
        for (mesh in obj.model.meshes) {
            for (v in mesh.vertices) {
                positions.add(Vector3f(v.position))
                normals.add(Vector3f(v.normal))
            }
        }
        return positions to normals
    }

    private fun addPointCloudResult(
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

    // ---- Phase 3-5: Mesh processing + analysis ----

    fun processSelectedMeshSmooth(method: String) {
        val obj = selectedObject ?: return
        // Skip point clouds
        if (obj.model.meshes.any { it.renderMode == RenderMode.POINTS }) {
            publishStatus("平滑仅支持三角网格，跳过点云")
            return
        }
        val allVerts = mutableListOf<Vector3f>()
        val allIndices = mutableListOf<Int>()
        var vOffset = 0
        for (mesh in obj.model.meshes) {
            mesh.vertices.forEach { allVerts.add(Vector3f(it.position)) }
            mesh.indices.forEach { allIndices.add(it + vOffset) }
            vOffset += mesh.vertices.size
        }
        runProcessing("${method} 平滑中...") {
            val result = when (method) {
                "laplacian" -> MeshSmoothing.laplacianSmooth(allVerts, allIndices)
                "taubin" -> MeshSmoothing.taubinSmooth(allVerts, allIndices)
                else -> return@runProcessing
            }
            val newMesh = buildMeshFromPositions(result, allIndices, obj)
            runOnFx { addMeshResult(obj, newMesh, "${method}_smoothed") }
        }
    }

    fun processSelectedMeshRecalcNormals() {
        val obj = selectedObject ?: return
        val allVerts = mutableListOf<Vector3f>()
        val allIndices = mutableListOf<Int>()
        var vOffset = 0
        for (mesh in obj.model.meshes) {
            mesh.vertices.forEach { allVerts.add(Vector3f(it.position)) }
            mesh.indices.forEach { allIndices.add(it + vOffset) }
            vOffset += mesh.vertices.size
        }
        runProcessing("重新计算法线中...") {
            val norms = MeshSmoothing.recomputeNormals(allVerts, allIndices)
            val verts =
                allVerts.mapIndexed { i, p -> Vertex(position = p, normal = norms[i]) }
            val mesh = Mesh(vertices = verts, indices = allIndices)
            runOnFx { addMeshResult(obj, mesh, "recalc_normals") }
        }
    }

    fun processSelectedMeshCurvature() {
        val obj = selectedObject ?: return
        val allVerts = mutableListOf<Vector3f>()
        val allIndices = mutableListOf<Int>()
        var vOffset = 0
        for (mesh in obj.model.meshes) {
            mesh.vertices.forEach { allVerts.add(Vector3f(it.position)) }
            mesh.indices.forEach { allIndices.add(it + vOffset) }
            vOffset += mesh.vertices.size
        }
        runProcessing("计算曲率中...") {
            val curvatures = CurvatureEstimation.computeCurvature(allVerts, allIndices)
            val verts = allVerts.mapIndexed { i, p ->
                val h = curvatures.getOrElse(i) {
                    CurvatureEstimation.VertexCurvature(0f, 0f, 0f, 0f, 0f, 0f)
                }.meanCurvature
                val r = (h * 10f + 0.5f).coerceIn(0f, 1f)
                val b = (0.5f - h * 10f).coerceIn(0f, 1f)
                Vertex(position = p, color = floatArrayOf(r, 0f, b, 1f))
            }
            val mesh = Mesh(vertices = verts, indices = allIndices)
            runOnFx { addMeshResult(obj, mesh, "curvature") }
        }
    }

    fun processSelectedMeshGeomMeasures() {
        val obj = selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        runProcessing("几何测量中...") {
            val area = GeometricMeasures.surfaceArea(positions, indices)
            val vol = GeometricMeasures.volume(positions, indices)
            val diag = GeometricMeasures.bboxDiagonal(positions)
            publishStatus("几何: 面积=%.2f 体积=%.2f 对角线=%.2f".format(area, vol, diag))
        }
    }

    fun processSelectedMeshTopoMeasures() {
        val obj = selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        runProcessing("拓扑测量中...") {
            val topo = TopologicalMeasures.analyze(positions, indices)
            publishStatus("拓扑: V=${topo.vertices} F=${topo.faces} 亏格=${topo.genus} 水密=${topo.isWatertight}")
        }
    }

    fun processSelectedPCA() {
        val obj = selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        runProcessing("PCA 分析中...") {
            val axes = PrincipalAxes.compute(positions)
            publishStatus("PCA: 主轴λ1=%.2f λ2=%.2f".format(axes.moment1, axes.moment2))
        }
    }

    fun processSelectedHausdorff() {
        val obj = selectedObject ?: return
        val others = sceneGraph.allObjects.filter { it != obj && it.visible }
        if (others.isEmpty()) {
            publishStatus("Hausdorff: 需要至少两个物体")
            return
        }
        val srcPts = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val target = others.first()
        val tgtPts = target.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        runProcessing("Hausdorff 距离计算中...") {
            val (maxD, meanD, rmsD) = HausdorffDistance.compute(srcPts, tgtPts)
            publishStatus(
                "Hausdorff(${obj.name}→${target.name}): max=%.4f mean=%.4f rms=%.4f".format(
                    maxD,
                    meanD,
                    rmsD
                )
            )
        }
    }

    /**
     * 模型对比/偏差分析：计算选中对象每个顶点到目标对象的最近距离（世界空间），
     * 生成按偏差着色的热力图模型（蓝=小偏差 → 红=大偏差），叠加到场景中。
     */
    fun compareSelectedWithTarget() {
        val obj = selectedObject ?: return
        val others = sceneGraph.allObjects.filter { it != obj && it.visible }
        if (others.isEmpty()) {
            publishStatus("偏差对比: 需要至少两个物体")
            return
        }
        val target = others.first()
        val srcMat = obj.transform.getMatrix()
        val tgtMat = target.transform.getMatrix()
        runProcessing("偏差热力图计算中...") {
            // 世界空间目标点云 + KdTree
            val tgtPts = target.model.meshes.flatMap { m ->
                m.vertices.map { tgtMat.transformPosition(Vector3f(it.position)) }
            }
            if (tgtPts.isEmpty()) {
                publishStatus("偏差对比: 目标对象无顶点")
                return@runProcessing
            }
            val kd = KdTree(tgtPts)

            // 逐网格计算每个源顶点的最近距离，保持原网格结构
            val srcMeshes = obj.model.meshes.filter { it.vertices.isNotEmpty() }
            val distPerMesh = srcMeshes.map { m ->
                FloatArray(m.vertices.size) { i ->
                    val wp = srcMat.transformPosition(Vector3f(m.vertices[i].position))
                    kotlin.math.sqrt(kd.nearest(wp)?.second ?: 0f)
                }
            }
            ensureActive()

            // 统计 + P95 归一化（抗离群值）
            val allDist = distPerMesh.flatMap { it.asIterable() }
            if (allDist.isEmpty()) return@runProcessing
            val sorted = allDist.sorted()
            val p95 = sorted[(sorted.size * 0.95).toInt().coerceIn(0, sorted.size - 1)]
            val maxD = sorted.last()
            val meanD = allDist.average()
            val rmsD = kotlin.math.sqrt(allDist.map { it * it }.average())
            val norm = if (p95 > 1e-12f) p95 else 1f

            runOnFx {
                // 蓝→青→绿→黄→红 分段渐变
                fun heatColor(t: Float): FloatArray {
                    val x = t.coerceIn(0f, 1f) * 4f
                    val seg = x.toInt().coerceIn(0, 3)
                    val f = x - seg
                    return when (seg) {
                        0 -> floatArrayOf(0f, f, 1f, 1f)          // 蓝→青
                        1 -> floatArrayOf(0f, 1f, 1f - f, 1f)     // 青→绿
                        2 -> floatArrayOf(f, 1f, 0f, 1f)          // 绿→黄
                        else -> floatArrayOf(1f, 1f - f, 0f, 1f)  // 黄→红
                    }
                }

                val newMeshes = srcMeshes.mapIndexed { mi, m ->
                    val verts = m.vertices.mapIndexed { i, v ->
                        val wp = srcMat.transformPosition(Vector3f(v.position))
                        v.copy(
                            position = wp,
                            normal = srcMat.transformDirection(Vector3f(v.normal)).normalize(),
                            color = heatColor(distPerMesh[mi][i] / norm),
                        )
                    }
                    Mesh(vertices = verts, indices = m.indices, renderMode = m.renderMode)
                }
                val model = Model(name = "${obj.name}_deviation", meshes = newMeshes)
                val newObj = SceneObject(model).also {
                    it.sourceDir = obj.sourceDir
                    // 顶点已烘焙为世界坐标，包围盒即世界包围盒；据此回填中心/半径，
                    // 否则 trackball / 重置视角 / LOD 会按默认 (0,0,0)+1.0 错误处理
                    val (mn, mx) = model.boundingBox
                    it.modelCenter = Vector3f(mn).add(mx).mul(0.5f)
                    it.boundingRadius = mn.distance(mx) * 0.5f
                    it.prepareGPUData()
                }
                sceneGraph.add(newObj)
                CommandHistory.record(AddObjectCommand(sceneGraph, newObj))
                selectObject(newObj)
                EventBus.publish(ModelLoadedEvent(newObj))
                publishStatus(
                    "偏差(${obj.name}→${target.name}): max=%.4f mean=%.4f rms=%.4f p95=%.4f".format(
                        maxD, meanD, rmsD, p95
                    )
                )
            }
        }
    }

    private fun buildMeshFromPositions(
        positions: List<Vector3f>,
        indices: List<Int>,
        obj: SceneObject
    ): Mesh {
        val norms = MeshSmoothing.recomputeNormals(positions, indices)
        val verts =
            positions.mapIndexed { i, p -> Vertex(position = p, normal = norms[i]) }
        return Mesh(vertices = verts, indices = indices)
    }

    private fun collectWorldIndices(obj: SceneObject): List<Int> {
        val indices = mutableListOf<Int>()
        var vOffset = 0
        for (mesh in obj.model.meshes) {
            mesh.indices.forEach { indices.add(it + vOffset) }
            vOffset += mesh.vertices.size
        }
        return indices
    }

    fun deformSelectedMesh() {
        val obj = selectedObject ?: return
        if (obj.model.meshes.any { it.renderMode == RenderMode.POINTS }) {
            publishStatus("变形仅支持三角网格"); return
        }
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        if (indices.size < 12 || positions.size < 8) {
            publishStatus("需要 ≥8 个顶点的三角网格"); return
        }

        // Auto-select handles: 4 extreme points of bbox (topmost, etc.)
        val topIdx = positions.indices.maxByOrNull { positions[it].y } ?: return
        val btmIdx = positions.indices.minByOrNull { positions[it].y } ?: return
        val lftIdx = positions.indices.minByOrNull { positions[it].x } ?: return
        val rgtIdx = positions.indices.maxByOrNull { positions[it].x } ?: return
        val handles = intArrayOf(topIdx, btmIdx, lftIdx, rgtIdx).distinct().toIntArray()

        // Target: move top handle up, bottom handle down
        val targets = Array(handles.size) { i ->
            val p = positions[handles[i]]
            when (handles[i]) {
                topIdx -> Vector3f(p.x, p.y + 0.5f, p.z)
                btmIdx -> Vector3f(p.x, p.y - 0.5f, p.z)
                lftIdx -> Vector3f(p.x - 0.3f, p.y, p.z)
                rgtIdx -> Vector3f(p.x + 0.3f, p.y, p.z)
                else -> Vector3f(p)
            }
        }

        runProcessing("Laplacian 变形") {
            val vertArr = FloatArray(positions.size * 3) { i ->
                positions[i / 3].let {
                    when (i % 3) {
                        0 -> it.x; 1 -> it.y; else -> it.z
                    }
                }
            }
            val result = LaplacianDeformation.deform(vertArr, indices.toIntArray(), handles, targets)
            ensureActive()
            runOnFx {
                val vList = (0 until result.size / 3).map { i ->
                    Vertex(position = Vector3f(result[i * 3], result[i * 3 + 1], result[i * 3 + 2]))
                }
                val norms = MeshSmoothing.recomputeNormals(vList.map { it.position }, indices)
                val fVerts = vList.mapIndexed { i, v -> Vertex(position = v.position, normal = norms[i]) }
                addMeshResult(obj, Mesh(vertices = fVerts, indices = indices), "deformed")
                publishStatus("Laplacian: ${handles.size} handles deformed")
            }
        }
    }

    fun cancelCurrentProcessing() {
        taskVersion.incrementAndGet()
        if (currentTask?.cancel(true) == true) publishStatus("已取消当前处理")
    }

    private fun runProcessing(status: String, work: ProcessingContext.() -> Unit) {
        publishStatus(status)
        val token = taskVersion.incrementAndGet()
        currentTask?.cancel(true)
        currentTask = processingExecutor.submit {
            val ctx = ProcessingContext(token)
            try {
                ctx.work()
            } catch (_: InterruptedException) {
                publishStatus("处理已取消")
            } catch (e: Exception) {
                publishStatus("处理失败: ${e.message}")
            } finally {
                if (token == taskVersion.get()) currentTask = null
            }
        }
    }

    private class ProcessingContext(private val token: Long) {
        fun isActive(): Boolean = token == taskVersion.get() && !Thread.currentThread().isInterrupted

        fun ensureActive() {
            if (!isActive()) throw InterruptedException()
        }

        fun runOnFx(action: () -> Unit) {
            Platform.runLater {
                if (isActive()) action()
            }
        }
    }

    // ---- Registration (Batch 2) ----

    private fun findTargetObject(): SceneObject? {
        val sel = selectedObject ?: return null
        return sceneGraph.allObjects.filter { it !== sel && it.visible }.firstOrNull()
    }

    fun registerSelectedICPPlane() {
        val srcObj = selectedObject ?: return
        val tgtObj = findTargetObject() ?: run { publishStatus("ICP: need a second model as target"); return }
        val srcPositions = srcObj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val tgtPositions = tgtObj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        // Estimate target normals
        val tgtNormals = PointCloudNormals.estimateNormals(tgtPositions)
        if (srcPositions.size < 10 || tgtPositions.size < 10) {
            publishStatus("ICP: need ≥10 points each"); return
        }
        runProcessing("Point-to-Plane ICP...") {
            val result = IcpPlane.align(srcPositions, tgtPositions, tgtNormals)
            ensureActive()
            runOnFx {
                applyTransform(srcObj.transform, result.transform)
                publishStatus("ICP-P2Plane: RMSE=%.4f in %d iter".format(result.rmse, result.iterations))
            }
        }
    }

    fun registerFastGlobal() {
        val srcObj = selectedObject ?: return
        val tgtObj = findTargetObject() ?: run { publishStatus("FGR: need a second model as target"); return }
        val srcPositions = srcObj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val tgtPositions = tgtObj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        if (srcPositions.size < 10 || tgtPositions.size < 10) {
            publishStatus("FGR: need ≥10 points each"); return
        }
        runProcessing("Fast Global Registration...") {
            val srcNormals = PointCloudNormals.estimateNormals(srcPositions)
            val tgtNormals = PointCloudNormals.estimateNormals(tgtPositions)
            // Compute voxel size from bounding box
            val bboxSize = maxOf(
                srcPositions.maxOf { it.x } - srcPositions.minOf { it.x },
                srcPositions.maxOf { it.y } - srcPositions.minOf { it.y },
                srcPositions.maxOf { it.z } - srcPositions.minOf { it.z },
            )
            val voxelSize = bboxSize * 0.05f
            val result = FastGlobalRegistration.register(srcPositions, tgtPositions, srcNormals, tgtNormals, voxelSize)
            // Refine: apply FGR transform first, then ICP from FGR-aligned positions
            publishStatus("FGR: refining with ICP...")
            val fgrTransformed = srcPositions.map { result.transform.transformPosition(Vector3f(it)) }
            val refined = IcpPlane.align(fgrTransformed, tgtPositions, tgtNormals, kernel = null, maxIter = 30)
            ensureActive()
            runOnFx {
                applyTransform(srcObj.transform, refined.transform.mul(result.transform))
                publishStatus("FGR+ICP: ${result.correspondences} pairs, RMSE=%.4f".format(refined.rmse))
            }
        }
    }

    fun optimizePoseGraph() {
        val allObjs = sceneGraph.allObjects.filter { it.visible }
        if (allObjs.size < 2) {
            publishStatus("PoseGraph: need ≥2 models"); return
        }
        runProcessing("位姿图优化...") {
            val graph = PoseGraph()
            for ((idx, obj) in allObjs.withIndex()) {
                graph.addNode(idx, Matrix4f(obj.transform.getMatrix()))
            }
            // Add edges between consecutive objects using ICP
            for (i in 0 until allObjs.size - 1) {
                val srcPos = allObjs[i].model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
                val tgtPos = allObjs[i + 1].model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
                if (srcPos.size < 6 || tgtPos.size < 6) continue
                val tgtNorms = PointCloudNormals.estimateNormals(tgtPos)
                val result = IcpPlane.align(srcPos, tgtPos, tgtNorms, maxIter = 40)
                graph.addEdge(i, i + 1, result.transform, 1f / maxOf(result.rmse, 1e-4f))
            }
            val optimized = graph.optimize()
            ensureActive()
            runOnFx {
                for ((idx, obj) in allObjs.withIndex()) {
                    optimized[idx]?.let { setTransformFromMatrix(obj.transform, it) }
                }
                publishStatus("PoseGraph: optimized ${allObjs.size} poses")
            }
        }
    }

    // ---- Mesh operations (Batch 3) ----

    fun subdivideSelectedMesh(iterations: Int = 1) {
        val obj = selectedObject ?: return
        if (obj.model.meshes.any { it.renderMode == RenderMode.POINTS }) {
            publishStatus("细分仅支持三角网格"); return
        }
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)
        if (indices.size < 3) return
        runProcessing("Loop 细分中...") {
            val vertArr = FloatArray(positions.size * 3) { i ->
                positions[i / 3].let {
                    when (i % 3) {
                        0 -> it.x; 1 -> it.y; else -> it.z
                    }
                }
            }
            val (newVerts, newIdx) = LoopSubdivision.subdivide(vertArr, indices.toIntArray(), iterations)
            ensureActive()
            val triCount = newIdx.size / 3
            runOnFx {
                val vList = (0 until newVerts.size / 3).map { i ->
                    Vertex(position = Vector3f(newVerts[i * 3], newVerts[i * 3 + 1], newVerts[i * 3 + 2]))
                }
                val norms = MeshSmoothing.recomputeNormals(
                    vList.map { it.position }, newIdx.toList()
                )
                val fVerts = vList.mapIndexed { i, v -> Vertex(position = v.position, normal = norms[i]) }
                val mesh = Mesh(vertices = fVerts, indices = newIdx.toList())
                addMeshResult(obj, mesh, "subdiv${iterations}")
                publishStatus("Loop: $triCount triangles")
            }
        }
    }

    fun computeConvexHull() {
        val obj = selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        if (positions.size < 4) {
            publishStatus("凸包: need ≥4 points"); return
        }
        runProcessing("QuickHull 中...") {
            val (verts, indices) = QuickHull.convexHull(positions)
            val triCount = indices.size / 3
            if (triCount == 0) {
                runOnFx { publishStatus("凸包: 输入共面/共线，无法生成 3D 凸包") }
                return@runProcessing
            }
            runOnFx {
                val vList = (0 until verts.size / 3).map { i ->
                    Vertex(position = Vector3f(verts[i * 3], verts[i * 3 + 1], verts[i * 3 + 2]))
                }
                val norms = MeshSmoothing.recomputeNormals(
                    vList.map { it.position }, indices.toList()
                )
                val fVerts = vList.mapIndexed { i, v -> Vertex(position = v.position, normal = norms[i]) }
                val mesh = Mesh(vertices = fVerts, indices = indices.toList())
                addMeshResult(obj, mesh, "convex_hull")
                publishStatus("凸包: $triCount triangles")
            }
        }
    }

    fun detectKeypoints() {
        val obj = selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        if (positions.size < 10) return
        runProcessing("ISS 关键点检测...") {
            val bboxSize = maxOf(
                positions.maxOf { it.x } - positions.minOf { it.x },
                positions.maxOf { it.y } - positions.minOf { it.y },
                positions.maxOf { it.z } - positions.minOf { it.z },
            )
            val salientR = bboxSize * 0.05f
            val nonMaxR = bboxSize * 0.08f
            val keypoints = IssKeypoints.detect(positions, salientR, nonMaxR)
            ensureActive()
            runOnFx {
                val kpVerts = keypoints.map { i ->
                    Vertex(position = Vector3f(positions[i]), color = floatArrayOf(0f, 1f, 0f, 1f))
                }
                val kpMesh = Mesh(
                    vertices = kpVerts, indices = kpVerts.indices.toList(),
                    renderMode = RenderMode.POINTS
                )
                val model = Model(name = "${obj.name}_keypoints", meshes = listOf(kpMesh))
                val newObj = SceneObject(model).also { it.sourceDir = obj.sourceDir; it.prepareGPUData() }
                sceneGraph.add(newObj)
                CommandHistory.record(AddObjectCommand(sceneGraph, newObj))
                selectObject(newObj)
                EventBus.publish(ModelLoadedEvent(newObj))
                publishStatus("ISS: ${keypoints.size} keypoints")
            }
        }
    }

    fun detectPlanes() {
        val obj = selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        if (positions.size < 20) return
        runProcessing("RANSAC 平面检测...") {
            val planes = RansacPlane.detectPlanes(positions)
            ensureActive()
            runOnFx {
                val created = mutableListOf<SceneObject>()
                for ((pi, plane) in planes.withIndex()) {
                    val inlierVerts = plane.inliers.map { i ->
                        Vertex(position = Vector3f(positions[i]))
                    }
                    val inlierMesh = Mesh(
                        vertices = inlierVerts, indices = inlierVerts.indices.toList(),
                        renderMode = RenderMode.POINTS
                    )
                    val model = Model(name = "${obj.name}_plane$pi", meshes = listOf(inlierMesh))
                    val newObj = SceneObject(model).also { it.sourceDir = obj.sourceDir; it.prepareGPUData() }
                    sceneGraph.add(newObj)
                    created += newObj
                    if (pi == 0) selectObject(newObj)
                    EventBus.publish(ModelLoadedEvent(newObj))
                }
                if (created.isNotEmpty()) {
                    CommandHistory.record(AddObjectsCommand(sceneGraph, created, "RANSAC 平面检测 (${planes.size} 个平面)"))
                }
                publishStatus("RANSAC: ${planes.size} planes detected")
            }
        }
    }

    private fun applyTransform(t: Transform, delta: Matrix4f) {
        val newMat = Matrix4f(delta).mul(t.getMatrix())
        setTransformFromMatrix(t, newMat)
    }

    private fun setTransformFromMatrix(t: Transform, m: Matrix4f) {
        t.position.set(m.getTranslation(Vector3f()))
        t.rotation.set(m.getUnnormalizedRotation(Quaternionf()))
        t.scale.set(m.getScale(Vector3f()))
        t.markDirty()
    }

    private fun publishStatus(text: String) {
        if (Platform.isFxApplicationThread()) {
            EventBus.publish(StatusMessageEvent(text))
        } else {
            Platform.runLater { EventBus.publish(StatusMessageEvent(text)) }
        }
    }

    private fun addMeshResult(obj: SceneObject, mesh: Mesh, suffix: String) {
        val model = Model(name = "${obj.name}_$suffix", meshes = listOf(mesh))
        val newObj = SceneObject(model).also { it.sourceDir = obj.sourceDir; it.prepareGPUData() }
        sceneGraph.add(newObj)
        CommandHistory.record(AddObjectCommand(sceneGraph, newObj))
        selectObject(newObj)
        EventBus.publish(ModelLoadedEvent(newObj))
    }

    private fun suggestBallRadius(positions: List<Vector3f>): Float {
        if (positions.size < 2) return 0.1f

        val kd = KdTree(positions)
        var sum = 0f
        var count = 0

        val sample = if (positions.size <= 500) positions.indices.toList()
        else positions.indices.shuffled().take(500)

        for (i in sample) {
            val nn = kd.kNearest(positions[i], 7)
            if (nn.size <= 1) continue
            for (j in 1 until nn.size) {
                sum += kotlin.math.sqrt(nn[j].second)
                count++
            }
        }

        if (count == 0) return 0.01f
        return (sum / count) * 2.5f
    }

    /** 检测法线是否有意义。全零或绝大多数方向相同（默认值）视为无效。 */
    private fun hasValidNormals(normals: List<Vector3f>): Boolean {
        if (normals.isEmpty()) return false
        val sample = if (normals.size <= 200) normals else normals.shuffled().take(200)
        var zeroCnt = 0
        var sameDirCnt = 0
        val ref = sample.first()
        for (n in sample) {
            if (n.lengthSquared() < 0.1f) zeroCnt++
            if (n.dot(ref) > 0.98f) sameDirCnt++
        }
        return zeroCnt < sample.size / 2 && sameDirCnt < sample.size * 9 / 10
    }

    override fun dispose() {
        processingExecutor.shutdownNow()
        renderer.dispose(); gpuPicker.dispose(); gridHelper.dispose(); sceneGraph.dispose()
        com.bingbaihanji.fxgl3d.graphics.TextureCache.clear()
    }
}
