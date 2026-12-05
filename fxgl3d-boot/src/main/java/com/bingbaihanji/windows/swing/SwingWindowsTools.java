package com.bingbaihanji.windows.swing;


import com.bingbaihanji.windows.platform.DefaultWindowsStyle;
import com.bingbaihanji.windows.platform.win32.NativeWindowsTools;
import com.sun.jna.platform.win32.WinDef;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowEvent;

/**
 * Swing 窗口工具，通过 {@code Unsafe} 反射获取原生窗口句柄，并为所有窗口统一应用样式。
 *
 * @author bingbaihanji
 */
public final class SwingWindowsTools {


    private SwingWindowsTools() {
        throw new AssertionError("utility class");
    }


    /**
     * 注册全局窗口样式——此后打开的所有窗口（弹窗、设置、关于等）
     * 都会自动应用
     * <p>
     * 应在任意窗口创建前调用，仅需调用一次。
     */
    public static void registerGlobalWindowStyle() {
        Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
            if (event instanceof WindowEvent && event.getID() == WindowEvent.WINDOW_OPENED) {
                SwingUtilities.invokeLater(() -> {
                    WinDef.HWND hwnd = NativeWindowsTools.getForegroundWindow();
                    if (hwnd != null) {
                        DefaultWindowsStyle.setDefaultWindowsStyle(hwnd);
                    }
                });
            }
        }, AWTEvent.WINDOW_EVENT_MASK);
    }


}
