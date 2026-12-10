package com.bingbaihanji.zonem.core

import com.bingbaihanji.zonem.api.structure.Bounds3
import com.bingbaihanji.zonem.api.structure.DirectionalLightData
import com.bingbaihanji.zonem.api.structure.MaterialData
import com.bingbaihanji.zonem.api.structure.MeasurementData
import com.bingbaihanji.zonem.api.structure.PointLightData
import com.bingbaihanji.zonem.api.structure.RenderFrame
import com.bingbaihanji.zonem.api.structure.RenderItem
import com.bingbaihanji.zonem.api.structure.RenderSettings
import com.bingbaihanji.zonem.api.structure.Rgba
import com.bingbaihanji.zonem.api.structure.SnapPointData
import org.joml.Vector3f

/** 网格叠加层状态；版本号变化时渲染器重建网格 VAO。 */
class GridState {
    @Volatile
    var size: Int = 200

    @Volatile
    var step: Float = 1.0f

    @Volatile
    var version: Long = 0L

    /** 更新网格参数并递增版本（GL 线程按版本重建）。 */
    fun rebuild(newSize: Int, newStep: Float) {
        size = newSize
        step = newStep
        version++
    }
}

/**
 * 每帧把 core 状态（场景图/相机/设置/光照/测量/网格）打包成 [RenderFrame]。
 * 只在 GL 线程调用；[RenderItem] 按 SceneObject 复用，避免每帧分配。
 */
class RenderFrameBuilder {
    private val frame = RenderFrame()
    private val visibleObjects = mutableListOf<SceneObject>()
    private val cameraPos = Vector3f()
    private val worldCenter = Vector3f()

    fun build(
        width: Int,
        height: Int,
        camera: ArcballCamera,
        sceneGraph: SceneGraph,
        selected: SceneObject?,
        selectedPartIndex: Int?,
        settings: RenderSettings,
        lighting: LightingState,
        measure: MeasureManager,
        grid: GridState,
        suppressOutline: Boolean,
    ): RenderFrame {
        frame.resetFrame()
        frame.setViewportWidth(width)
        frame.setViewportHeight(height)

        // ---- 相机快照 ----
        val view = camera.getViewMatrix()
        val proj = camera.getProjectionMatrix()
        frame.getViewMatrix().set(view)
        frame.getProjectionMatrix().set(proj)
        cameraPos.set(camera.getPosition())
        frame.getCameraPosition().set(cameraPos)
        frame.getCameraTarget().set(camera.getTarget())
        val rot = camera.getRotationQuat()
        frame.getCameraForward().set(rot.transform(Vector3f(0f, 0f, -1f)).normalize())
        frame.getCameraUp().set(rot.transform(Vector3f(0f, 1f, 0f)).normalize())
        frame.getCameraRight().set(rot.transform(Vector3f(1f, 0f, 0f)).normalize())
        frame.setCameraNear(camera.nearPlane)
        frame.setCameraFar(camera.farPlane)
        frame.setCameraFov(camera.fov)
        frame.setOrthographic(camera.orthographic)
        frame.setTargetDistance(cameraPos.distance(frame.getCameraTarget()))

        // ---- 光照快照 ----
        frame.setAmbientColor(lighting.ambientColor)
        for (light in lighting.directionalLights()) {
            frame.getDirectionalLights().add(
                DirectionalLightData(
                    Vector3f(light.direction),
                    light.color,
                    light.intensity,
                    light.castsShadows,
                )
            )
        }
        for (light in lighting.pointLights()) {
            frame.getPointLights().add(
                PointLightData(
                    Vector3f(light.position),
                    light.color,
                    light.intensity,
                    light.attenuation,
                )
            )
        }

        // ---- 场景对象 ----
        sceneGraph.getVisibleObjectsInto(visibleObjects)
        val pipeline = settings.pipeline
        val lodEnabled = pipeline.lodEnabled
        val lodDistances = pipeline.lodDistances
        for (obj in visibleObjects) {
            val item = obj.renderItem ?: RenderItem().also { obj.renderItem = it }
            item.itemKey = obj.persistentId
            item.pickId = obj.pickId
            item.isVisible = true
            item.isTransparent = obj.isTransparent
            item.isMaterialOverride = obj.materialOverride
            obj.transform.getMatrix(item.modelMatrix)
            item.worldPosition.set(item.modelMatrix.m30(), item.modelMatrix.m31(), item.modelMatrix.m32())
            item.scaleX = obj.transform.scale.x
            item.bounds = Bounds3.of(obj.model.boundingBox.first, obj.model.boundingBox.second)
            item.boundingRadius = obj.boundingRadius
            item.modelCenter.set(obj.modelCenter)

            val entries = obj.entries
            item.subMeshCount = entries.size
            val distance = item.worldPosition.distance(cameraPos)
            for ((index, entry) in entries.withIndex()) {
                val sub = item.getOrCreateSubMesh(index)
                sub.baseMesh = entry.baseMesh
                sub.lodMeshes = entry.lodMeshes ?: emptyList()
                sub.topology = entry.topology
                sub.vertexCount = entry.vertexCount
                sub.indexCount = entry.indexCount
                sub.meshIndex = entry.meshIndex
                val partIndex = obj.model.partIndexForMesh(entry.meshIndex)
                sub.pickId = if (partIndex >= 0) obj.partPickIds.getOrElse(partIndex) { 0 } else 0
                copyMaterial(entry.material, sub.material)
                // 材质标量以模型内实时 Material 为准（MaterialPanel 可在线调整）
                val modelMesh = obj.model.meshes.getOrNull(entry.meshIndex)
                val liveMaterial = modelMesh?.let { obj.model.materials.getOrNull(it.materialIndex) }
                if (liveMaterial != null) {
                    sub.material.opacity = liveMaterial.opacity
                    sub.material.shininess = liveMaterial.shininess
                    sub.material.normalBumpMultiplier = liveMaterial.normalBumpMultiplier
                    sub.material.specularColor =
                        Rgba(liveMaterial.specularColor.x, liveMaterial.specularColor.y, liveMaterial.specularColor.z, 1f)
                    sub.material.emissiveFactor =
                        Rgba(liveMaterial.emissiveFactor.x, liveMaterial.emissiveFactor.y, liveMaterial.emissiveFactor.z, 1f)
                    sub.material.metallic = liveMaterial.metallic
                    sub.material.roughness = liveMaterial.roughness
                    sub.material.ao = liveMaterial.ao
                    sub.material.alphaMode = liveMaterial.alphaMode
                    sub.material.alphaCutoff = liveMaterial.alphaCutoff
                }
                sub.selectedLodIndex =
                    if (lodEnabled && entry.lodMeshes != null && entry.lodMeshes!!.isNotEmpty()) {
                        minOf(selectLod(distance, obj.boundingRadius, lodDistances), entry.lodMeshes!!.size)
                    } else {
                        0
                    }
            }
            frame.getItems().add(item)
        }

        // ---- 叠加层 ----
        val overlay = frame.overlay
        val target = frame.getCameraTarget()
        overlay.gridCenterX = target.x
        overlay.gridCenterZ = target.z
        overlay.gridSize = grid.size.toFloat()
        overlay.gridStep = grid.step
        overlay.gridVersion = grid.version
        // 测量数据与 UI 线程共享，需在同一监视器下取快照
        synchronized(measure) {
            for (m in measure.measurements) {
                overlay.measurements.add(
                    MeasurementData(m.points.map { Vector3f(it) }, colorOf(m.color))
                )
            }
            for (p in measure.pendingPoints) overlay.pendingPoints.add(Vector3f(p))
            overlay.previewPoint = measure.previewPoint?.let { Vector3f(it) }
            for (snap in measure.activeSnaps) {
                overlay.snapPoints.add(SnapPointData(Vector3f(snap.pos), snap.placedAt))
            }
        }
        overlay.isShowTrackball = settings.debug.showTrackball
        if (selected != null) {
            selected.transform.getMatrix(itemMatrixReuse)
            worldCenter.set(selected.modelCenter)
            itemMatrixReuse.transformPosition(worldCenter)
            overlay.trackballCenter.set(worldCenter)
            overlay.trackballRadius = selected.boundingRadius
            frame.setSelectedPickId(selected.pickId)
            val partPickId = selectedPartIndex
                ?.let { selected.partPickIds.getOrElse(it) { -1 } }
                ?: -1
            frame.setSelectedPartPickId(partPickId)
        } else {
            overlay.trackballCenter.set(0f, 0f, 0f)
            overlay.trackballRadius = 1f
            frame.setSelectedPickId(-1)
            frame.setSelectedPartPickId(-1)
        }
        frame.isSuppressOutline = suppressOutline
        frame.settings = settings
        frame.frameTimeNanos = System.nanoTime()
        return frame
    }

