package com.bingbaihanji.fxgl3d.api.structure;

/** 后处理（SSAO / SSR / Bloom / FXAA / Tonemap）快照。 */
public record PostProcessSettings(
        boolean ssaoEnabled,
        int ssaoSamples,
        float ssaoRadius,
        float ssaoIntensity,
        boolean ssrEnabled,
        float ssrMaxDistance,
        float ssrStepSize,
        float ssrThickness,
        int ssrMaxSteps,
        float ssrFadeEdge,
        boolean bloomEnabled,
        float bloomThreshold,
        float bloomIntensity,
        boolean fxaaEnabled,
        boolean tonemapEnabled) {

    public static PostProcessSettings defaults() {
        return new PostProcessSettings(false, 16, 1.5f, 1f,
                false, 50f, 0.5f, 0.5f, 64, 0.1f,
                false, 1f, 0.5f, true, true);
    }

    public Builder toBuilder() {
        return new Builder()
                .ssaoEnabled(ssaoEnabled).ssaoSamples(ssaoSamples)
                .ssaoRadius(ssaoRadius).ssaoIntensity(ssaoIntensity)
                .ssrEnabled(ssrEnabled).ssrMaxDistance(ssrMaxDistance)
                .ssrStepSize(ssrStepSize).ssrThickness(ssrThickness)
                .ssrMaxSteps(ssrMaxSteps).ssrFadeEdge(ssrFadeEdge)
                .bloomEnabled(bloomEnabled).bloomThreshold(bloomThreshold)
                .bloomIntensity(bloomIntensity).fxaaEnabled(fxaaEnabled)
                .tonemapEnabled(tonemapEnabled);
    }

    public static final class Builder {
        private boolean ssaoEnabled;
        private int ssaoSamples = 16;
        private float ssaoRadius = 1.5f;
        private float ssaoIntensity = 1f;
        private boolean ssrEnabled;
        private float ssrMaxDistance = 50f;
        private float ssrStepSize = 0.5f;
        private float ssrThickness = 0.5f;
        private int ssrMaxSteps = 64;
        private float ssrFadeEdge = 0.1f;
        private boolean bloomEnabled;
        private float bloomThreshold = 1f;
        private float bloomIntensity = 0.5f;
        private boolean fxaaEnabled = true;
        private boolean tonemapEnabled = true;

        public Builder ssaoEnabled(boolean v) { this.ssaoEnabled = v; return this; }
        public Builder ssaoSamples(int v) { this.ssaoSamples = v; return this; }
        public Builder ssaoRadius(float v) { this.ssaoRadius = v; return this; }
        public Builder ssaoIntensity(float v) { this.ssaoIntensity = v; return this; }
        public Builder ssrEnabled(boolean v) { this.ssrEnabled = v; return this; }
        public Builder ssrMaxDistance(float v) { this.ssrMaxDistance = v; return this; }
        public Builder ssrStepSize(float v) { this.ssrStepSize = v; return this; }
        public Builder ssrThickness(float v) { this.ssrThickness = v; return this; }
        public Builder ssrMaxSteps(int v) { this.ssrMaxSteps = v; return this; }
        public Builder ssrFadeEdge(float v) { this.ssrFadeEdge = v; return this; }
        public Builder bloomEnabled(boolean v) { this.bloomEnabled = v; return this; }
        public Builder bloomThreshold(float v) { this.bloomThreshold = v; return this; }
        public Builder bloomIntensity(float v) { this.bloomIntensity = v; return this; }
        public Builder fxaaEnabled(boolean v) { this.fxaaEnabled = v; return this; }
        public Builder tonemapEnabled(boolean v) { this.tonemapEnabled = v; return this; }
        public PostProcessSettings build() {
            return new PostProcessSettings(ssaoEnabled, ssaoSamples, ssaoRadius, ssaoIntensity,
                    ssrEnabled, ssrMaxDistance, ssrStepSize, ssrThickness, ssrMaxSteps, ssrFadeEdge,
                    bloomEnabled, bloomThreshold, bloomIntensity, fxaaEnabled, tonemapEnabled);
        }
    }
}
