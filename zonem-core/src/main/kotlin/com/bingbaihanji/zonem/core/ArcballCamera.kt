package com.bingbaihanji.zonem.core

import com.bingbaihanji.zonem.util.ArcballMath
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector4f
import kotlin.math.acos
import kotlin.math.max

/** 基于四元数的弧线球相机，支持旋转、平移、缩放和惯性 */
object ArcballCamera {
    private var viewportW = 800
    private var viewportH = 600
    private val target = Vector3f(0f, 0f, 0f)
    private var distance = 5f
    private val rotation = Quaternionf()
    private val position = Vector3f()
    private val viewMatrix = Matrix4f()
    private val projectionMatrix = Matrix4f()

    var fov: Float = Math.toRadians(45.0).toFloat()
        private set
    var nearPlane: Float = 0.1f
    var farPlane: Float = 100f
    var clipPlanesLocked: Boolean = false   // 用户手动设置后锁定，ModelImporter 不再覆盖
    var minDistance: Float = 0.5f
    var maxDistance: Float = 50f
    var orthographic: Boolean = false

    var rotationSensitivity: Float = 1.0f

    // ---- 惯性可调参数(默认值与 Android 端 CameraProfile 对齐) ----
    /** 松手角速度 = 本帧角增量 × 该增益。 */
    var inertiaGain: Float = 1.0f

    /** 每帧惯性速度衰减系数(越接近 1,滑行越久)。 */
    var inertiaDamping: Float = 0.9975f

    /** 惯性停止阈值(弧度/帧)。 */
    var inertiaStopThreshold: Float = 0.0000025f

    // ---- Arcball state (MeshLab-style) ----
    private var isRotating = false
    private var isPanning = false
    private var lastMX = 0.0
    private var lastMY = 0.0

    // Snapshot at mouse-down for delta computation
    private var pressRotation = Quaternionf()

    // Inertia
    private var spinAxis = Vector3f()
    private var spinSpeed = 0f
    private var isSpinning = false
    private var prevAngle = 0f       // previous frame's total angle
    private var frameDelta = 0f      // per-frame angle delta
    private var frameAxis = Vector3f()

    fun init(initialWidth: Int = 800, initialHeight: Int = 600) {
        viewportW = initialWidth
        viewportH = initialHeight
        updateProjection()
        updatePosition()
    }

    // ---- MeshLab-style dual-surface arcball projection ----
    // Projects screen (x,y) onto a virtual sphere of radius 1 around the camera target,
    // using a hyperbolic sheet for points outside the sphere disk (smoother than planar fallback).

    private fun hitSphere(sx: Double, sy: Double): Vector3f =
        ArcballMath.projectToSphere(sx, sy, viewportW, viewportH)

    // ---- Snapshot-based rotation (MeshLab style) ----
    // Saves the rotation at mouse-press and always computes delta from press → current.

    private var pressX = 0.0
    private var pressY = 0.0

    /** 记录鼠标按下状态，保存当前旋转快照用于增量计算 */
    fun mousePressed(x: Double, y: Double, isPrimary: Boolean, isMiddle: Boolean) {
        lastMX = x
        lastMY = y
        pressX = x
        pressY = y
        isRotating = isPrimary
        isPanning = isMiddle
        isSpinning = false
        spinSpeed = 0f

        if (isRotating) {
            pressRotation.set(rotation) // snapshot at press
            prevAngle = 0f
            frameDelta = 0f
        }
    }

