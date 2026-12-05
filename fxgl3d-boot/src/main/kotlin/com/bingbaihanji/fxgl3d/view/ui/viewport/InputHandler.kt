package com.bingbaihanji.fxgl3d.view.ui.viewport

import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.CommandHistory
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.view.renderer.ShaderManager
import com.huskerdev.openglfx.canvas.GLCanvas
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.stage.FileChooser
import javafx.stage.Stage
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger(InputHandler::class.java)

/**
 * 视口输入处理器。
 * 管理所有鼠标和键盘事件：左键拖拽旋转、中键/Shift+左键平移、滚轮缩放、
 * Ctrl+左键/右键射线拾取、键盘快捷键。
 */
class InputHandler(
    private val sceneManager: SceneManager,
    private val camera: ArcballCamera,
) {
    private var pendingScreenshot: String? = null

    fun attachTo(canvas: GLCanvas, parent: ViewportPanel) {
        canvas.setOnMousePressed { e -> handlePress(e, canvas) }
        canvas.setOnMouseDragged { e -> handleDrag(e, canvas) }
        canvas.setOnMouseReleased { e -> camera.mouseReleased() }
        canvas.setOnMouseMoved { e -> handleMove(e, canvas) }
        canvas.setOnScroll { e -> camera.mouseScrolled(e.deltaY) }
        canvas.setOnKeyPressed { e -> handleKey(e, canvas) }
        canvas.isFocusTraversable = true
    }

    private fun handleMove(e: javafx.scene.input.MouseEvent, canvas: GLCanvas) {
        val mm = sceneManager.measureManager
        if (mm.mode != com.bingbaihanji.fxgl3d.controller.MeasureMode.OFF) {
            val vw = camera.getViewportW();
            val vh = camera.getViewportH()
            mm.handleMove((e.x * vw / canvas.width).toFloat(), (e.y * vh / canvas.height).toFloat(), vw, vh)
        }
    }

    private fun handleDrag(e: javafx.scene.input.MouseEvent, canvas: GLCanvas) {
        camera.mouseDragged(e.x, e.y)
        handleMove(e, canvas)
    }

    private fun handlePress(e: javafx.scene.input.MouseEvent, canvas: GLCanvas) {
        canvas.requestFocus()

        // Right-click always shows context menu
        if (e.button == MouseButton.SECONDARY) {
            ViewportContextMenu.show(canvas, e.screenX, e.screenY, sceneManager)
            return
        }

        // Ctrl+Left click: pick model (GPU-based)
        if (e.isControlDown && e.button == MouseButton.PRIMARY) {
            val vw = camera.getViewportW()
            val vh = camera.getViewportH()
            val sx = (e.x * vw / canvas.width).toFloat()
            val sy = (e.y * vh / canvas.height).toFloat()
            sceneManager.requestPick(sx, sy, vw, vh)
            return
        }

        // Alt+Left click: place measurement point
        if (e.isAltDown && e.button == MouseButton.PRIMARY) {
            val vw = camera.getViewportW()
            val vh = camera.getViewportH()
            val sx = (e.x * vw / canvas.width).toFloat()
            val sy = (e.y * vh / canvas.height).toFloat()
            sceneManager.measureManager.handleClick(sx, sy, vw, vh)
            return
        }

        val primary = e.button == MouseButton.PRIMARY
        val middle = e.button == MouseButton.MIDDLE
        val shiftPrimary = e.button == MouseButton.PRIMARY && e.isShiftDown
        camera.mousePressed(e.x, e.y, primary && !e.isShiftDown, middle || shiftPrimary)
    }

    private fun handleKey(e: javafx.scene.input.KeyEvent, canvas: GLCanvas) {
        when (e.code) {
            KeyCode.R -> sceneManager.resetCamera()
            KeyCode.W -> Config.update { it.copy(showWireframe = !it.showWireframe) }
            KeyCode.N -> Config.update { it.copy(showNormals = !it.showNormals) }
            KeyCode.B -> Config.update { it.copy(showBoundingBox = !it.showBoundingBox) }
            KeyCode.G -> Config.update { it.copy(showGrid = !it.showGrid) }
            KeyCode.F5 -> com.bingbaihanji.fxgl3d.util.GlTaskQueue.submit {
                ShaderManager.reloadAll()
                logger.info("Shaders reloaded")
            }

            KeyCode.SPACE -> {
                Config.update { it.copy(autoRotate = !it.autoRotate) }
            }

            KeyCode.F2 -> {
                val chooser = FileChooser().apply {
                    title = "导出截图"
                    extensionFilters.add(FileChooser.ExtensionFilter("PNG 图片", "*.png"))
                    initialFileName = "screenshot.png"
                }
                val scene = canvas.scene ?: return
                val stage = scene.window as? Stage ?: return
                val file = chooser.showSaveDialog(stage) ?: return
                pendingScreenshot = file.absolutePath
            }

            KeyCode.M -> com.bingbaihanji.fxgl3d.util.Config.update { it.copy(showMeasurements = !it.showMeasurements) }
            KeyCode.DELETE -> sceneManager.measureManager.removeLast()
            KeyCode.ESCAPE -> {
                sceneManager.selectObject(null)
                sceneManager.measureManager.activateMode(com.bingbaihanji.fxgl3d.controller.MeasureMode.OFF)
            }

            KeyCode.Z -> {
                if (e.isControlDown && e.isShiftDown) {
                    CommandHistory.redo()
                } else if (e.isControlDown) {
                    CommandHistory.undo()
                }
            }

            KeyCode.Y -> {
                if (e.isControlDown) CommandHistory.redo()
            }

            else -> {}
        }
    }

    @Synchronized
    fun getPendingScreenshot(): String? = pendingScreenshot

    @Synchronized
    fun setPendingScreenshot(path: String) {
        pendingScreenshot = path
    }

    @Synchronized
    fun clearPendingScreenshot() {
        pendingScreenshot = null
    }
}
