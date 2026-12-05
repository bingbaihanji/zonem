package com.bingbaihanji.fxgl3d.api.draw;

/** 非 GL 线程向渲染线程提交任务的队列。 */
public interface GpuTaskQueue {
    void enqueue(Runnable task);
}