    /** 处理鼠标拖拽旋转（左键）或平移（中键）操作 */
    fun mouseDragged(x: Double, y: Double) {
        val dx = x - lastMX
        val dy = y - lastMY

        if (isRotating && (dx != 0.0 || dy != 0.0)) {
            // hitStart = fixed reference at press time
            // hitCurrent = current mouse position
            // Total delta from press → current, applied to pressRotation snapshot
            val hitStart = hitSphere(pressX, pressY)
            val hitCurrent = hitSphere(x, y)

            // Axis = cross product of vectors FROM origin (sphere center)
            val axis = Vector3f(hitStart).cross(hitCurrent)
            if (axis.length() > 0.0001f) {
                axis.normalize()

                // MeshLab-style angle: max of vector angle and chord distance
                val dot = hitStart.dot(hitCurrent).coerceIn(-1f, 1f)
                val vecAngle = acos(dot)
                val chordDist = hitStart.distance(hitCurrent) // chord distance (radius = 1)
                val angle = max(vecAngle, chordDist) * rotationSensitivity

                // Transform axis from view space to world space, then build delta
                val worldAxis = pressRotation.transform(axis).normalize()
                val delta = Quaternionf().fromAxisAngleRad(worldAxis, -angle)
                rotation.set(pressRotation).premul(delta)

                // Record per-frame delta for inertia (world space)
                frameDelta = angle - prevAngle
                prevAngle = angle
                if (frameDelta > 0.0001f) frameAxis.set(worldAxis)
            }
        }

        if (isPanning) {
            val speed = distance * 0.002f
            val right = rotation.transform(Vector3f(1f, 0f, 0f)).normalize()
            val up = rotation.transform(Vector3f(0f, 1f, 0f)).normalize()
            target.add(right.mul((-dx * speed).toFloat()))
            target.add(up.mul((dy * speed).toFloat()))
        }

        lastMX = x
        lastMY = y
        updatePosition()
    }

    /** 鼠标释放后启动惯性旋转 */
    fun mouseReleased() {
        if (isRotating && frameDelta > 0.0001f) {
            spinAxis.set(frameAxis)
            spinSpeed = frameDelta * inertiaGain
            isSpinning = true
        }
        isRotating = false
        isPanning = false
    }

    // ---- Inertia (spin after release) ----
    /** 更新惯性旋转，每帧衰减旋转速度 */
    fun updateInertia() {
        if (!isSpinning) return
        if (spinSpeed < inertiaStopThreshold) {
            isSpinning = false
            spinSpeed = 0f
            return
        }
        val delta = Quaternionf().fromAxisAngleRad(spinAxis, -spinSpeed)
        rotation.premul(delta)
        spinSpeed *= inertiaDamping
        updatePosition()
    }

    // ---- Scroll zoom (exponential, ~8% per notch) ----
    /** 鼠标滚轮缩放，指数级调整相机距离 */
    fun mouseScrolled(deltaY: Double) {
        val notches = deltaY / 40.0 // normalize: ~1 per scroll notch
        val factor = 1.0f + notches.toFloat() * 0.08f
        distance = (distance / factor).coerceIn(minDistance, maxDistance)
        if (orthographic) updateProjection()
        updatePosition()
    }

    /** 设置视口尺寸并更新投影矩阵 */
    fun setViewport(w: Int, h: Int) {
        viewportW = w
        viewportH = h
        updateProjection()
    }

    /** 重置相机到初始位置和朝向 */
    fun reset() {
        target.set(0f, 0f, 0f)
        distance = 5f
        rotation.identity()
        orthographic = false
        nearPlane = 0.1f
        farPlane = 100f
        updateProjection()
        updatePosition()
    }

    /** 设置相机注视目标点 */
    fun setTarget(x: Float, y: Float, z: Float) {
        target.set(x, y, z)
        updatePosition()
    }

    /** 设置相机到目标的距离 */
    fun setDistance(d: Float) {
        distance = d.coerceIn(minDistance, maxDistance)
        updatePosition()
    }

    /** 获取视口宽度 */
    fun getViewportW(): Int = viewportW

    /** 获取视口高度 */
    fun getViewportH(): Int = viewportH

    /** 获取视图矩阵副本 */
    fun getViewMatrix(): Matrix4f = Matrix4f(viewMatrix)

    /** 获取投影矩阵副本 */
    fun getProjectionMatrix(): Matrix4f = Matrix4f(projectionMatrix)

    /** 获取相机世界位置副本 */
    fun getPosition(): Vector3f = Vector3f(position)

    /** 获取注视目标点副本 */
    fun getTarget(): Vector3f = Vector3f(target)

    /** 获取旋转四元数副本 */
    fun getRotationQuat(): Quaternionf = Quaternionf(rotation)

