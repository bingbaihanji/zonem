package com.bingbaihanji.fxgl3d.util

import javafx.scene.paint.Color

/** 渲染配置数据结构，控制各渲染开关和参数 */
data class RenderConfig(
    var showWireframe: Boolean = false,
    var showNormals: Boolean = false,
    var showCoordinateAxes: Boolean = false,
    var showBoundingBox: Boolean = false,
    var showGrid: Boolean = true,
    var cullFace: Boolean = true,
    var showTexture: Boolean = true,
    var backgroundColor: Color = Color.color(0.2, 0.2, 0.25),
    var baseColor: Color = Color.WHITE,
    var ambientStrength: Float = 0.6f,
    var emissiveColor: Color = Color.BLACK,
    var emissiveIntensity: Float = 0.0f,
    var normalLength: Float = 0.1f,
    var rotationSensitivity: Float = 1.0f,
    var autoRotate: Boolean = false,
    var autoRotateSpeed: Float = 0.005f,
    var pointSize: Float = 3.0f,
    var usePBR: Boolean = false,
    var postProcessing: Boolean = false,
    // SSAO
    var ssaoEnabled: Boolean = true,
    var ssaoSamples: Int = 16,
    var ssaoRadius: Float = 1.5f,
    var ssaoIntensity: Float = 1.0f,
    // Skybox
    var showSkybox: Boolean = false,
    var skyboxMode: Int = 0,  // 0=procedural, 1=HDR
    // Fog
    var fogMode: Int = 0,  // 0=off, 1=exp, 2=height
    var fogDensity: Float = 0.05f,
    var fogColor: javafx.scene.paint.Color = javafx.scene.paint.Color.color(0.5, 0.6, 0.7),
    var fogHeightFalloff: Float = 0.01f,
    var showStats: Boolean = true,
    var bloomEnabled: Boolean = true,
    var fxaaEnabled: Boolean = true,
    var tonemapEnabled: Boolean = true,
    var showTrackball: Boolean = true,
    var msaaSamples: Int = 4,
)

/** 全局配置单例，持有当前渲染设置 */
object Config {
    @Volatile
    var render: RenderConfig = RenderConfig()

    /** 重置所有渲染设置为默认值 */
    fun resetToDefaults() {
        render = RenderConfig()
    }
}
