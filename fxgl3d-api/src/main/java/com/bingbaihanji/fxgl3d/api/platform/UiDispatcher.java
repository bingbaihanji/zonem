package com.bingbaihanji.fxgl3d.api.platform;

/** 把任务派发回 UI 线程。gui 用 JavaFX Platform.runLater 实现。 */
public interface UiDispatcher {
    void post(Runnable task);

    boolean isUiThread();
}