    /** 设置旋转四元数（项目文件恢复时调用） */
    fun setRotationQuat(x: Float, y: Float, z: Float, w: Float) {
        rotation.set(x, y, z, w)
        updatePosition()
    }

    /** 一次性恢复相机姿态，避免 target/distance/rotation 分步设置产生中间状态。 */
    fun setPose(
        targetX: Float, targetY: Float, targetZ: Float,
        distance: Float,
        quatX: Float, quatY: Float, quatZ: Float, quatW: Float,
    ) {
        target.set(targetX, targetY, targetZ)
        this.distance = distance.coerceIn(minDistance, maxDistance)
        rotation.set(quatX, quatY, quatZ, quatW)
        updatePosition()
    }

    /** 获取用于场景旋转预览的视图矩阵（固定位置，仅应用旋转） */
    fun getRotationViewMatrix(): Matrix4f {
        val pos = Vector3f(0f, 0f, 1.5f)
        return Matrix4f().lookAt(pos, Vector3f(0f, 0f, 0f), rotation.transform(Vector3f(0f, 1f, 0f)))
    }

    /** 屏幕坐标 → 世界空间射线 */
    fun screenToWorldRay(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int): Pair<Vector3f, Vector3f> {
        val ndcX = (2.0f * screenX) / viewportW - 1.0f
        val ndcY = 1.0f - (2.0f * screenY) / viewportH

        val invProj = Matrix4f(getProjectionMatrix()).invert()
        val invView = Matrix4f(getViewMatrix()).invert()

        val nearPoint = Vector4f(ndcX, ndcY, -1f, 1f).mul(invProj)
        nearPoint.div(nearPoint.w)
        val farPoint = Vector4f(ndcX, ndcY, 1f, 1f).mul(invProj)
        farPoint.div(farPoint.w)

        nearPoint.mul(invView)
        farPoint.mul(invView)

        val origin = Vector3f(nearPoint.x, nearPoint.y, nearPoint.z)
        val direction = Vector3f(
            farPoint.x - nearPoint.x,
            farPoint.y - nearPoint.y,
            farPoint.z - nearPoint.z
        ).normalize()

        return origin to direction
    }

    private fun updatePosition() {
        val forward = rotation.transform(Vector3f(0f, 0f, -1f)).normalize()
        position.set(target).add(forward.mul(-distance))
        viewMatrix.identity().lookAt(position, target, rotation.transform(Vector3f(0f, 1f, 0f)))
    }

    /** 绕屏幕竖直方向（相机本地 Y 轴）旋转，产生屏幕空间自转效果 */
    fun rotateAroundTargetY(angle: Float) {
        rotation.mul(Quaternionf().fromAxisAngleRad(Vector3f(0f, 1f, 0f), angle))
        updatePosition()
    }

    /** 更新投影矩阵（透视或正交） */
    fun updateProjection() {
        val aspect = viewportW.toFloat() / viewportH.toFloat()
        if (orthographic) {
            val h = distance * 0.8f
            val w = h * aspect
            projectionMatrix.identity().ortho(-w, w, -h, h, nearPlane, farPlane)
        } else {
            projectionMatrix.identity().perspective(fov, aspect, nearPlane, farPlane)
        }
    }

    enum class CameraPreset { FRONT, BACK, LEFT, RIGHT, TOP, BOTTOM }

    /** 切换到预设视角（前/后/左/右/顶/底） */
    fun lookAtPreset(preset: CameraPreset) {
        val (yaw, pitch) = when (preset) {
            CameraPreset.FRONT -> 0f to 0f
            CameraPreset.BACK -> Math.PI.toFloat() to 0f
            CameraPreset.LEFT -> -Math.PI.toFloat() / 2f to 0f
            CameraPreset.RIGHT -> Math.PI.toFloat() / 2f to 0f
            CameraPreset.TOP -> 0f to -Math.PI.toFloat() / 2f
            CameraPreset.BOTTOM -> 0f to Math.PI.toFloat() / 2f
        }
        rotation.identity()
            .rotateY(yaw)
            .rotateX(pitch)
        updatePosition()
    }
}
