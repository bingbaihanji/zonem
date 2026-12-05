package com.bingbaihanji.fxgl3d.api.structure;

/** 渲染颜色快照。 */
public record ColorSettings(
        Rgba backgroundColor,
        Rgba baseColor,
        Rgba fogColor) {

    public static ColorSettings defaults() {
        return new ColorSettings(
                new Rgba(0.2f, 0.2f, 0.25f, 1f),
                Rgba.WHITE,
                new Rgba(0.5f, 0.6f, 0.7f, 1f));
    }

    public Builder toBuilder() {
        return new Builder()
                .backgroundColor(backgroundColor).baseColor(baseColor).fogColor(fogColor);
    }

    public static final class Builder {
        private Rgba backgroundColor = new Rgba(0.2f, 0.2f, 0.25f, 1f);
        private Rgba baseColor = Rgba.WHITE;
        private Rgba fogColor = new Rgba(0.5f, 0.6f, 0.7f, 1f);

        public Builder backgroundColor(Rgba v) { this.backgroundColor = v; return this; }
        public Builder baseColor(Rgba v) { this.baseColor = v; return this; }
        public Builder fogColor(Rgba v) { this.fogColor = v; return this; }
        public ColorSettings build() {
            return new ColorSettings(backgroundColor, baseColor, fogColor);
        }
    }
}
