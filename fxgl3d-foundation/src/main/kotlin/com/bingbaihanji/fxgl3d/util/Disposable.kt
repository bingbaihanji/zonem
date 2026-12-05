package com.bingbaihanji.fxgl3d.util

/** GPU 资源生命周期标记，继承 AutoCloseable 以支持 try-with-resources */
interface Disposable : AutoCloseable {
    fun dispose()
    override fun close() = dispose()
}
