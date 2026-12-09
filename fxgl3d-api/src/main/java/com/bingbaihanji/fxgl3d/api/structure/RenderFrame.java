package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** 每帧渲染快照；GL 线程构建并同步消费，列表与 item 由 core 复用。 */
public final class RenderFrame {
    private final Matrix4f viewMatrix = new Matrix4f();
    private final Matrix4f projectionMatrix = new Matrix4f();
    private int viewportWidth;
    private int viewportHeight;

    private final Vector3f cameraPosition = new Vector3f();
    private final Vector3f cameraTarget = new Vector3f();
    private final Vector3f cameraForward = new Vector3f(0f, 0f, -1f);
    private final Vector3f cameraUp = new Vector3f(0f, 1f, 0f);
    private final Vector3f cameraRight = new Vector3f(1f, 0f, 0f);
    private float cameraNear = 0.1f;
    private float cameraFar = 1000f;
    private float cameraFov = 60f;
    private float targetDistance = 5f;
    private boolean orthographic;

    private Rgba ambientColor = Rgba.WHITE;
    private final List<DirectionalLightData> directionalLights = new ArrayList<>();
    private final List<PointLightData> pointLights = new ArrayList<>();

    private final List<RenderItem> items = new ArrayList<>();
    private int selectedPickId = -1;
    private int selectedPartPickId = -1;
    private boolean suppressOutline;
    private final OverlayData overlay = new OverlayData();
    private RenderSettings settings = RenderSettings.defaults();
    private long frameTimeNanos;

    public Matrix4f getViewMatrix() { return viewMatrix; }
    public Matrix4f getProjectionMatrix() { return projectionMatrix; }
    public int getViewportWidth() { return viewportWidth; }
    public void setViewportWidth(int w) { this.viewportWidth = w; }
    public int getViewportHeight() { return viewportHeight; }
    public void setViewportHeight(int h) { this.viewportHeight = h; }

    public Vector3f getCameraPosition() { return cameraPosition; }
    public Vector3f getCameraTarget() { return cameraTarget; }
    public Vector3f getCameraForward() { return cameraForward; }
    public Vector3f getCameraUp() { return cameraUp; }
    public Vector3f getCameraRight() { return cameraRight; }
    public float getCameraNear() { return cameraNear; }
    public void setCameraNear(float v) { this.cameraNear = v; }
    public float getCameraFar() { return cameraFar; }
    public void setCameraFar(float v) { this.cameraFar = v; }
    public float getCameraFov() { return cameraFov; }
    public void setCameraFov(float v) { this.cameraFov = v; }
    public float getTargetDistance() { return targetDistance; }
    public void setTargetDistance(float v) { this.targetDistance = v; }
    public boolean isOrthographic() { return orthographic; }
    public void setOrthographic(boolean v) { this.orthographic = v; }

    public Rgba getAmbientColor() { return ambientColor; }
    public void setAmbientColor(Rgba c) { this.ambientColor = c; }
    public List<DirectionalLightData> getDirectionalLights() { return directionalLights; }
    public List<PointLightData> getPointLights() { return pointLights; }

    public List<RenderItem> getItems() { return items; }
    public int getSelectedPickId() { return selectedPickId; }
    public void setSelectedPickId(int id) { this.selectedPickId = id; }
    public int getSelectedPartPickId() { return selectedPartPickId; }
    public void setSelectedPartPickId(int id) { this.selectedPartPickId = id; }
    public boolean isSuppressOutline() { return suppressOutline; }
    public void setSuppressOutline(boolean v) { this.suppressOutline = v; }

    public OverlayData getOverlay() { return overlay; }
    public RenderSettings getSettings() { return settings; }
    public void setSettings(RenderSettings settings) { this.settings = settings; }
    public long getFrameTimeNanos() { return frameTimeNanos; }
    public void setFrameTimeNanos(long v) { this.frameTimeNanos = v; }

    /** 每帧开头由 core 调用；保留 item 对象但清空可见列表。 */
    public void resetFrame() {
        items.clear();
        directionalLights.clear();
        pointLights.clear();
        selectedPickId = -1;
        selectedPartPickId = -1;
        suppressOutline = false;
        overlay.reset();
    }
}
