package com.bingbaihanji.zonem.api.loader;

import java.util.List;

public interface ModelLoader {
    List<String> getExtensions();

    LoadedModel load(String path);

    ModelInfo probe(String path);
}
