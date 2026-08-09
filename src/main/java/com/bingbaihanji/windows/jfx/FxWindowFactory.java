package com.bingbaihanji.windows.jfx;

import com.bingbaihanji.windows.platform.DefaultWindowsStyle;
import com.bingbaihanji.windows.platform.WindowOperationResult;
import com.bingbaihanji.windows.platform.win32.Win32Api;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.IntByReference;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static net.bytebuddy.matcher.ElementMatchers.hasSuperType;
import static net.bytebuddy.matcher.ElementMatchers.named;

/**
 * JavaFX 窗口工厂，通过字节码插桩技术让所有 {@link javafx.stage.Window} 子类
 * 自动应用 {@link DefaultWindowsStyle}。
 *
 * <h3>用法一：程序化注册</h3>
 * <pre>{@code
 *   FxWindowFactory.register();
 * }</pre>
 *
 * <h3>用法二：JVM Agent</h3>
 * <pre>{@code
 *   java -javaagent:fxgl3d.jar --add-reads javafx.graphics=ALL-UNNAMED -jar fxgl3d.jar
 * }</pre>
 *
 * <h3>双路径策略</h3>
 * <ol>
 *   <li><b>字节码插桩</b> —— 通过 Agent 修改 Window 子类的 show()/showAndWait()，
 *       退出时反射调用 {@link #applyStyle(Window)}。需配合 <pre>--add-reads</pre> 或
 *       内部调用 {@code Instrumentation.redefineModule} 打通 JPMS 屏障。</li>
 *   <li><b>监听器兜底</b> —— 若插桩不可用，回退到
 *       {@link JavaFXWindowsTools#registerGlobalWindowStyle()}。</li>
 * </ol>
 *
 * @author bingbaihanji
 */
public final class FxWindowFactory {

    private static final Logger LOG = LoggerFactory.getLogger(FxWindowFactory.class);

    private static final int MAX_STYLE_ATTEMPTS = 8;

    private static final double STYLE_RETRY_DELAY_MILLIS = 50.0;

    private static final Set<Window> STYLED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static final Set<Window> STYLING = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static volatile boolean registered = false;

    private FxWindowFactory() {
        throw new AssertionError("utility class");
    }

    // ==================== 注册入口 ====================

    /**
     * JVM Agent 入口（-javaagent）。
     */
    public static void premain(String agentArgs, Instrumentation inst) {
        addModuleReads(inst);
        installTransformer(inst, false);
        LOG.info("FxWindowFactory agent installed via -javaagent (classes will be instrumented on load)");
    }

    /**
     * 程序化注册。尽可能使用字节码插桩，失败则回退到监听器模式。
     * 同时为已经显示的窗口补应用样式。
     */
    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;

        // 始终注册监听器兜底 —— 即使字节码插桩成功也保留，双保险
        JavaFXWindowsTools.registerGlobalWindowStyle();

        try {
            var inst = ByteBuddyAgent.install();
            addModuleReads(inst);
            installTransformer(inst, true);
            LOG.info("FxWindowFactory instrumentation active (bytecode + listener dual-path)");
        } catch (Exception e) {
            LOG.info("Bytecode agent unavailable ({}), listener-only mode", e.toString());
        }

