package com.bingbaihanji.fxgl3d.api.loader;

public class UnsupportedFormatException extends RuntimeException {
    public UnsupportedFormatException(String extension) {
        super("Unsupported format: " + extension);
    }
}
