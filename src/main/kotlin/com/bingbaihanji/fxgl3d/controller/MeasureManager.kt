package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.model.AngleMeasurement
import com.bingbaihanji.fxgl3d.model.DistanceMeasurement
import com.bingbaihanji.fxgl3d.model.Measurement
import com.bingbaihanji.fxgl3d.util.RayPicker
import org.joml.Vector3f

enum class MeasureMode { OFF, DISTANCE, ANGLE }

/**
 * 测量工具状态机（参考 MeshLab edit_measure）。
 * 支持实时预览（鼠标移动时绘制引导线）、表面吸附、端点吸附效果。
 */
object MeasureManager {
    private lateinit var camera: ArcballCamera
    private lateinit var sceneGraph: SceneGraph

    fun init(camera: ArcballCamera, sceneGraph: SceneGraph) {
        this.camera = camera
        this.sceneGraph = sceneGraph
    }

    var mode: MeasureMode = MeasureMode.OFF
    val measurements = mutableListOf<Measurement>()

    /** 鼠标移动时的实时预览点（世界坐标） */
    var previewPoint: Vector3f? = null
        private set

    /** 最近一次命中状态消息 */
    var lastHitResult: String? = null
        private set

    /** 吸附效果：记录最近放置的点及其时间戳 */
    private val snapPoints = mutableListOf<SnapPoint>()

    data class SnapPoint(val pos: Vector3f, val placedAt: Long)

    private data class TempPoints(val p1: Vector3f? = null, val p2: Vector3f? = null, val p3: Vector3f? = null)

    private var temp = TempPoints()

    val pendingPoints: List<Vector3f> get() = listOfNotNull(temp.p1, temp.p2, temp.p3)
    val activeSnaps: List<SnapPoint>
        get() {
            val now = System.nanoTime()
            val alive = snapPoints.filter { now - it.placedAt < 800_000_000L }
            snapPoints.clear(); snapPoints.addAll(alive)
            return alive.toList()
        }

    private fun syncToSceneGraph() {
        sceneGraph.measurements = measurements.toList()
        sceneGraph.pendingMeasurePoints = pendingPoints.toList()
        sceneGraph.previewPoint = previewPoint
        sceneGraph.measureSnapPoints = activeSnaps
    }

    /** 鼠标移动时调用：更新实时预览点。 */
    fun handleMove(sx: Float, sy: Float, vw: Int, vh: Int) {
        if (mode == MeasureMode.OFF) {
            previewPoint = null; return
        }
        if (pendingPoints.isEmpty()) {
            previewPoint = null; return
        }

        val (origin, dir) = camera.screenToWorldRay(sx, sy, vw, vh)
        val objects = sceneGraph.getVisibleObjects().filter { it.visible }

        // 尝试吸附到模型表面
        val triHit = RayPicker.pick(origin, dir, objects)
        previewPoint = if (triHit != null) {
            Vector3f(triHit.point)
        } else {
            val pcHit = pickPointCloud(origin, dir, objects)
            pcHit?.second?.let { Vector3f(it) }
                ?: run {
                    // Fallback: 在近平面上投影（预览用，允许在空白处看到引导线）
                    val t = computeBestPlaneDepth(origin, dir, pendingPoints.last())
                    Vector3f(origin).add(Vector3f(dir).normalize().mul(t))
                }
        }
        syncToSceneGraph()
    }

    /**
     * 计算引导线与"经过最后一个放置点且垂直于视线"的平面的交点深度。
     * 这样鼠标在空白处移动时也能看到引导线。
     */
    private fun computeBestPlaneDepth(origin: Vector3f, dir: Vector3f, lastPoint: Vector3f): Float {
        val viewDir = Vector3f(dir).normalize()
        val toPoint = Vector3f(lastPoint).sub(origin)
        return toPoint.dot(viewDir)
    }

    /** 鼠标点击：仅在命中模型表面时放置测量点。 */
    fun handleClick(sx: Float, sy: Float, vw: Int, vh: Int) {
        if (mode == MeasureMode.OFF) return

        val (origin, dir) = camera.screenToWorldRay(sx, sy, vw, vh)
        val objects = sceneGraph.getVisibleObjects().filter { it.visible }

        val triHit = RayPicker.pick(origin, dir, objects)
        val point = if (triHit != null) {
            lastHitResult = "吸附到 ${triHit.sceneObject.name} 表面"
            triHit.point
        } else {
            val pcHit = pickPointCloud(origin, dir, objects)
            if (pcHit != null) {
                lastHitResult = "吸附到 ${pcHit.first.name} 点云"
                pcHit.second
            } else {
                lastHitResult = "未命中模型表面"
                return
            }
        }

        // 记录吸附效果
        snapPoints.add(SnapPoint(Vector3f(point), System.nanoTime()))

        when (mode) {
            MeasureMode.DISTANCE -> {
                temp = if (temp.p1 == null) {
                    TempPoints(p1 = Vector3f(point))
                } else {
                    DistanceMeasurement(temp.p1!!, Vector3f(point)).also { measurements.add(it) }
                    TempPoints()
                }
            }

            MeasureMode.ANGLE -> {
                temp = when {
                    temp.p1 == null -> TempPoints(p1 = Vector3f(point))
                    temp.p2 == null -> TempPoints(p1 = temp.p1, p2 = Vector3f(point))
                    else -> {
                        AngleMeasurement(temp.p1!!, temp.p2!!, Vector3f(point)).also { measurements.add(it) }
                        TempPoints()
                    }
                }
            }

            MeasureMode.OFF -> {}
        }
        previewPoint = null
        syncToSceneGraph()
    }

    // ---- point cloud hit test ----

    private fun pickPointCloud(
        origin: Vector3f,
        dir: Vector3f,
        objects: List<SceneObject>
    ): Pair<SceneObject, Vector3f>? {
        var bestDist = Float.MAX_VALUE;
        var best: Pair<SceneObject, Vector3f>? = null
        val rayDir = Vector3f(dir).normalize()
        for (obj in objects) {
            if (obj.model.meshes.none { it.renderMode == com.bingbaihanji.fxgl3d.model.RenderMode.POINTS }) continue
            val mat = obj.transform.getMatrix()
            for (mesh in obj.model.meshes) {
                for (v in mesh.vertices) {
                    val wp = v.position.mulPosition(mat, Vector3f())
                    val projLen = Vector3f(wp).sub(origin).dot(rayDir)
                    if (projLen <= 0f) continue
                    val proj = Vector3f(rayDir).mul(projLen).add(origin)
                    val threshold = projLen * 0.02f + 0.005f
                    if (wp.distance(proj) < threshold && projLen < bestDist) {
                        bestDist = projLen; best = obj to Vector3f(wp)
                    }
                }
            }
        }
        return best
    }

    fun removeLast() {
        if (measurements.isNotEmpty()) measurements.removeAt(measurements.lastIndex)
        else temp = when {
            temp.p3 != null -> TempPoints(temp.p1, temp.p2)
            temp.p2 != null -> TempPoints(temp.p1)
            else -> TempPoints()
        }
        syncToSceneGraph()
    }

    fun clearAll() {
        measurements.clear(); temp = TempPoints(); previewPoint = null; snapPoints.clear()
        syncToSceneGraph()
    }

    fun activateMode(newMode: MeasureMode) {
        mode = newMode; temp = TempPoints(); previewPoint = null; snapPoints.clear()
        syncToSceneGraph()
    }
}
