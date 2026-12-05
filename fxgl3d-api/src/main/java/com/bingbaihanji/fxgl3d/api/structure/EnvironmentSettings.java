package com.bingbaihanji.fxgl3d.api.structure;

/** 天空盒快照；skyboxMode：0=程序化, 1=HDR 等距柱状投影。 */
public record EnvironmentSettings(
        boolean showSkybox,
        int skyboxMode) {

    public static EnvironmentSettings defaults() {
        return new EnvironmentSettings(false, 0);
    }

    public Builder toBuilder() {
        return new Builder().showSkybox(showSkybox).skyboxMode(skyboxMode);
    }

    public static final class Builder {
        private boolean showSkybox;
        private int skyboxMode;

        public Builder showSkybox(boolean v) { this.showSkybox = v; return this; }
        public Builder skyboxMode(int v) { this.skyboxMode = v; return this; }
        public EnvironmentSettings build() {
            return new EnvironmentSettings(showSkybox, skyboxMode);
        }
    }
}
