package com.bingbaihanji.fxgl3d

import com.bingbaihanji.fxgl3d.core.ArcballCamera
import com.bingbaihanji.fxgl3d.core.SceneManager
import com.bingbaihanji.fxgl3d.core.SettingsStore
import com.bingbaihanji.fxgl3d.draw.opengl.OpenGlRenderer
import com.bingbaihanji.fxgl3d.gui.MainWindow
import com.bingbaihanji.fxgl3d.gui.platform.JavaFxUiDispatcher
import com.bingbaihanji.fxgl3d.gui.settings.Config
import com.bingbaihanji.fxgl3d.loader.LoaderRegistryFactory
import com.bingbaihanji.fxgl3d.loader.WriterRegistryFactory
import com.bingbaihanji.windows.jfx.FxWindowFactory
import javafx.application.Application
import javafx.scene.Scene
import javafx.stage.Stage

/** 应用程序入口，启动 JavaFX 窗口并初始化主界面。 */
class App : Application() {
    override fun start(stage: Stage) {
        FxWindowFactory.register()

        stage.title = "FXGL3D 模型查看器"
        stage.width = 1280.0
        stage.height = 800.0
        stage.minWidth = 800.0
        stage.minHeight = 500.0
        stage.icons.add(javafx.scene.image.Image(javaClass.getResourceAsStream("/icon/logo.png")))

        // 组合根：加载器/写出器/相机/渲染器/设置/UI 调度器在此装配，UI 不再自行初始化 core
        val loaderRegistry = LoaderRegistryFactory.create()
        val writerRegistry = WriterRegistryFactory.create()
        val camera = ArcballCamera.also { it.init() }
        val renderer = OpenGlRenderer()
        val settings = SettingsStore()
        val dispatcher = JavaFxUiDispatcher()
        Config.init(settings)
        SceneManager.init(loaderRegistry, writerRegistry, camera, renderer, dispatcher, settings)

        val mainWindow = MainWindow(stage)
        val root = mainWindow.build()
        val scene = Scene(root)
        scene.stylesheets.add(javaClass.getResource("/styles/dark-theme.css")?.toExternalForm())

        stage.scene = scene
        stage.show()
    }
}


fun main(args: Array<String>) {
    System.setProperty("prism.dirtyopts", "true")  // 禁用脏位图优化。 禁用脏区域优化会导致 JavaFX 重新渲染整个场景，从而可能提高质量，但会影响性能。
    // d3d  Direct3D 仅限 Windows, Windows平台性能最优的硬件加速后端
    // es2  OpenGL ES 2.0	 跨平台（Windows/macOS/Linux等）
    // metal Metal macOS平台专用的高性能硬件加速后端
    // sw	Software Rendering	 纯CPU软件渲染的兜底方案
    System.setProperty("prism.order", "d3d,sw") // 优先硬件加速，失败后回退到软件渲染（推荐）
    System.setProperty("prism.allowhidpi", "false") //不允许 JavaFX 在高 DPI 显示器上启用高分辨率渲染
    System.setProperty("prism.forceGPU", "true") // 强制gpu
    System.setProperty("prism.verbose", "true") //  JavaFX 提供了调试模式，可以输出更详细的日志
    System.setProperty("prism.renderquality", "base") // # 控制渲染质量，设置为 best 可以提高渲染的质量，进而改善抗锯齿效果 [low medium high best]
    System.setProperty("prism.vsync", "true") // # 开启垂直同步，可减少画面撕裂 设置true可以 让帧数比显示器频率更高
    Application.launch(App::class.java, *args)
}

