package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.api.platform.UiDispatcher
import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.util.EventBus
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong

/** 任务进度（0..1 单调不减），限频 ≤10Hz。message 为空串表示沿用上一条文案；background 同 [ProcessingStartedEvent]。 */
data class ProcessingProgressEvent(val fraction: Float, val message: String, val background: Boolean = false)

/** 任务开始。background=true 表示后台槽（LOD）任务。 */
data class ProcessingStartedEvent(val label: String, val background: Boolean = false)

/** 任务结束。 */
data class ProcessingFinishedEvent(
    val label: String,
    val outcome: Outcome,
    val error: String? = null,
    val background: Boolean = false,
) {
    enum class Outcome { SUCCESS, CANCELLED, ERROR }
}

/**
 * 长任务调度器。
 *  - 用户槽 [submit]：互斥，新提交自动取消上一个用户任务（taskVersion 语义）。
 *  - 后台槽 [submitBackground]：FIFO 独立队列（LOD 用），不被用户任务取消，可按句柄单独取消。
 *  进度经 EventBus 发 [ProcessingProgressEvent]；取消为协作式（signal.ensureActive 抛 InterruptedException）。
 */
object TaskRunner {

    private val logger = LoggerFactory.getLogger(TaskRunner::class.java)
    private val executor: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "FXGL3D-Processing").apply { isDaemon = true }
    }
    private val userVersion = AtomicLong(0)

    @Volatile
    private var userTask: Future<*>? = null
    private val backgroundTasks = ConcurrentHashMap<RunnerSignal, Future<*>>()

    /** UI 线程派发器（由 SceneManager 装配注入）；未注入时退化为当前线程执行。 */
    @Volatile
    private var uiDispatcher: UiDispatcher? = null

    /** 注入 UI 线程派发器。 */
    fun init(dispatcher: UiDispatcher) {
        uiDispatcher = dispatcher
    }

    /** 任务句柄：用于（后台）任务的定点取消。 */
    class TaskHandle internal constructor(private val cancelAction: () -> Unit) {
        fun cancel() = cancelAction()
    }

    /** 用户槽：提交前自动取消上一个用户任务。[block] 在后台线程执行。 */
    fun submit(label: String, block: (TaskSignal) -> Unit): TaskHandle {
        val token = userVersion.incrementAndGet()
        userTask?.cancel(true)
        val signal = RunnerSignal(alive = { token == userVersion.get() }, background = false)
        EventBus.publish(ProcessingStartedEvent(label, background = false))
        EventBus.publish(StatusMessageEvent(label))
        val future = executor.submit { runGuarded(label, signal, block, background = false) }
        userTask = future
        return TaskHandle { signal.invalidate(); future.cancel(true) }
    }

    /** 后台槽：FIFO，互不影响用户槽与其他后台任务。[block] 在后台线程执行。 */
    fun submitBackground(label: String, block: (TaskSignal) -> Unit): TaskHandle {
        val signal = RunnerSignal(alive = { true }, background = true)
        EventBus.publish(ProcessingStartedEvent(label, background = true))
        EventBus.publish(StatusMessageEvent(label))
        val future = executor.submit { runGuarded(label, signal, block, background = true) }
        backgroundTasks[signal] = future
        return TaskHandle { signal.invalidate(); future.cancel(true) }
    }

    /** 取消当前用户任务。 */
    fun cancelCurrent() {
        userVersion.incrementAndGet()
        userTask?.cancel(true)
        userTask = null
        EventBus.publish(StatusMessageEvent("已取消当前处理"))
    }

    /** 取消全部后台任务（clearAll 时调用）。 */
    fun cancelBackground() {
        backgroundTasks.keys.forEach { it.invalidate() }
        backgroundTasks.values.forEach { it.cancel(true) }
        backgroundTasks.clear()
    }

    /**
     * FX 线程回投：提交时与实际执行时各查一次信号活性，取消的任务不改场景。
     * 不放进 TaskSignal 接口——method/ 禁止依赖 JavaFX（Platform）。
     */
    fun runOnFx(signal: TaskSignal, action: () -> Unit) {
        try {
            signal.ensureActive()
        } catch (_: InterruptedException) {
            return
        }
        val dispatcher = uiDispatcher
        val task = Runnable {
            try {
                signal.ensureActive()
            } catch (_: InterruptedException) {
                return@Runnable
            }
            action()
        }
        if (dispatcher != null) dispatcher.post(task) else task.run()
    }

    private fun runGuarded(label: String, signal: RunnerSignal, block: (TaskSignal) -> Unit, background: Boolean) {
        try {
            block(signal)
            signal.flushRemaining()
            val outcome = if (signal.isInvalidated) {
                ProcessingFinishedEvent.Outcome.CANCELLED
            } else {
                ProcessingFinishedEvent.Outcome.SUCCESS
            }
            EventBus.publish(ProcessingFinishedEvent(label, outcome, background = background))
        } catch (_: InterruptedException) {
            signal.flushRemaining()
            EventBus.publish(
                ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.CANCELLED, background = background)
            )
            EventBus.publish(StatusMessageEvent("处理已取消"))
        } catch (e: Exception) {
            logger.error("Task '{}' failed: {}", label, e.message)
            EventBus.publish(
                ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.ERROR, e.message, background = background)
            )
            EventBus.publish(StatusMessageEvent("处理失败: ${e.message}"))
        } finally {
            backgroundTasks.remove(signal)
        }
    }

    /** 协作信号实现：失效判定 + 进度限频（10Hz）+ fraction 单调化。 */
    private class RunnerSignal(private val alive: () -> Boolean, private val background: Boolean) : TaskSignal {

        @Volatile
        var isInvalidated = false
            private set

        private val lock = Any()
        private var lastSentFraction = 0f
        private var lastEmitNs = 0L
        private var pending: Pair<Float, String>? = null

        fun invalidate() {
            synchronized(lock) { isInvalidated = true }
        }

        override fun ensureActive() {
            if (isInvalidated || !alive() || Thread.currentThread().isInterrupted) throw InterruptedException()
        }

        override fun onProgress(fraction: Float, message: String) {
            synchronized(lock) {
                // 单调化：只增不减；限频：间隔内只保留最新值
                val f = maxOf(fraction.coerceIn(0f, 1f), lastSentFraction)
                pending = f to message
                flush(force = f >= 1f)
            }
        }

        /** 任务结束时强制补发最后的进度值。 */
        fun flushRemaining() {
            synchronized(lock) { flush(force = true) }
        }

        private fun flush(force: Boolean) {
            val now = System.nanoTime()
            if (!force && now - lastEmitNs < 100_000_000L) return
            val (f, m) = pending ?: return
            pending = null
            lastEmitNs = now
            lastSentFraction = f
            EventBus.publish(ProcessingProgressEvent(f, m, background = background))
        }
    }
}
