package com.bingbaihanji.windows.platform;

import com.bingbaihanji.windows.platform.win32.NativeWindowsTools;
import com.sun.jna.platform.win32.WinDef;

import java.util.List;

/**
 *
 * @author bingbaihanji
 * @date 2026-06-22 14:56:07
 * @description //TODO
 */
public final class DefaultWindowsStyle {

    private DefaultWindowsStyle() {
        throw new AssertionError("utility class");
    }

    // 个人风格样式配置
    public static WindowOperationResult setDefaultWindowsStyle(WinDef.HWND hwnd) {
        WindowOperationResult darkMode = NativeWindowsTools.setWindowDarkMode(hwnd, false);
        WindowOperationResult shadow = NativeWindowsTools.enableWindowShadow(hwnd, true);
        WindowOperationResult backdrop =
                NativeWindowsTools.setSystemStageStyle(hwnd, WindowBackdropType.TRANSIENT_WINDOW);
        WindowOperationResult corner =
                NativeWindowsTools.setWindowCornerPreference(hwnd, WindowCornerPreference.ROUND_SMALL);
        // #FBAA48
        WindowOperationResult border = NativeWindowsTools.setWindowBorderColor(hwnd, 0x0048AAFB);
        WindowOperationResult caption = NativeWindowsTools.setWindowCaptionColor(hwnd, 0x00514933);
        WindowOperationResult text = NativeWindowsTools.setWindowTextColor(hwnd, 0x00B95C91);
        WindowOperationResult alpha = NativeWindowsTools.setWindowAlpha(hwnd, 0.98f);

        return WindowOperationResult.combine("setDefaultWindowsStyle", List.of(
                darkMode,
                shadow,
                backdrop,
                corner,
                border,
                caption,
                text,
                alpha
        ));
    }

}
