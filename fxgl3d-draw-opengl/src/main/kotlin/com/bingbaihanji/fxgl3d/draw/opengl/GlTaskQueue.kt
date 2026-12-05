package com.bingbaihanji.fxgl3d.draw.opengl

import com.bingbaihanji.fxgl3d.api.draw.GpuTaskQueue
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * GL 线程任务队列，实现 [GpuTaskQueue] 契约。所有 OpenGL 创建/删除/热重载操作必须在渲染线程执行。
 * 非 GL 线程（如 JavaFX、InputHandler）通过 [submit] 提交任务，
 * 渲染循环每帧调用 [processPending] 执行积压任务。
 */
object GlTaskQueue : GpuTaskQueue {
    private val queue = ConcurrentLinkedQueue<Runnable>()

    /** 提交任务到 GL 线程执行（可从任意线程调用）。 */
    fun submit(task: Runnable) {
        queue.add(task)
    }

    /** [GpuTaskQueue] 契约入口，等价于 [submit]。 */
    override fun enqueue(task: Runnable) = submit(task)

    /** 执行所有积压的 GL 任务（必须在 GL 线程调用）。 */
    fun processPending() {
        while (true) {
            val task = queue.poll() ?: break
            try {
                task.run()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    val pendingCount: Int get() = queue.size
}
