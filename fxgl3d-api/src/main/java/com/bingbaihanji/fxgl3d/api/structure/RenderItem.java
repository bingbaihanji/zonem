package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** 一个可见 SceneObject 的渲染快照；GL 线程独占、按对象复用。 */
public final class RenderItem {
    private String itemKey = "";
    private int pickId = -1;
    private boolean visible = true;
    private boolean transparent;
    private boolean materialOverride;

    private final Matrix4f modelMatrix = new Matrix4f();
    private final Vector3f worldPosition = new Vector3f();
    private float scaleX = 1f;

    private Bounds3 bounds = Bounds3.empty();
    private float boundingRadius = 1f;
    private final Vector3f modelCenter = new Vector3f();

    private final List<RenderSubMesh> subMeshes = new ArrayList<>();
    private int subMeshCount;

    public String getItemKey() { return itemKey; }
    public void setItemKey(String itemKey) { this.itemKey = itemKey; }
    public int getPickId() { return pickId; }
    public void setPickId(int pickId) { this.pickId = pickId; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean visible) { this.visible = visible; }
    public boolean isTransparent() { return transparent; }
    public void setTransparent(boolean transparent) { this.transparent = transparent; }
    public boolean isMaterialOverride() { return materialOverride; }
    public void setMaterialOverride(boolean materialOverride) { this.materialOverride = materialOverride; }

    public Matrix4f getModelMatrix() { return modelMatrix; }
    public Vector3f getWorldPosition() { return worldPosition; }
    public float getScaleX() { return scaleX; }
    public void setScaleX(float scaleX) { this.scaleX = scaleX; }

    public Bounds3 getBounds() { return bounds; }
    public void setBounds(Bounds3 bounds) { this.bounds = bounds; }
    public float getBoundingRadius() { return boundingRadius; }
    public void setBoundingRadius(float boundingRadius) { this.boundingRadius = boundingRadius; }
    public Vector3f getModelCenter() { return modelCenter; }

    /** core 按 meshIndex 获取/复用子网格槽位。 */
    public RenderSubMesh getOrCreateSubMesh(int index) {
        while (subMeshes.size() <= index) {
            subMeshes.add(new RenderSubMesh());
        }
        return subMeshes.get(index);
    }

    public void setSubMeshCount(int count) { this.subMeshCount = count; }
    public int getSubMeshCount() { return subMeshCount; }
    public RenderSubMesh getSubMesh(int index) { return subMeshes.get(index); }
}
