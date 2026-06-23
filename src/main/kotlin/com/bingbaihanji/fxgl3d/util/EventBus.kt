package com.bingbaihanji.fxgl3d.util

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.reflect.KClass

/** 类型安全的事件总线，基于发布/订阅模式 */
object EventBus {
    @PublishedApi
    internal val subscribers = ConcurrentHashMap<KClass<*>, CopyOnWriteArrayList<(Any) -> Unit>>()

    fun interface Subscription : AutoCloseable {
        override fun close()
    }

    /** 订阅指定类型的事件（回调在发布线程执行，非 UI 安全）。 */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified T : Any> subscribe(noinline handler: (T) -> Unit): Subscription {
        val wrapped = handler as (Any) -> Unit
        subscribers.getOrPut(T::class) { CopyOnWriteArrayList() }.add(wrapped)
        return Subscription { subscribers[T::class]?.remove(wrapped) }
    }

    /** 订阅指定类型的事件（回调保证在 JavaFX Application Thread 执行）。 */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified T : Any> subscribeUI(noinline handler: (T) -> Unit): Subscription {
        val active = AtomicBoolean(true)
        val uiHandler: (Any) -> Unit = { event ->
            javafx.application.Platform.runLater {
                if (active.get()) handler(event as T)
            }
        }
        subscribers.getOrPut(T::class) { CopyOnWriteArrayList() }.add(uiHandler)
        return Subscription {
            active.set(false)
            subscribers[T::class]?.remove(uiHandler)
        }
    }

    /** 取消订阅指定类型的事件 */
    @Suppress("UNCHECKED_CAST")
    inline fun <reified T : Any> unsubscribe(noinline handler: (T) -> Unit) {
        subscribers[T::class]?.remove(handler as (Any) -> Unit)
    }

    /** 发布事件，通知所有订阅者 */
    fun publish(event: Any) {
        subscribers[event::class]?.forEach { it(event) }
    }

    /** 清除所有订阅 */
    fun clear() = subscribers.clear()
}
