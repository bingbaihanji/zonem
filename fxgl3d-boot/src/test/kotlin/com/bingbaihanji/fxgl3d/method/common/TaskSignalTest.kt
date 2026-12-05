package com.bingbaihanji.fxgl3d.method.common

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class TaskSignalTest {

    @Test
    fun `NONE 不抛出且可重复调用`() {
        TaskSignal.NONE.ensureActive()
        TaskSignal.NONE.onProgress(0.5f, "x")
        TaskSignal.NONE.ensureActive()   // 永不取消
    }

    @Test
    fun `自定义信号透传 fraction 与 message`() {
        val received = mutableListOf<Pair<Float, String>>()
        val sig = object : TaskSignal {
            override fun onProgress(fraction: Float, message: String) { received.add(fraction to message) }
            override fun ensureActive() {}
        }
        sig.onProgress(0.25f, "阶段A")
        sig.onProgress(0.5f, "阶段B")
        assertEquals(listOf(0.25f to "阶段A", 0.5f to "阶段B"), received)
    }
}
