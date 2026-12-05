package com.bingbaihanji.fxgl3d.api.structure;

import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** 叠加层数据；网格/轴/包围盒开关在 RenderSettings.debug 中。 */
public final class OverlayData {
    private float gridCenterX;
    private float gridCenterZ;
    private float gridSize = 10f;
    private float gridStep = 1f;
    private long gridVersion;

    private final List<MeasurementData> measurements = new ArrayList<>();
    private final List<Vector3f> pendingPoints = new ArrayList<>();
    private @Nullable Vector3f previewPoint;
    private final List<SnapPointData> snapPoints = new ArrayList<>();

    private boolean showTrackball;
    private final Vector3f trackballCenter = new Vector3f();
    private float trackballRadius = 1f;

    public float getGridCenterX() { return gridCenterX; }
    public void setGridCenterX(float gridCenterX) { this.gridCenterX = gridCenterX; }
    public float getGridCenterZ() { return gridCenterZ; }
    public void setGridCenterZ(float gridCenterZ) { this.gridCenterZ = gridCenterZ; }
    public float getGridSize() { return gridSize; }
    public void setGridSize(float gridSize) { this.gridSize = gridSize; }
    public float getGridStep() { return gridStep; }
    public void setGridStep(float gridStep) { this.gridStep = gridStep; }
    public long getGridVersion() { return gridVersion; }
    public void setGridVersion(long gridVersion) { this.gridVersion = gridVersion; }

    public List<MeasurementData> getMeasurements() { return measurements; }
    public List<Vector3f> getPendingPoints() { return pendingPoints; }
    public @Nullable Vector3f getPreviewPoint() { return previewPoint; }
    public void setPreviewPoint(@Nullable Vector3f previewPoint) { this.previewPoint = previewPoint; }
    public List<SnapPointData> getSnapPoints() { return snapPoints; }

    public boolean isShowTrackball() { return showTrackball; }
    public void setShowTrackball(boolean showTrackball) { this.showTrackball = showTrackball; }
    public Vector3f getTrackballCenter() { return trackballCenter; }
    public float getTrackballRadius() { return trackballRadius; }
    public void setTrackballRadius(float trackballRadius) { this.trackballRadius = trackballRadius; }

    public void reset() {
        measurements.clear();
        pendingPoints.clear();
        previewPoint = null;
        snapPoints.clear();
    }
}
