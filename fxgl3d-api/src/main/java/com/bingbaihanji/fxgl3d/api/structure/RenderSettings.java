package com.bingbaihanji.fxgl3d.api.structure;

/** 一帧渲染设置的根快照，按组拆分且不可变。 */
public record RenderSettings(
        DebugSettings debug,
        PipelineSettings pipeline,
        ColorSettings colors,
        LightingSettings lighting,
        FogSettings fog,
        PostProcessSettings postProcess,
        EnvironmentSettings environment) {

    public static RenderSettings defaults() {
        return new RenderSettings(
                DebugSettings.defaults(),
                PipelineSettings.defaults(),
                ColorSettings.defaults(),
                LightingSettings.defaults(),
                FogSettings.defaults(),
                PostProcessSettings.defaults(),
                EnvironmentSettings.defaults());
    }

    public RenderSettings withDebug(DebugSettings debug) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withPipeline(PipelineSettings pipeline) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withColors(ColorSettings colors) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withLighting(LightingSettings lighting) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withFog(FogSettings fog) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withPostProcess(PostProcessSettings postProcess) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
    public RenderSettings withEnvironment(EnvironmentSettings environment) {
        return new RenderSettings(debug, pipeline, colors, lighting, fog, postProcess, environment);
    }
}
