package com.bingbaihanji.fxgl3d.api.structure;

/** 渲染管线开关与参数快照。 */
public record PipelineSettings(
        boolean usePBR,
        boolean postProcessing,
        int msaaSamples,
        boolean showTexture,
        boolean cullFace,
        boolean occlusionCulling,
        boolean lodEnabled,
        float[] lodDistances,
        boolean clipPlaneEnabled,
        float clipNormalX,
        float clipNormalY,
        float clipNormalZ,
        float clipOffset) {

    public static PipelineSettings defaults() {
        return new PipelineSettings(true, true, 4, true, true, true, false,
                new float[]{15f, 30f, 60f}, false, 0f, -1f, 0f, 0f);
    }

    public Builder toBuilder() {
        return new Builder()
                .usePBR(usePBR).postProcessing(postProcessing).msaaSamples(msaaSamples)
                .showTexture(showTexture).cullFace(cullFace).occlusionCulling(occlusionCulling)
                .lodEnabled(lodEnabled).lodDistances(lodDistances)
                .clipPlaneEnabled(clipPlaneEnabled).clipNormalX(clipNormalX)
                .clipNormalY(clipNormalY).clipNormalZ(clipNormalZ).clipOffset(clipOffset);
    }

    public static final class Builder {
        private boolean usePBR = true;
        private boolean postProcessing = true;
        private int msaaSamples = 4;
        private boolean showTexture = true;
        private boolean cullFace = true;
        private boolean occlusionCulling = true;
        private boolean lodEnabled;
        private float[] lodDistances = {15f, 30f, 60f};
        private boolean clipPlaneEnabled;
        private float clipNormalX;
        private float clipNormalY = -1f;
        private float clipNormalZ;
        private float clipOffset;

        public Builder usePBR(boolean v) { this.usePBR = v; return this; }
        public Builder postProcessing(boolean v) { this.postProcessing = v; return this; }
        public Builder msaaSamples(int v) { this.msaaSamples = v; return this; }
        public Builder showTexture(boolean v) { this.showTexture = v; return this; }
        public Builder cullFace(boolean v) { this.cullFace = v; return this; }
        public Builder occlusionCulling(boolean v) { this.occlusionCulling = v; return this; }
        public Builder lodEnabled(boolean v) { this.lodEnabled = v; return this; }
        public Builder lodDistances(float[] v) { this.lodDistances = v; return this; }
        public Builder clipPlaneEnabled(boolean v) { this.clipPlaneEnabled = v; return this; }
        public Builder clipNormalX(float v) { this.clipNormalX = v; return this; }
        public Builder clipNormalY(float v) { this.clipNormalY = v; return this; }
        public Builder clipNormalZ(float v) { this.clipNormalZ = v; return this; }
        public Builder clipOffset(float v) { this.clipOffset = v; return this; }
        public PipelineSettings build() {
            return new PipelineSettings(usePBR, postProcessing, msaaSamples, showTexture,
                    cullFace, occlusionCulling, lodEnabled, lodDistances, clipPlaneEnabled,
                    clipNormalX, clipNormalY, clipNormalZ, clipOffset);
        }
    }
}
