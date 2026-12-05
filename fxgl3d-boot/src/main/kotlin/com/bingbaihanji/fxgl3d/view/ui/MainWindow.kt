package com.bingbaihanji.fxgl3d.view.ui

import com.bingbaihanji.fxgl3d.api.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.api.loader.ModelWriterRegistry
import com.bingbaihanji.fxgl3d.bridge.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.bridge.JavaFxUiDispatcher
import com.bingbaihanji.fxgl3d.controller.ArcballCamera
import com.bingbaihanji.fxgl3d.controller.LoadErrorEvent
import com.bingbaihanji.fxgl3d.controller.SceneManager
import com.bingbaihanji.fxgl3d.controller.SettingsStore
import com.bingbaihanji.fxgl3d.controller.ShowNormalsRequestedEvent
import com.bingbaihanji.fxgl3d.loader.createApiLoaderRegistry
import com.bingbaihanji.fxgl3d.util.Config
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import com.bingbaihanji.fxgl3d.view.renderer.Renderer
import com.bingbaihanji.fxgl3d.view.ui.menu.MainMenuBar
import com.bingbaihanji.fxgl3d.view.ui.panels.*
import com.bingbaihanji.fxgl3d.view.ui.toolbar.MainToolBar
import com.bingbaihanji.fxgl3d.view.ui.viewport.ViewportPanel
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
    private val loaderRegistry: LoaderRegistry = createApiLoaderRegistry(),
) {
    private val logger = LoggerFactory.getLogger(MainWindow::class.java)
    val camera = ArcballCamera.also { it.init() }

    /** core 渲染设置快照仓库（UI 配置经 Config 桥接写入） */
    private val settings = SettingsStore().also { Config.init(it) }

    /** 临时装配：M5 迁出 draw-opengl 后换成 OpenGlRenderer。 */
    private val renderer = Renderer()

    private val writerRegistry = ModelWriterRegistry()

    val sceneManager = SceneManager.also {
        it.init(loaderRegistry, writerRegistry, camera, renderer, JavaFxUiDispatcher(), settings)
    }
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private val disposables = mutableListOf<Disposable>()

    fun build(): BorderPane {
        val root = BorderPane()

        root.top = VBox(
            MainMenuBar(stage, sceneManager),
            MainToolBar(stage, sceneManager),
        )

        val statusBar = StatusBar(sceneManager)
        disposables += statusBar
        val viewportPanel = ViewportPanel(sceneManager, camera, statusBar)
        disposables += viewportPanel

        val leftPanel = SceneTreePanel(sceneManager)
        disposables += leftPanel

        val propertyPanel = PropertyPanel()
        val materialPanel = MaterialPanel(sceneManager)
        val animationPanel = AnimationPanel(sceneManager)
        val transformPanel = TransformPanel(sceneManager)
        disposables += listOf(propertyPanel, materialPanel, animationPanel, transformPanel)

        val rightPanel = VBox(
            propertyPanel,
            materialPanel,
            animationPanel,
            transformPanel,
        ).apply {
            maxWidth = 240.0
            val clipRect = Rectangle()
            clipRect.widthProperty().bind(widthProperty())
            clipRect.heightProperty().bind(heightProperty())
            clip = clipRect
        }

        // SplitPane 像素级同步分割，消除 BorderPane 的布局滞后
        val splitPane = SplitPane(leftPanel, viewportPanel, rightPanel).apply {
            setDividerPositions(0.3, 0.5)  // 左右面板 maxWidth 封顶，剩余全给视口
        }
        root.center = splitPane

        statusBar.styleClass.add("status-bar")
        root.bottom = statusBar

        // Set style classes for CSS targeting
        leftPanel.styleClass.add("scene-tree")
        rightPanel.styleClass.addAll("right-panel", "property-panel")

        subscriptions += EventBusUiAdapter.subscribeUI<LoadErrorEvent> { event ->
            logger.error("Failed to load: {} - {}", event.path, event.message)
            Alert(Alert.AlertType.ERROR, "Failed to load: ${event.path}\n${event.message}").apply {
                dialogPane.stylesheets.add(DarkTheme.CSS)
            }.showAndWait()
        }
        subscriptions += EventBusUiAdapter.subscribeUI<ShowNormalsRequestedEvent> {
            Config.showNormalsProperty.set(true)
        }

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            logger.error("Unhandled exception: {}", e.message, e)
            Alert(Alert.AlertType.ERROR, "Unexpected error: ${e.message}").apply {
                dialogPane.stylesheets.add(DarkTheme.CSS)
            }.showAndWait()
        }

        stage.setOnCloseRequest {
            subscriptions.forEach { it.close() }
            subscriptions.clear()
            disposables.forEach { it.dispose() }
            disposables.clear()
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
