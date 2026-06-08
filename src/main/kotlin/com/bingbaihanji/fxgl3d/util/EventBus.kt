package com.bingbaihanji.fxgl3d.util

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass

/** 类型安全的事件总线，基于发布/订阅模式 */
object EventBus {
    @PublishedApi
    internal val subscribers = ConcurrentHashMap<KClass<*>, CopyOnWriteArrayList<(Any) -> Unit>>()

    /** 订阅指定类型的事件 */
    inline fun <reified T : Any> subscribe(noinline handler: (T) -> Unit) {
        subscribers.getOrPut(T::class) { CopyOnWriteArrayList() }
            .add(handler as (Any) -> Unit)
    }

    /** 取消订阅指定类型的事件 */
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
