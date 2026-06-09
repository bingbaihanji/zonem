package com.bingbaihanji.fxgl3d.ui

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.scene.LoadErrorEvent
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.ui.menu.MainMenuBar
import com.bingbaihanji.fxgl3d.ui.panels.*
import com.bingbaihanji.fxgl3d.ui.toolbar.MainToolBar
import com.bingbaihanji.fxgl3d.ui.viewport.ViewportPanel
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.Alert
import javafx.scene.control.SplitPane
import javafx.scene.input.TransferMode
import javafx.scene.layout.BorderPane
import javafx.scene.layout.VBox
import javafx.scene.shape.Rectangle
import javafx.stage.Stage
import org.slf4j.LoggerFactory

/** 主窗口，组装完整的 BorderPane 布局并管理 UI 组件。 */
class MainWindow(
    private val stage: Stage,
    private val loaderRegistry: LoaderRegistry = LoaderRegistry(),
) {
    private val logger = LoggerFactory.getLogger(MainWindow::class.java)
    val camera = ArcballCamera()
    val sceneManager = SceneManager(loaderRegistry, camera)

    fun build(): BorderPane {
        val root = BorderPane()

        root.top = VBox(
            MainMenuBar(stage, sceneManager),
            MainToolBar(stage, sceneManager),
        )

        val viewportPanel = ViewportPanel(sceneManager, camera)

        val leftPanel = SceneTreePanel(sceneManager)

        val rightPanel = VBox(
            PropertyPanel(),
            AnimationPanel(sceneManager),
            TransformPanel(sceneManager),
        ).apply {
            prefWidth = 220.0; minWidth = 120.0; maxWidth = 400.0
            val clipRect = Rectangle()
            clipRect.widthProperty().bind(widthProperty())
            clipRect.heightProperty().bind(heightProperty())
            clip = clipRect
        }

        // SplitPane 像素级同步分割，消除 BorderPane 的布局滞后
        val splitPane = SplitPane(leftPanel, viewportPanel, rightPanel).apply {
            setDividerPositions(0.17, 0.83)  // 左17% 视口66% 右17%，resize 时同步更新
        }
        root.center = splitPane

        val statusBar = StatusBar(sceneManager)
        root.bottom = statusBar

        EventBus.subscribe<LoadErrorEvent> { event ->
            logger.error("Failed to load: {} - {}", event.path, event.message)
            Alert(Alert.AlertType.ERROR, "Failed to load: ${event.path}\n${event.message}").showAndWait()
        }

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            logger.error("Unhandled exception: {}", e.message, e)
            Alert(Alert.AlertType.ERROR, "Unexpected error: ${e.message}").showAndWait()
        }

        // Drag-and-drop file loading
        root.setOnDragOver { event ->
            if (event.dragboard.hasFiles()) {
                val hasSupported = event.dragboard.files.any { file ->
                    val ext = file.name.substringAfterLast('.', "").lowercase()
                    loaderRegistry.supportedExtensions.any { it == ".$ext" }
                }
                if (hasSupported) event.acceptTransferModes(TransferMode.COPY)
            }
            event.consume()
        }

        root.setOnDragDropped { event ->
            val files = event.dragboard.files
            var success = false
            for (file in files) {
                val ext = file.name.substringAfterLast('.', "").lowercase()
                if (loaderRegistry.supportedExtensions.any { it == ".$ext" }) {
                    sceneManager.loadModel(file.absolutePath)
                    success = true
                }
            }
            event.isDropCompleted = success
            event.consume()
        }

        return root
    }
}
