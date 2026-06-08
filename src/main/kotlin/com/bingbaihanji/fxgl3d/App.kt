package com.bingbaihanji.fxgl3d

import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.ui.MainWindow
import javafx.application.Application
import javafx.scene.Scene
import javafx.stage.Stage

/** 应用程序入口，启动 JavaFX 窗口并初始化主界面。 */
class App : Application() {
    override fun start(stage: Stage) {
        stage.title = "FXGL3D 模型查看器"
        stage.width = 1280.0
        stage.height = 800.0

        val registry = LoaderRegistry.createWithDefaults()
        val mainWindow = MainWindow(stage, registry)
        val root = mainWindow.build()
        val scene = Scene(root)

        stage.scene = scene
        stage.show()
    }
}

fun main(args: Array<String>) {
    Application.launch(App::class.java, *args)
}
