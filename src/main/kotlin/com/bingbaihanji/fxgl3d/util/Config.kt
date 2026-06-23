package com.bingbaihanji.fxgl3d.util

import javafx.scene.paint.Color
import java.util.concurrent.atomic.AtomicReference

/** 渲染配置数据结构（不可变），控制各渲染开关和参数 */
data class RenderConfig(
    // ---- 调试可视化 ----
    /** 线框模式 */
    val showWireframe: Boolean = false,
    /** 法线可视化 */
    val showNormals: Boolean = false,
    /** 坐标轴指示器（视口右上角） */
    val showCoordinateAxes: Boolean = false,
    /** 包围盒 */
    val showBoundingBox: Boolean = false,
    /** 参考网格 */
    val showGrid: Boolean = true,

    // ---- 几何渲染 ----
    /** 硬件遮挡剔除（GL_ANY_SAMPLES_PASSED 查询，1 帧延迟） */
    val occlusionCulling: Boolean = true,
    /** 背面剔除 */
    val cullFace: Boolean = true,
    /** 显示纹理 */
    val showTexture: Boolean = true,
    /** 背景颜色 */
    val backgroundColor: Color = Color.color(0.2, 0.2, 0.25),
    /** 无纹理时的基础颜色 */
    val baseColor: Color = Color.WHITE,
    /** 点云/粒子点大小 */
    val pointSize: Float = 0.8f,
    /** 法线可视化长度 */
    val normalLength: Float = 0.1f,

    // ---- 光照 ----
    /** 环境光强度（0=全黑, 1=全亮） */
    val ambientStrength: Float = 0.65f,
    /** 自发光颜色 */
    val emissiveColor: Color = Color.BLACK,
    /** 自发光强度（模型自身发光倍率） */
    val emissiveIntensity: Float = 0.25f,

    // ---- 渲染管线 ----
    /** 启用 PBR 渲染（关闭则使用 Phong） */
    val usePBR: Boolean = true,
    /** 启用后处理管线（SSAO/Bloom/FXAA/Tonemap） */
    val postProcessing: Boolean = true,

    // ---- SSR 屏幕空间反射 ----
    /** 启用 SSR */
    val ssrEnabled: Boolean = false,
    /** SSR 最大光线步进距离（世界单位） */
    val ssrMaxDistance: Float = 50f,
    /** SSR 步进长度 */
    val ssrStepSize: Float = 0.5f,
    /** SSR 深度容差 */
    val ssrThickness: Float = 0.5f,
    /** SSR 最大步进次数 */
    val ssrMaxSteps: Int = 64,
    /** SSR 屏幕边缘淡化距离 */
    val ssrFadeEdge: Float = 0.1f,

    // ---- SSAO 屏幕空间环境光遮蔽 ----
    /** 启用 SSAO（MSAA 开启时自动跳过） */
    val ssaoEnabled: Boolean = false,
    /** SSAO 采样数（越高越平滑但越慢） */
    val ssaoSamples: Int = 16,
    /** SSAO 采样半径（世界空间单位） */
    val ssaoRadius: Float = 1.5f,
    /** SSAO 效果强度 */
    val ssaoIntensity: Float = 1.0f,

    // ---- 天空盒 ----
    /** 显示天空盒 */
    val showSkybox: Boolean = false,
    /** 天空盒模式：0=程序化, 1=HDR 等距柱状投影 */
    val skyboxMode: Int = 0,

    // ---- 雾效 ----
    /** 雾模式：0=关闭, 1=指数雾, 2=高度雾 */
    val fogMode: Int = 0,
    /** 雾密度 */
    val fogDensity: Float = 0.05f,
    /** 雾颜色 */
    val fogColor: Color = Color.color(0.5, 0.6, 0.7),
    /** 高度雾衰减系数 */
    val fogHeightFalloff: Float = 0.01f,

    // ---- LOD 层级细节 ----
    /** 启用 LOD（距离-based 网格简化） */
    val lodEnabled: Boolean = false,
    /** LOD 切换距离（乘以包围球半径） */
    val lodDistances: FloatArray = floatArrayOf(15f, 30f, 60f),

    // ---- 后处理特效开关 ----
    /** 启用 Bloom 泛光 */
    val bloomEnabled: Boolean = false,
    /** 启用 FXAA 抗锯齿 */
    val fxaaEnabled: Boolean = true,
    /** 启用 ACES 色调映射 */
    val tonemapEnabled: Boolean = true,

    // ---- 交互 ----
    /** 旋转灵敏度 */
    val rotationSensitivity: Float = 1.0f,
    /** 自动旋转 */
    val autoRotate: Boolean = false,
    /** 自动旋转速度 */
    val autoRotateSpeed: Float = 0.005f,
    /** 显示测量工具 */
    val showMeasurements: Boolean = true,
    /** 显示轨迹球（选中对象周围的参考环） */
    val showTrackball: Boolean = true,
    /** 显示性能统计叠加层 */
    val showStats: Boolean = true,

    // ---- 抗锯齿 ----
    /** MSAA 采样数：2/4/8（更改需重启生效） */
    val msaaSamples: Int = 4,
)

/** 全局配置单例，通过 AtomicReference 保证线程安全的不可变快照。 */
object Config {
    private val renderRef = AtomicReference(RenderConfig())

    /** GL 线程读取的不可变快照 */
    val render: RenderConfig get() = renderRef.get()

    /** 原子更新渲染配置 */
    fun update(block: (RenderConfig) -> RenderConfig) {
        renderRef.updateAndGet(block)
    }

    /** 重置所有渲染设置为默认值 */
    fun resetToDefaults() {
        renderRef.set(RenderConfig())
    }
}
