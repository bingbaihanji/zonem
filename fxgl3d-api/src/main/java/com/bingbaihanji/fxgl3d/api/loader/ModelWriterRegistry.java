package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.Transform;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ModelWriterRegistry {
    private final Map<String, ModelWriter> writers = new HashMap<>();

    public void register(ModelWriter writer) {
        writers.put(normalize(writer.getExtension()), writer);
    }

    public List<String> getSupportedExtensions() {
        return new ArrayList<>(writers.keySet());
    }

    public void write(Model model, Transform transform, String path) {
        String name = new java.io.File(path).getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        ModelWriter writer = writers.get(normalize(ext));
        if (writer == null) throw new UnsupportedFormatException(ext);
        writer.write(model, transform, path);
    }

    private String normalize(String ext) {
        String lower = ext.toLowerCase();
        return lower.startsWith(".") ? lower : "." + lower;
    }
}
