package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.api.draw.RenderSettings
import java.util.concurrent.atomic.AtomicReference

/**
 * 渲染设置的线程安全快照仓库。
 * UI 线程写入不可变 [RenderSettings]，GL 线程每帧读取当前快照，不依赖 JavaFX。
 */
class SettingsStore {
    private val ref = AtomicReference(RenderSettings.defaults())

    /** UI 侧的自动旋转状态（RenderSettings 未覆盖，M4 暂存 core）。 */
    @Volatile
    var autoRotate: Boolean = false

    /** 自动旋转速度 */
    @Volatile
    var autoRotateSpeed: Float = 0.005f

    fun current(): RenderSettings = ref.get()

    fun set(settings: RenderSettings) {
        ref.set(settings)
    }

    /** CAS 原子更新：并发写入时以最新快照为基础重试。 */
    fun update(block: (RenderSettings) -> RenderSettings) {
        while (true) {
            val prev = ref.get()
            val next = block(prev)
            if (ref.compareAndSet(prev, next)) return
        }
    }
}
