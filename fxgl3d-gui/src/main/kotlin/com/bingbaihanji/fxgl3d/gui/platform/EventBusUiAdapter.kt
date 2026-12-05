package com.bingbaihanji.fxgl3d.gui.platform

import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.application.Platform
import java.util.concurrent.atomic.AtomicBoolean

/** EventBus 的 JavaFX 线程适配层：保证订阅回调在 JavaFX Application Thread 执行 */
object EventBusUiAdapter {

    /** 订阅指定类型的事件（回调保证在 JavaFX Application Thread 执行）。 */
    inline fun <reified T : Any> subscribeUI(noinline handler: (T) -> Unit): EventBus.Subscription {
        val active = AtomicBoolean(true)
        val subscription = EventBus.subscribe<T> { event ->
            Platform.runLater {
                if (active.get()) handler(event)
            }
        }
        return EventBus.Subscription {
            active.set(false)
            subscription.close()
        }
    }
}
