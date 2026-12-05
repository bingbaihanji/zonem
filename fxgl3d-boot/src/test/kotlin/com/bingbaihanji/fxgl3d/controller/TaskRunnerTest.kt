package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.util.EventBus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class TaskRunnerTest {

    private val subs = mutableListOf<EventBus.Subscription>()

    @AfterEach
    fun tearDown() {
        TaskRunner.cancelCurrent()
        TaskRunner.cancelBackground()
        subs.forEach { it.close() }
        subs.clear()
    }

    private inline fun <reified T : Any> listen(noinline handler: (T) -> Unit) {
        subs.add(EventBus.subscribe(handler))
    }

    /** 轮询等待满足条件的事件，超时返回 null。 */
    private fun <T> await(timeoutMs: Long = 5_000, cond: () -> T?): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            cond()?.let { return it }
            Thread.sleep(10)
        }
        return cond() ?: fail("等待事件超时（${timeoutMs}ms）")
    }

    @Test
    fun `cancelCurrent 使运行中任务抛 InterruptedException 并发 CANCELLED`() {
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        val started = CountDownLatch(1)
        TaskRunner.submit("cancel-me") { signal ->
            started.countDown()
            while (true) { signal.ensureActive(); Thread.sleep(10) }
        }
        assertTrue(started.await(2, TimeUnit.SECONDS), "任务未启动")
        TaskRunner.cancelCurrent()
        val ev = await { finished.firstOrNull { it.label == "cancel-me" } }
        assertEquals(ProcessingFinishedEvent.Outcome.CANCELLED, ev.outcome)
    }

    @Test
    fun `新 submit 自动取消旧用户任务`() {
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        val firstStarted = CountDownLatch(1)
        TaskRunner.submit("first") { signal ->
            firstStarted.countDown()
            while (true) { signal.ensureActive(); Thread.sleep(10) }
        }
        assertTrue(firstStarted.await(2, TimeUnit.SECONDS))
        TaskRunner.submit("second") { }   // 立即完成
        val firstEv = await { finished.firstOrNull { it.label == "first" } }
        val secondEv = await { finished.firstOrNull { it.label == "second" } }
        assertEquals(ProcessingFinishedEvent.Outcome.CANCELLED, firstEv.outcome)
        assertEquals(ProcessingFinishedEvent.Outcome.SUCCESS, secondEv.outcome)
    }

    @Test
    fun `后台任务不被用户任务取消`() {
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        val bgDone = AtomicBoolean(false)
        val bgStarted = CountDownLatch(1)
        TaskRunner.submitBackground("bg-task") { signal ->
            bgStarted.countDown()
            while (true) { signal.ensureActive(); Thread.sleep(10) }
            bgDone.set(true)
        }
        assertTrue(bgStarted.await(2, TimeUnit.SECONDS))
        TaskRunner.submit("user-task") { }
        await { finished.firstOrNull { it.label == "user-task" } }   // 用户任务完成
        assertEquals(false, bgDone.get(), "后台任务不应被用户任务取消")
        assertTrue(finished.none { it.label == "bg-task" }, "后台任务不应提前结束")
        // 清场
        TaskRunner.cancelBackground()
        val bgEv = await { finished.firstOrNull { it.label == "bg-task" } }
        assertEquals(ProcessingFinishedEvent.Outcome.CANCELLED, bgEv.outcome)
    }

    @Test
    fun `cancelBackground 取消全部后台任务`() {
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        val started = CountDownLatch(2)
        repeat(2) { i ->
            TaskRunner.submitBackground("bg-$i") { signal ->
                started.countDown()
                while (true) { signal.ensureActive(); Thread.sleep(10) }
            }
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        TaskRunner.cancelBackground()
        val ev0 = await { finished.firstOrNull { it.label == "bg-0" } }
        val ev1 = await { finished.firstOrNull { it.label == "bg-1" } }
        assertEquals(ProcessingFinishedEvent.Outcome.CANCELLED, ev0.outcome)
        assertEquals(ProcessingFinishedEvent.Outcome.CANCELLED, ev1.outcome)
    }

    @Test
    fun `progress 事件单调限频且最终为 1`() {
        val progress = CopyOnWriteArrayList<ProcessingProgressEvent>()
        listen<ProcessingProgressEvent> { progress.add(it) }
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        val startNs = System.nanoTime()
        TaskRunner.submit("progress") { signal ->
            for (i in 0..1000) signal.onProgress(i / 1000f, "步 $i")
        }
        await { finished.firstOrNull { it.label == "progress" } }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000
        assertTrue(progress.isNotEmpty(), "应收到进度事件")
        // 单调不减且在 [0,1]
        for (i in 1 until progress.size) {
            assertTrue(progress[i].fraction >= progress[i - 1].fraction, "fraction 应单调不减")
        }
        progress.forEach { assertTrue(it.fraction in 0f..1f, "fraction 越界: ${it.fraction}") }
        // 限频：事件数不超过 时间/100ms + 2
        assertTrue(progress.size <= elapsedMs / 100 + 2, "进度事件过多: ${progress.size} 个 / ${elapsedMs}ms")
        // 最终值补发为 1
        assertEquals(1f, progress.last().fraction)
    }

    @Test
    fun `block 异常发 ERROR 且附 message`() {
        val finished = CopyOnWriteArrayList<ProcessingFinishedEvent>()
        listen<ProcessingFinishedEvent> { finished.add(it) }
        TaskRunner.submit("boom") { throw IllegalStateException("kaboom") }
        val ev = await { finished.firstOrNull { it.label == "boom" } }
        assertEquals(ProcessingFinishedEvent.Outcome.ERROR, ev.outcome)
        assertTrue(ev.error!!.contains("kaboom"), "error 应包含原始 message: ${ev.error}")
    }

    @Test
    fun `runOnFx 在取消后不执行 action`() {
        val signalRef = AtomicReference<com.bingbaihanji.fxgl3d.method.common.TaskSignal>()
        val started = CountDownLatch(1)
        TaskRunner.submit("hold") { signal ->
            signalRef.set(signal)
            started.countDown()
            while (true) { signal.ensureActive(); Thread.sleep(10) }
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        TaskRunner.cancelCurrent()
        // 等任务确实收到取消
        Thread.sleep(100)
        val executed = AtomicBoolean(false)
        TaskRunner.runOnFx(signalRef.get()) { executed.set(true) }
        // 再等一拍确认 action 未被排上 FX 队列执行
        Thread.sleep(300)
        assertEquals(false, executed.get(), "取消后 runOnFx 不应执行 action")
    }
}
