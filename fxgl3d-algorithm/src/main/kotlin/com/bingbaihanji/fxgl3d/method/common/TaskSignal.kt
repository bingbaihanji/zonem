package com.bingbaihanji.fxgl3d.method.common

/**
 * 长任务协作信号：进度上报 + 取消检查。
 * 算法层唯一依赖的进度/取消抽象——本接口及其所在包不得引入 JavaFX/OpenGL 类型。
 */
interface TaskSignal {

    /**
     * 上报进度。[fraction] ∈ [0,1]，应单调不减（实现方会再做单调化保护）；
     * [message] 为当前阶段文案（空串表示不变）。预计 >1s 的循环建议每 10~100 次迭代调用一次。
     */
    fun onProgress(fraction: Float, message: String = "")

    /** 取消检查：任务失效时抛 [InterruptedException]。任何预计 >1s 的循环内须定期调用。 */
    fun ensureActive()

    companion object {
        /** 空实现：不报进度、永不取消。供独立调用（工具入口/测试/无需取消的短任务）使用。 */
        val NONE: TaskSignal = object : TaskSignal {
            override fun onProgress(fraction: Float, message: String) {}
            override fun ensureActive() {}
        }
    }
}
