package com.bingbaihanji.windows.jfx;

import javafx.collections.ListChangeListener;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

/**
 * JavaFX 窗口工具，在窗口显示时自动获取原生窗口句柄并应用默认样式。
 * <p>
 * 用法：在 JavaFX Application 启动后尽早调用 {@link #registerGlobalWindowStyle()}
 * <pre>{@code
 *   public void start(Stage primaryStage) {
 *       JavaFXWindowsTools.registerGlobalWindowStyle();
 *       // ... 创建并显示窗口
 *   }
 * }</pre>
 * 之后所有新显示的窗口（包括弹窗、设置、关于等）都会自动应用样式。
 *
 * @author bingbaihanji
 */
public final class JavaFXWindowsTools {

    private static final Logger LOG = LoggerFactory.getLogger(JavaFXWindowsTools.class);

    private static final Set<Window> TRACKED_WINDOWS = new HashSet<>();

    private static volatile boolean registered = false;

    private JavaFXWindowsTools() {
        throw new AssertionError("utility class");
    }

    /**
     * 注册全局窗口样式监听。此后打开的所有 Stage 都会自动调用
     * {@link #applyStyleOnShown(Window)}，仅需调用一次。
     * <p>
     * 该方法通过监听 {@link Window#getWindows()} 列表变化来捕获新显示的窗口，
     * 无需轮询，性能开销极低。
     */
    public static synchronized void registerGlobalWindowStyle() {
        if (registered) {
            return;
        }
        registered = true;

        // Window.getWindows() 记录的是已显示窗口；列表变化通知发生时 WINDOW_SHOWN
        // 事件可能已经发出，所以 added 窗口需要立即尝试应用样式。
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                if (change.wasAdded()) {
                    for (Window window : change.getAddedSubList()) {
                        applyStyleOnShown(window);
                    }
                }
            }
        });

        for (Window window : Window.getWindows()) {
            applyStyleOnShown(window);
        }
    }

    /**
     * 为给定的窗口设置在窗口显示后延迟应用样式的逻辑。
     * 使用 {@code addEventHandler} 而非 {@code setOnShown}，
     * 避免覆盖用户已绑定的 onShown 处理器。
     */
    public static void applyStyleOnShown(Window window) {
        if (!(window instanceof Stage) || TRACKED_WINDOWS.contains(window)) {
            return;
        }
        TRACKED_WINDOWS.add(window);

        window.addEventHandler(WindowEvent.WINDOW_SHOWN, event -> {
            LOG.debug("WINDOW_SHOWN fired, queuing style for: {}", window);
            FxWindowFactory.applyStyle(window);
        });

        if (window.isShowing()) {
            FxWindowFactory.applyStyle(window);
        }
    }
}
