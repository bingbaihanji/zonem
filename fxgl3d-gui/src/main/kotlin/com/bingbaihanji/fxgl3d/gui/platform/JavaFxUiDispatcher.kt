package com.bingbaihanji.fxgl3d.gui.platform

import com.bingbaihanji.fxgl3d.api.platform.UiDispatcher
import javafx.application.Platform

/** UiDispatcher 的 JavaFX 实现：把任务回投到 JavaFX Application Thread。 */
class JavaFxUiDispatcher : UiDispatcher {
    override fun post(task: Runnable) {
        Platform.runLater(task)
    }

    override fun isUiThread(): Boolean = Platform.isFxApplicationThread()
}
