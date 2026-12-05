package com.bingbaihanji.fxgl3d.api.structure;

/** 雾效快照；fogMode：0=关闭, 1=指数雾, 2=高度雾。 */
public record FogSettings(
        int fogMode,
        float fogDensity,
        float fogHeightFalloff) {

    public static FogSettings defaults() {
        return new FogSettings(0, 0.05f, 0.01f);
    }

    public Builder toBuilder() {
        return new Builder()
                .fogMode(fogMode).fogDensity(fogDensity).fogHeightFalloff(fogHeightFalloff);
    }

    public static final class Builder {
        private int fogMode;
        private float fogDensity = 0.05f;
        private float fogHeightFalloff = 0.01f;

        public Builder fogMode(int v) { this.fogMode = v; return this; }
        public Builder fogDensity(float v) { this.fogDensity = v; return this; }
        public Builder fogHeightFalloff(float v) { this.fogHeightFalloff = v; return this; }
        public FogSettings build() {
            return new FogSettings(fogMode, fogDensity, fogHeightFalloff);
        }
    }
}
