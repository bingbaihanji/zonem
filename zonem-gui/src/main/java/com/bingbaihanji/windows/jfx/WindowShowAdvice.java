package com.bingbaihanji.windows.jfx;

import javafx.stage.Window;
import net.bytebuddy.asm.Advice;

/**
 * ByteBuddy {@link Advice}，内联到 {@link Window} 子类的 {@code show()} / {@code showAndWait()}
 * 方法退出点，通过反射调用 {@link FxWindowFactory#applyStyle(Window)}。
 *
 * <p>由于本类字节码会被复制到 JDK 模块（javafx.graphics）内的类中，
 * 所有对应用类的访问均走反射以绕过 JPMS 模块边界。
 * 模块可读性由 {@link FxWindowFactory#premain} / {@link FxWindowFactory#register}
 * 中调用的 {@code Instrumentation.redefineModule} 提供。</p>
 *
 * @author bingbaihanji
 */
public final class WindowShowAdvice {

    private WindowShowAdvice() {
        throw new AssertionError("advice class");
    }

    @Advice.OnMethodExit
    public static void afterShow(@Advice.This Window window) {
        try {
            ClassLoader sysLoader = ClassLoader.getSystemClassLoader();
            Class<?> factoryClass = Class.forName(
                    "com.bingbaihanji.windows.jfx.FxWindowFactory",
                    false,
                    sysLoader
            );
            java.lang.reflect.Method applyMethod = factoryClass.getMethod("applyStyle", Window.class);
            applyMethod.invoke(null, window);
        } catch (Exception e) {
            // 打印到 stderr —— 此时运行在 JDK 模块空间内，SLF4J 不一定可达
            System.err.println("[FxWindowFactory] Failed to apply style via advice: " + e);
        }
    }
}
