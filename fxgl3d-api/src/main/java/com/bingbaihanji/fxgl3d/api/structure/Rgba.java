package com.bingbaihanji.fxgl3d.api.structure;

public record Rgba(float r, float g, float b, float a) {
    public static final Rgba WHITE = new Rgba(1f, 1f, 1f, 1f);
    public static final Rgba BLACK = new Rgba(0f, 0f, 0f, 1f);
}
