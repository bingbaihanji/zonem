package com.bingbaihanji.fxgl3d.api.loader;

import com.bingbaihanji.fxgl3d.model.AnimationClip;
import com.bingbaihanji.fxgl3d.model.Model;
import com.bingbaihanji.fxgl3d.model.SkinningData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** 加载结果：模型 + 动画/蒙皮/骨骼映射，替代 GltfLoader 的 lastAnimations 等 side-channel。 */
public record LoadedModel(
        Model model,
        List<AnimationClip> animations,
        @Nullable SkinningData skinningData,
        Map<String, String> boneToNode) {

    public static LoadedModel of(Model model) {
        return new LoadedModel(model, List.of(), null, Map.of());
    }
}