    private val itemMatrixReuse = org.joml.Matrix4f()

    /** LOD 选级：距离小于阈值×半径时取该级；超出所有阈值取最粗一级。 */
    private fun selectLod(distance: Float, radius: Float, distances: FloatArray): Int {
        for (i in distances.indices) {
            if (distance < distances[i] * radius) return i
        }
        return distances.size
    }

    private fun colorOf(color: FloatArray): Rgba =
        Rgba(color.getOrElse(0) { 1f }, color.getOrElse(1) { 1f }, color.getOrElse(2) { 1f }, color.getOrElse(3) { 1f })

    private fun copyMaterial(src: MaterialData, dst: MaterialData) {
        dst.materialName = src.materialName
        dst.diffuseTexturePath = src.diffuseTexturePath
        dst.normalTexturePath = src.normalTexturePath
        dst.metallicRoughnessTexturePath = src.metallicRoughnessTexturePath
        dst.aoTexturePath = src.aoTexturePath
        dst.emissiveTexturePath = src.emissiveTexturePath
        dst.specularTexturePath = src.specularTexturePath
        dst.opacityTexturePath = src.opacityTexturePath
        dst.roughnessTexturePath = src.roughnessTexturePath
        dst.metallicTexturePath = src.metallicTexturePath
        dst.opacity = src.opacity
        dst.shininess = src.shininess
        dst.normalBumpMultiplier = src.normalBumpMultiplier
        dst.hasSpecularSourceMaterial = src.hasSpecularSourceMaterial
        dst.specularColor = src.specularColor
        dst.emissiveFactor = src.emissiveFactor
        dst.metallic = src.metallic
        dst.roughness = src.roughness
        dst.ao = src.ao
        dst.alphaMode = src.alphaMode
        dst.alphaCutoff = src.alphaCutoff
    }
}
