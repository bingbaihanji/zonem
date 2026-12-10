package com.bingbaihanji.zonem.api.structure;

/** 调试可视化开关快照。 */
public record DebugSettings(
        boolean showWireframe,
        boolean showNormals,
        boolean showBoundingBox,
        boolean showGrid,
        boolean showCoordinateAxes,
        boolean showMeasurements,
        boolean showTrackball,
        float pointSize,
        float normalLength,
        boolean showPointCloud) {

    public static DebugSettings defaults() {
        return new DebugSettings(false, false, false, true, false, true, true, 0.8f, 0.1f, false);
    }

    public Builder toBuilder() {
        return new Builder()
                .showWireframe(showWireframe).showNormals(showNormals)
                .showBoundingBox(showBoundingBox).showGrid(showGrid)
                .showCoordinateAxes(showCoordinateAxes).showMeasurements(showMeasurements)
                .showTrackball(showTrackball).pointSize(pointSize).normalLength(normalLength)
                .showPointCloud(showPointCloud);
    }

    public static final class Builder {
        private boolean showWireframe;
        private boolean showNormals;
        private boolean showBoundingBox;
        private boolean showGrid = true;
        private boolean showCoordinateAxes;
        private boolean showMeasurements = true;
        private boolean showTrackball = true;
        private float pointSize = 0.8f;
        private float normalLength = 0.1f;
        private boolean showPointCloud;

        public Builder showWireframe(boolean v) { this.showWireframe = v; return this; }
        public Builder showNormals(boolean v) { this.showNormals = v; return this; }
        public Builder showBoundingBox(boolean v) { this.showBoundingBox = v; return this; }
        public Builder showGrid(boolean v) { this.showGrid = v; return this; }
        public Builder showCoordinateAxes(boolean v) { this.showCoordinateAxes = v; return this; }
        public Builder showMeasurements(boolean v) { this.showMeasurements = v; return this; }
        public Builder showTrackball(boolean v) { this.showTrackball = v; return this; }
        public Builder pointSize(float v) { this.pointSize = v; return this; }
        public Builder normalLength(float v) { this.normalLength = v; return this; }
        public Builder showPointCloud(boolean v) { this.showPointCloud = v; return this; }
        public DebugSettings build() {
            return new DebugSettings(showWireframe, showNormals, showBoundingBox, showGrid,
                    showCoordinateAxes, showMeasurements, showTrackball, pointSize, normalLength,
                    showPointCloud);
        }
    }
}
