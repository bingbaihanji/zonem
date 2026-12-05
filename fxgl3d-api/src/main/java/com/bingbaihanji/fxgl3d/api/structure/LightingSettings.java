package com.bingbaihanji.fxgl3d.api.structure;

/** 光照强度快照。 */
public record LightingSettings(
        float ambientStrength,
        float emissiveIntensity) {

    public static LightingSettings defaults() {
        return new LightingSettings(0.65f, 0.25f);
    }

    public Builder toBuilder() {
        return new Builder()
                .ambientStrength(ambientStrength).emissiveIntensity(emissiveIntensity);
    }

    public static final class Builder {
        private float ambientStrength = 0.65f;
        private float emissiveIntensity = 0.25f;

        public Builder ambientStrength(float v) { this.ambientStrength = v; return this; }
        public Builder emissiveIntensity(float v) { this.emissiveIntensity = v; return this; }
        public LightingSettings build() {
            return new LightingSettings(ambientStrength, emissiveIntensity);
        }
    }
}
