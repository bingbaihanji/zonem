package com.bingbaihanji.zonem.api.loader;

import com.bingbaihanji.zonem.model.Model;
import com.bingbaihanji.zonem.model.Transform;

public interface ModelWriter {
    String getExtension();

    default void write(Model model, String path) {
        write(model, new Transform(), path);
    }

    void write(Model model, Transform transform, String path);
}
