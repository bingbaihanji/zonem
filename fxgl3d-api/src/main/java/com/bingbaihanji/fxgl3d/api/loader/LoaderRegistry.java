package com.bingbaihanji.fxgl3d.api.loader;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 扩展名到加载器的通用注册表，不包含任何具体 loader。 */
public class LoaderRegistry {
    private final Map<String, ModelLoader> loaders = new HashMap<>();

    public void register(ModelLoader loader) {
        for (String ext : loader.getExtensions()) {
            loaders.put(normalize(ext), loader);
        }
    }

    public LoadedModel load(String path) {
        return loaderFor(path).load(path);
    }

    public ModelInfo probe(String path) {
        return loaderFor(path).probe(path);
    }

    public List<String> getSupportedExtensions() {
        return new ArrayList<>(loaders.keySet());
    }

    public ModelLoader getLoader(String ext) {
        return loaders.get(normalize(ext));
    }

    private ModelLoader loaderFor(String path) {
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        ModelLoader loader = loaders.get(normalize(ext));
        if (loader == null) {
            throw new UnsupportedFormatException(ext.toLowerCase());
        }
        return loader;
    }

    private String normalize(String ext) {
        String lower = ext.toLowerCase();
        return lower.startsWith(".") ? lower : "." + lower;
    }
}
