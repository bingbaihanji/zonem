package com.bingbaihanji.fxgl3d.view.ui.viewport

import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.util.ScreenshotRequestEvent
import com.bingbaihanji.fxgl3d.view.ui.panels.StatusBar
import com.huskerdev.grapl.gl.GLProfile
import com.huskerdev.openglfx.canvas.GLCanvas
import com.huskerdev.openglfx.internal.GLInteropType
import com.huskerdev.openglfx.lwjgl.LWJGLExecutor
import javafx.geometry.Pos
import javafx.scene.layout.BorderPane
import javafx.scene.layout.StackPane

/**
 * 视口面板：封装 OpenGL GLCanvas，组装渲染回调、输入处理和方向指示器。
 * 委托 InputHandler 处理鼠标/键盘输入，委托 ViewingAxes 绘制右上角方向指示器。
 */
class ViewportPanel(
    private val sceneManager: SceneManager,
    private val camera: ArcballCamera,
    private val statusBar: StatusBar,
) : BorderPane(), Disposable {
    val canvas: GLCanvas
    private val inputHandler = InputHandler(sceneManager, camera)
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private var lastFrameTime = System.nanoTime()
    private var fpsFrameCount = 0
    private var fpsLastTime = System.nanoTime()
    val viewingAxes = ViewingAxes(100.0)

    init {
        canvas = GLCanvas(
            LWJGLExecutor.LWJGL_MODULE,
            false,              // flipY
            0,                  // msaa (disabled, Renderer handles MSAA via PostProcessPipeline)
            -1.0,               // fps
            2,                  // swapBuffers
            GLInteropType.Blit,
            GLProfile.CORE,
            true,               // debug
            null,
            -1,
            -1,
            false
        )
        val statsOverlay = StatsOverlay()
        val measureLabelOverlay = MeasurementLabelOverlay()
        val stack = javafx.scene.layout.StackPane(canvas, viewingAxes.canvas, statsOverlay, measureLabelOverlay)
        StackPane.setAlignment(viewingAxes.canvas, Pos.TOP_RIGHT)
        center = stack

        canvas.addOnInitEvent {
            sceneManager.initGL()
        }

        canvas.addOnReshapeEvent { event ->
            camera.setViewport(event.width, event.height)
        }

        canvas.addOnRenderEvent {
            com.bingbaihanji.fxgl3d.util.GlTaskQueue.processPending()
            val now = System.nanoTime()
            val dt = ((now - lastFrameTime) / 1_000_000_000f).coerceAtMost(0.1f)
            lastFrameTime = now
            sceneManager.updateAnimation(dt)
            sceneManager.processPendingUploads()
            camera.updateInertia()
            if (Config.render.autoRotate) {
                camera.rotateAroundTargetY(-Config.render.autoRotateSpeed)
            }
            val viewMat = camera.getViewMatrix()
            val projMat = camera.getProjectionMatrix()
            val camPos = camera.getPosition()
            val camTarget = camera.getTarget()
            val vpw = camera.getViewportW()
            val vph = camera.getViewportH()
            sceneManager.renderer.render(
                viewMat, projMat, camPos, camTarget,
                camera.getRotationViewMatrix(), vpw, vph,
                sceneManager.selectedObject,
                sceneManager.suppressOutline
            )

            // Process GPU pick result
            val picked = sceneManager.processPendingPick(viewMat, projMat, vpw, vph)
            if (picked != null) {
                javafx.application.Platform.runLater {
                    if (picked == sceneManager.selectedObject) {
                        sceneManager.selectObject(null)
                    } else {
                        sceneManager.selectObject(picked)
                    }
                }
            }
            // Collect rendering stats
            var totalTris = 0
            var totalDraws = 0
            var totalVerts = 0
            var objCount = 0
            for (obj in sceneManager.sceneGraph.getVisibleObjects()) {
                objCount++
                for (entry in obj.entries) {
                    val gpuBuf = entry.buffer
                    totalTris += gpuBuf.indexCount / 3
                    totalVerts += gpuBuf.vertexCount
                    totalDraws++
                }
            }
            statsOverlay.update(totalTris, totalDraws)

            // Publish GPU stats event for profiler
            com.bingbaihanji.fxgl3d.util.EventBus.publish(
                com.bingbaihanji.fxgl3d.transformed.dto.GpuStatsEvent(
                    timestamp = now,
                    fps = statsOverlay.currentFps,
                    frameTimeMs = dt * 1000f,
                    drawCalls = totalDraws,
                    triangles = totalTris,
                    vertices = totalVerts,
                    objects = objCount,
                    textureMemMB = statsOverlay.estimatedTextureMemMB,
                )
            )

            // Update FPS counter for StatusBar
            fpsFrameCount++
            if (fpsFrameCount % 30 == 0) {
                val fpsNow = System.nanoTime()
                val fps = 30.0 * 1e9 / (fpsNow - fpsLastTime).coerceAtLeast(1)
                fpsLastTime = fpsNow
                javafx.application.Platform.runLater { statusBar.updateFps(fps) }
            }

            // Update 2D viewing axes overlay + measurement labels
            javafx.application.Platform.runLater {
                viewingAxes.update(camera.getRotationQuat())
                measureLabelOverlay.update(
                    sceneManager.measureManager.measurements,
                    sceneManager.measureManager.previewPoint,
                    sceneManager.measureManager.pendingPoints,
                    viewMat, projMat, vpw, vph
                )
            }

            // Execute pending screenshot (must run on GL thread)
            val ss = inputHandler.getPendingScreenshot()
            if (ss != null) {
                com.bingbaihanji.fxgl3d.util.Screenshot.capture(
                    canvas.width.toInt(),
                    canvas.height.toInt(),
                    ss
                )
                inputHandler.clearPendingScreenshot()
            }
        }

        canvas.addOnDisposeEvent {
            sceneManager.dispose()
        }

        inputHandler.attachTo(canvas, this)

        // Return keyboard focus to canvas after loading a model
        subscriptions += EventBusUiAdapter.subscribeUI<com.bingbaihanji.fxgl3d.controller.ModelLoadedEvent> {
            canvas.requestFocus()
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ScreenshotRequestEvent> { event ->
            inputHandler.setPendingScreenshot(event.path)
        }
    }

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }
}
