package com.bingbaihanji.zonem.gui.settings

import com.bingbaihanji.zonem.api.structure.ColorSettings
import com.bingbaihanji.zonem.api.structure.DebugSettings
import com.bingbaihanji.zonem.api.structure.EnvironmentSettings
import com.bingbaihanji.zonem.api.structure.FogSettings
import com.bingbaihanji.zonem.api.structure.LightingSettings
import com.bingbaihanji.zonem.api.structure.PipelineSettings
import com.bingbaihanji.zonem.api.structure.PostProcessSettings
import com.bingbaihanji.zonem.api.structure.RenderSettings
import com.bingbaihanji.zonem.api.structure.Rgba
import javafx.scene.paint.Color

/**
 * JavaFX [RenderConfig] → api [RenderSettings] 的临时桥接（M8 随 gui 迁移）。
 * core 只读取 SettingsStore 里的纯数据快照。
 */
object RenderSettingsMapper {
    fun map(cfg: RenderConfig): RenderSettings = RenderSettings(
        DebugSettings(
            cfg.showWireframe,
            cfg.showNormals,
            cfg.showBoundingBox,
            cfg.showGrid,
            cfg.showCoordinateAxes,
            cfg.showMeasurements,
            cfg.showTrackball,
            cfg.pointSize,
            cfg.normalLength,
            cfg.showPointCloud,
        ),
        PipelineSettings(
            cfg.usePBR,
            cfg.postProcessing,
            cfg.msaaSamples,
            cfg.showTexture,
            cfg.cullFace,
            cfg.occlusionCulling,
            cfg.lodEnabled,
            cfg.lodDistances,
            cfg.clipPlaneEnabled,
            cfg.clipNormalX,
            cfg.clipNormalY,
            cfg.clipNormalZ,
            cfg.clipOffset,
            // 桌面侧暂未暴露材质模式：保持 DEFAULT / 未设置 matcap 路径
            0,
            null,
        ),
        ColorSettings(
            rgba(cfg.backgroundColor),
            rgba(cfg.baseColor),
            rgba(cfg.fogColor),
        ),
        LightingSettings(
            cfg.ambientStrength,
            cfg.emissiveIntensity,
        ),
        FogSettings(
            cfg.fogMode,
            cfg.fogDensity,
            cfg.fogHeightFalloff,
        ),
        PostProcessSettings(
            cfg.ssaoEnabled,
            cfg.ssaoSamples,
            cfg.ssaoRadius,
            cfg.ssaoIntensity,
            cfg.ssrEnabled,
            cfg.ssrMaxDistance,
            cfg.ssrStepSize,
            cfg.ssrThickness,
            cfg.ssrMaxSteps,
            cfg.ssrFadeEdge,
            cfg.bloomEnabled,
            cfg.bloomThreshold,
            cfg.bloomIntensity,
            cfg.fxaaEnabled,
            cfg.tonemapEnabled,
        ),
        EnvironmentSettings(
            cfg.showSkybox,
            cfg.skyboxMode,
        ),
    )

    private fun rgba(color: Color): Rgba =
        Rgba(color.red.toFloat(), color.green.toFloat(), color.blue.toFloat(), color.opacity.toFloat())
}
