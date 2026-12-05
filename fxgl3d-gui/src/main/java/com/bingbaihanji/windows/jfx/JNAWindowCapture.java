package com.bingbaihanji.windows.jfx;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32Util;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinUser;
import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.awt.*;
import java.awt.image.BufferedImage;

public class JNAWindowCapture extends Application {

    private HWND targetHwnd;

    private volatile boolean capturing = false;

    // 固定窗口尺寸（保证拖动流畅）
    private static final int DISPLAY_WIDTH = 800;

    private static final int DISPLAY_HEIGHT = 600;

    /**
     * 根据窗口标题包含的字符串查找窗口（不区分大小写）
     */
    private HWND findWindowByTitle(String titlePart) {
        final HWND[] found = new HWND[1];
        User32.INSTANCE.EnumWindows(new WinUser.WNDENUMPROC() {

            @Override
            public boolean callback(HWND hwnd, Pointer arg) {
                char[] windowText = new char[512];
                User32.INSTANCE.GetWindowText(hwnd, windowText, 512);
                String wTitle = Native.toString(windowText);
                if (wTitle.toLowerCase().contains(titlePart.toLowerCase())) {
                    found[0] = hwnd;
                    return false; // 找到后停止枚举
                }
                return true;
            }
        }, null);
        return found[0];
    }

    /**
     * 截图方法：优先使用 GDI32Util（PrintWindow 方式，只捕获窗口自身内容），
     * 失败则回退到 Robot（屏幕截取，可能包含遮挡）。
     * 注意：不再调用 SetForegroundWindow，避免抢夺焦点。
     */
    private BufferedImage captureWindow(HWND hwnd) {
        if (hwnd == null || !User32.INSTANCE.IsWindow(hwnd)) {
            return null;
        }

        // 1. 尝试 GDI32Util.getScreenshot（内部使用 PrintWindow）
        BufferedImage image = GDI32Util.getScreenshot(hwnd);
        if (image != null && image.getWidth() > 0 && image.getHeight() > 0) {
            // 启发式检查是否全黑（可能截图失败）
            int sample = image.getRGB(0, 0);
            if ((sample & 0x00FFFFFF) != 0) { // 非纯黑
                return image;
            }
            // 如果全黑，尝试 Robot 方式
        }

        // 2. 回退：使用 Robot 截取窗口所在屏幕区域（不会激活窗口）
        try {
            RECT rect = new RECT();
            if (!User32.INSTANCE.GetWindowRect(hwnd, rect)) {
                return null;
            }
            int width = rect.right - rect.left;
            int height = rect.bottom - rect.top;
            if (width <= 0 || height <= 0) {
                return null;
            }

            Robot robot = new Robot();
            return robot.createScreenCapture(
                    new Rectangle(rect.left, rect.top, width, height)
            );
        } catch (AWTException e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * 将 ARGB 像素数组转换为 JavaFX Image（原始尺寸）
     * @param pixels  像素数组（长度 width * height）
     * @param width   图像宽度
     * @param height  图像高度
     * @return 生成的 Image，若数据无效则返回 null
     */
    private Image createImageFromPixels(int[] pixels, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0 || pixels.length != width * height) {
            return null;
        }
        WritableImage wi = new WritableImage(width, height);
        PixelWriter pw = wi.getPixelWriter();
        // 注意 scanlineStride 应等于 width（每行 int 个数）
        pw.setPixels(0, 0, width, height,
                PixelFormat.getIntArgbInstance(),
                pixels, 0, width);
        return wi;
    }

    @Override
    public void start(Stage primaryStage) {
        // 查找计算器窗口（支持中英文）
        targetHwnd = findWindowByTitle("计算器");
        if (targetHwnd == null) {
            targetHwnd = findWindowByTitle("Calculator");
        }
        if (targetHwnd == null) {
            System.err.println("未找到计算器窗口，请确认已打开！");
            Platform.exit();
            return;
        }
        System.out.println("找到窗口句柄: " + targetHwnd);

        // 创建固定尺寸的 Canvas
        Canvas canvas = new Canvas(DISPLAY_WIDTH, DISPLAY_HEIGHT);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.LIGHTGRAY);
        gc.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());

        StackPane root = new StackPane(canvas);
        Scene scene = new Scene(root, DISPLAY_WIDTH, DISPLAY_HEIGHT);
        primaryStage.setScene(scene);
        primaryStage.setTitle("计算器实时捕获");
        primaryStage.show();

        // 使用 AnimationTimer 驱动刷新（约 30 fps）
        AnimationTimer timer = new AnimationTimer() {

            private long lastUpdate = 0;

            private final long UPDATE_INTERVAL_NS = 33_000_000L; // 约 30 fps

            @Override
            public void handle(long now) {
                if (now - lastUpdate < UPDATE_INTERVAL_NS) {
                    return;
                }
                lastUpdate = now;

                // 检查窗口是否依然有效
                if (!User32.INSTANCE.IsWindow(targetHwnd)) {
                    System.err.println("窗口已关闭，停止捕获");
                    this.stop();
                    Platform.runLater(Platform::exit);
                    return;
                }

                // 防止并发截图
                if (capturing) {
                    return;
                }
                capturing = true;

                new Thread(() -> {
                    try {
                        BufferedImage buffered = captureWindow(targetHwnd);
                        if (buffered == null) {
                            return;
                        }
                        int w = buffered.getWidth();
                        int h = buffered.getHeight();
                        if (w == 0 || h == 0) {
                            return;
                        }

                        // 获取像素数组（ARGB）
                        int[] pixels = buffered.getRGB(0, 0, w, h, null, 0, w);

                        // 生成 JavaFX Image（原始尺寸）
                        Image fxImage = createImageFromPixels(pixels, w, h);
                        if (fxImage == null) {
                            return;
                        }

                        // 在 UI 线程更新 Canvas（拉伸填满固定区域）
                        Platform.runLater(() -> {
                            gc.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
                            // 拉伸绘制以铺满 Canvas
                            gc.drawImage(fxImage, 0, 0, canvas.getWidth(), canvas.getHeight());
                        });

                    } finally {
                        capturing = false;
                    }
                }).start();
            }
        };
        timer.start();

        // 窗口关闭时停止计时器
        primaryStage.setOnCloseRequest(e -> {
            timer.stop();
            Platform.exit();
        });
    }

    public static void main(String[] args) {
        launch(args);
    }
}