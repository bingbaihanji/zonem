package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.Transform;

public interface ModelWriter {
    String getExtension();

    default void write(Model model, String path) {
        write(model, new Transform(), path);
    }

    void write(Model model, Transform transform, String path);
}
