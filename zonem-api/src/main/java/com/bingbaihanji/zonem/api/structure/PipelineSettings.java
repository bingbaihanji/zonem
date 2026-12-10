package com.bingbaihanji.zonem.api.structure;

import org.jspecify.annotations.Nullable;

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
        float clipOffset,
        /** 全局材质模式：0=DEFAULT，1=X_RAY，2=MATCAP。 */
        int materialMode,
        /** MATCAP 模式使用的贴图路径；null 表示未设置。 */
        @Nullable String matcapTexturePath) {

    public static PipelineSettings defaults() {
        return new PipelineSettings(true, true, 4, true, true, true, false,
                new float[]{15f, 30f, 60f}, false, 0f, -1f, 0f, 0f, 0, null);
    }

    /** 兼容旧 13 参数调用：材质模式保持 DEFAULT、matcap 路径为空。 */
    public PipelineSettings(boolean usePBR, boolean postProcessing, int msaaSamples,
                            boolean showTexture, boolean cullFace, boolean occlusionCulling,
                            boolean lodEnabled, float[] lodDistances, boolean clipPlaneEnabled,
                            float clipNormalX, float clipNormalY, float clipNormalZ, float clipOffset) {
        this(usePBR, postProcessing, msaaSamples, showTexture, cullFace, occlusionCulling,
                lodEnabled, lodDistances, clipPlaneEnabled, clipNormalX, clipNormalY, clipNormalZ,
                clipOffset, 0, null);
    }

    public Builder toBuilder() {
        return new Builder()
                .usePBR(usePBR).postProcessing(postProcessing).msaaSamples(msaaSamples)
                .showTexture(showTexture).cullFace(cullFace).occlusionCulling(occlusionCulling)
                .lodEnabled(lodEnabled).lodDistances(lodDistances)
                .clipPlaneEnabled(clipPlaneEnabled).clipNormalX(clipNormalX)
                .clipNormalY(clipNormalY).clipNormalZ(clipNormalZ).clipOffset(clipOffset)
                .materialMode(materialMode).matcapTexturePath(matcapTexturePath);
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
        private int materialMode = 0;
        private @Nullable String matcapTexturePath = null;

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
        public Builder materialMode(int v) { this.materialMode = v; return this; }
        public Builder matcapTexturePath(@Nullable String v) { this.matcapTexturePath = v; return this; }
        public PipelineSettings build() {
            return new PipelineSettings(usePBR, postProcessing, msaaSamples, showTexture,
                    cullFace, occlusionCulling, lodEnabled, lodDistances, clipPlaneEnabled,
                    clipNormalX, clipNormalY, clipNormalZ, clipOffset,
                    materialMode, matcapTexturePath);
        }
    }
}