        // 对已经显示的窗口补应用样式
        applyStyleToExistingWindows();
    }

    // ==================== 模块屏障打通 ====================

    /**
     * 让 javafx.graphics 模块能读取我们的无名模块，同时把获取原生句柄所需的
     * JavaFX 内部包导出/打开给本模块。
     */
    private static void addModuleReads(Instrumentation inst) {
        try {
            Module javafxGraphics = Window.class.getModule();
            Module ourModule = FxWindowFactory.class.getModule();
            if (javafxGraphics.isNamed() && javafxGraphics != ourModule) {
                Map<String, Set<Module>> javafxInternalPackages = Map.of(
                        "com.sun.javafx.stage", Set.of(ourModule),
                        "com.sun.javafx.tk", Set.of(ourModule),
                        "com.sun.javafx.tk.quantum", Set.of(ourModule),
                        "com.sun.glass.ui", Set.of(ourModule)
                );
                inst.redefineModule(
                        javafxGraphics,
                        Set.of(ourModule),   // extraReads
                        javafxInternalPackages,
                        javafxInternalPackages,
                        Set.of(),             // extraUses
                        Map.of()              // extraProvides
                );
                LOG.debug("Opened JavaFX internals to {}: {}", ourModule, javafxInternalPackages.keySet());
            }
        } catch (Exception e) {
            LOG.debug("Failed to open JavaFX internals: {}", e.toString());
        }
    }

    // ==================== ClassFileTransformer ====================

    private static void installTransformer(Instrumentation inst, boolean retransform) {
        new AgentBuilder.Default()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .type(hasSuperType(named("javafx.stage.Window")))
                .transform((builder, type, classLoader, module, pd) ->
                        builder.visit(Advice.to(WindowShowAdvice.class)
                                .on(named("show").or(named("showAndWait")))))
                .installOn(inst);

        if (retransform) {
            retransformLoadedClasses(inst);
        }
    }

    private static void retransformLoadedClasses(Instrumentation inst) {
        for (Class<?> clazz : inst.getAllLoadedClasses()) {
            if (!Window.class.isAssignableFrom(clazz)) {
                continue;
            }
            if (clazz.isInterface() || clazz.isSynthetic() || clazz.isAnonymousClass()) {
                continue;
            }
            try {
                if (inst.isModifiableClass(clazz)) {
                    inst.retransformClasses(clazz);
                }
            } catch (Exception ignored) {
                // 某些类可能无法 retransform
            }
        }
    }

    // ==================== 补应用已有窗口 ====================

    private static void applyStyleToExistingWindows() {
        try {
            Platform.runLater(() -> {
                for (Window window : Window.getWindows()) {
                    try {
                        applyStyle(window);
                    } catch (Exception e) {
                        LOG.debug("Failed to style existing window: {}", e.toString());
                    }
                }
            });
        } catch (IllegalStateException e) {
            // JavaFX toolkit 尚未初始化 —— register() 被过早调用
            LOG.debug("JavaFX toolkit not ready, skip existing-window styling");
        }
    }

    // ==================== 样式应用（供 WindowShowAdvice 反射调用） ====================

    /**
     * 对指定窗口应用默认样式。由 {@link WindowShowAdvice} 通过反射调用。
     *
     * @param window JavaFX 窗口
     */
    public static void applyStyle(Window window) {
        if (!isStylableWindow(window) || !window.isShowing() || STYLED.contains(window)) {
            return;
        }
        if (!STYLING.add(window)) {
            return;
        }
        LOG.debug("Window queued for styling: {}", window);

        try {
            Platform.runLater(() -> tryApplyStyle(window, 1));
        } catch (IllegalStateException e) {
            STYLING.remove(window);
            LOG.debug("JavaFX toolkit not ready, skip window styling for now: {}", window);
        }
    }

    private static void tryApplyStyle(Window window, int attempt) {
        if (window == null || !window.isShowing()) {
            STYLING.remove(window);
            return;
        }
        if (STYLED.contains(window)) {
            STYLING.remove(window);
            return;
        }

        try {
            WinDef.HWND hwnd = findByReflection(window);
            if (hwnd != null) {
                WindowOperationResult result = DefaultWindowsStyle.setDefaultWindowsStyle(hwnd);
                STYLED.add(window);
                STYLING.remove(window);
                if (result.isFailure()) {
                    LOG.warn("Default style partially failed for window: {}, hwnd={}, result={}",
                            window, hwndHex(hwnd), result);
                } else {
                    LOG.info("Default style applied to window: {}, hwnd={}, result={}",
                            window, hwndHex(hwnd), result);
                }
                return;
            }
        } catch (Exception e) {
            STYLING.remove(window);
            LOG.warn("Failed to apply window style: {}", e.getMessage());
            return;
        }

        if (attempt >= MAX_STYLE_ATTEMPTS) {
            STYLING.remove(window);
            LOG.warn("HWND not available after {} attempts for: {}", attempt, window);
            return;
        }

        PauseTransition retryDelay = new PauseTransition(Duration.millis(STYLE_RETRY_DELAY_MILLIS));
        retryDelay.setOnFinished(event -> tryApplyStyle(window, attempt + 1));
        retryDelay.play();
    }

    // ==================== HWND 获取工具 ====================

    /**
     * 通过反射从 JavaFX Window 内部获取原生句柄。
     */
    public static WinDef.HWND findByReflection(Window window) {
        try {
            Class<?> windowHelper = Class.forName("com.sun.javafx.stage.WindowHelper");
            Method getPeer = windowHelper.getMethod("getPeer", Window.class);
            Object peer = getPeer.invoke(null, window);
            if (peer == null) {
                return null;
            }
            Class<?> tkStage = Class.forName("com.sun.javafx.tk.TKStage");
            Method getRawHandle = tkStage.getMethod("getRawHandle");
            Object raw = getRawHandle.invoke(peer);
            WinDef.HWND rawHwnd = validHwndFromRawValue(raw, "TKStage.getRawHandle", window);
            if (rawHwnd != null) {
                return rawHwnd;
            }

            WinDef.HWND glassHwnd = findByGlassWindow(peer, window);
            if (glassHwnd != null) {
                return glassHwnd;
            }
        } catch (Throwable e) {
            LOG.debug("JavaFX internal HWND lookup failed for {}: {}", window, e.toString());
        }
        return findByEnumeration(window);
    }

    /**
     * 反射路径不可用时的兜底：枚举当前进程的顶层 Win32 窗口，
     * 用标题和窗口边界匹配 JavaFX Window。
     */
    public static WinDef.HWND findByEnumeration(Window window) {
        if (window == null) {
            return null;
        }

        int currentPid = Win32Api.Kernel32Api.INSTANCE.GetCurrentProcessId();
        String fxTitle = window instanceof Stage stage ? safe(stage.getTitle()) : "";
        int fxX = (int) Math.round(window.getX());
        int fxY = (int) Math.round(window.getY());
        int fxWidth = (int) Math.round(window.getWidth());
        int fxHeight = (int) Math.round(window.getHeight());

        final WinDef.HWND[] bestHwnd = new WinDef.HWND[1];
        final int[] bestScore = {Integer.MIN_VALUE};

        Win32Api.User32Api.INSTANCE.EnumWindows((hwnd, data) -> {
            if (hwnd == null || !Win32Api.User32Api.INSTANCE.IsWindowVisible(hwnd)) {
                return true;
            }

            IntByReference pidRef = new IntByReference();
            Win32Api.User32Api.INSTANCE.GetWindowThreadProcessId(hwnd, pidRef);
            if (pidRef.getValue() != currentPid) {
                return true;
            }

            String nativeTitle = getWindowText(hwnd);
            WinDef.RECT rect = new WinDef.RECT();
            Win32Api.User32Api.INSTANCE.GetWindowRect(hwnd, rect);

            int score = scoreWindowCandidate(fxTitle, fxX, fxY, fxWidth, fxHeight, nativeTitle, rect);
            if (score > bestScore[0]) {
                bestScore[0] = score;
                bestHwnd[0] = hwnd;
            }
            return true;
        }, null);

        if (bestScore[0] >= 100) {
            LOG.info("HWND found by Win32 enumeration for {} with score {}, hwnd={}",
                    window, bestScore[0], hwndHex(bestHwnd[0]));
            return bestHwnd[0];
        }
        LOG.debug("No matching Win32 HWND found for {} by enumeration; best score={}", window, bestScore[0]);
        return null;
    }

    private static int scoreWindowCandidate(String fxTitle,
                                            int fxX,
                                            int fxY,
                                            int fxWidth,
                                            int fxHeight,
                                            String nativeTitle,
                                            WinDef.RECT rect) {
        int score = 0;

        if (!fxTitle.isBlank()) {
            if (fxTitle.equals(nativeTitle)) {
                score += 1000;
            } else if (!nativeTitle.isBlank()
                    && (fxTitle.contains(nativeTitle) || nativeTitle.contains(fxTitle))) {
                score += 500;
            } else {
                score -= 200;
            }
        }

        int nativeWidth = rect.right - rect.left;
        int nativeHeight = rect.bottom - rect.top;
        if (fxWidth > 0 && fxHeight > 0 && nativeWidth > 0 && nativeHeight > 0) {
            int dx = Math.abs(rect.left - fxX);
            int dy = Math.abs(rect.top - fxY);
            int dw = Math.abs(nativeWidth - fxWidth);
            int dh = Math.abs(nativeHeight - fxHeight);

            if (dx <= 80 && dy <= 80) {
                score += 100;
            }
            if (dw <= 120 && dh <= 120) {
                score += 100;
            }
        }

        return score;
    }

    private static String getWindowText(WinDef.HWND hwnd) {
        int length = Win32Api.User32Api.INSTANCE.GetWindowTextLength(hwnd);
        if (length <= 0) {
            return "";
        }
        char[] buffer = new char[length + 1];
        int copied = Win32Api.User32Api.INSTANCE.GetWindowText(hwnd, buffer, buffer.length);
        return copied <= 0 ? "" : new String(buffer, 0, copied);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static WinDef.HWND findByGlassWindow(Object peer, Window fxWindow) {
        try {
            Method getPlatformWindow = peer.getClass().getMethod("getPlatformWindow");
            Object platformWindow = getPlatformWindow.invoke(peer);
            if (platformWindow == null) {
                return null;
            }

            Class<?> glassWindow = Class.forName("com.sun.glass.ui.Window");
            for (String methodName : new String[]{"getNativeWindow", "getNativeHandle", "getRawHandle"}) {
                Method method = glassWindow.getMethod(methodName);
                Object raw = method.invoke(platformWindow);
                WinDef.HWND hwnd = validHwndFromRawValue(raw, "GlassWindow." + methodName, fxWindow);
                if (hwnd != null) {
                    return hwnd;
                }
            }
        } catch (Throwable e) {
            LOG.debug("Glass Window HWND lookup failed for {}: {}", fxWindow, e.toString());
        }
        return null;
    }

    private static WinDef.HWND validHwndFromRawValue(Object raw, String source, Window window) {
        if (raw instanceof Long value) {
            return validHwndFromPointer(value, source, window);
        }
        if (raw instanceof Integer value) {
            return validHwndFromPointer(Integer.toUnsignedLong(value), source, window);
        }
        if (raw != null) {
            LOG.debug("Unsupported HWND value from {} for {}: {} ({})",
                    source, window, raw, raw.getClass().getName());
        }
        return null;
    }

    private static WinDef.HWND validHwndFromPointer(long value, String source, Window window) {
        WinDef.HWND hwnd = fromPointerValue(value);
        if (isValidHwnd(hwnd)) {
            LOG.debug("HWND found by {} for {}: {}", source, window, hwndHex(hwnd));
            return hwnd;
        }
        if (value != 0L) {
            LOG.debug("Ignoring invalid HWND from {} for {}: 0x{}",
                    source, window, Long.toUnsignedString(value, 16).toUpperCase());
        }
        return null;
    }

    private static boolean isValidHwnd(WinDef.HWND hwnd) {
        return hwnd != null && Win32Api.User32Api.INSTANCE.IsWindow(hwnd);
    }

    private static String hwndHex(WinDef.HWND hwnd) {
        if (hwnd == null) {
            return "";
        }
        long value = Pointer.nativeValue(hwnd.getPointer());
        return value == 0L ? "" : "0x" + Long.toUnsignedString(value, 16).toUpperCase();
    }

    static WinDef.HWND fromPointerValue(long value) {
        return value == 0L ? null : new WinDef.HWND(Pointer.createConstant(value));
    }

    private static boolean isStylableWindow(Window window) {
        return window instanceof Stage;
    }
}
