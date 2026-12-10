package com.bingbaihanji.zonem.gui.settings

import com.bingbaihanji.zonem.gui.settings.RenderSettingsMapper
import com.bingbaihanji.zonem.core.SettingsStore
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleDoubleProperty
import javafx.scene.paint.Color
import java.util.concurrent.atomic.AtomicReference

/** 渲染配置数据结构（不可变），控制各渲染开关和参数 */
data class RenderConfig(
    // ---- 调试可视化 ----
    /** 线框模式(网格化) */
    val showWireframe: Boolean = false,
    /** 点云化:所有三角形网格以顶点散点绘制(对齐 Android SceneMode POINTCLOUD) */
    val showPointCloud: Boolean = false,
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

    // ---- 剖切平面 ----
    /** 启用剖切平面（shader discard 实现） */
    val clipPlaneEnabled: Boolean = false,
    /** 剖切平面法线（世界空间，归一化） */
    val clipNormalX: Float = 0f,
    val clipNormalY: Float = -1f,
    val clipNormalZ: Float = 0f,
    /** 剖切平面偏移：平面上一点到原点沿法线的有向距离 */
    val clipOffset: Float = 0f,

    // ---- 后处理特效开关 ----
    /** 启用 Bloom 泛光 */
    val bloomEnabled: Boolean = false,
    /** Bloom 亮度阈值（高于此值的像素才提取） */
    val bloomThreshold: Float = 1.0f,
    /** Bloom 混合强度 */
    val bloomIntensity: Float = 0.5f,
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

/** 全局配置单例，通过 AtomicReference 保证渲染线程不可变快照，同时暴露 JavaFX Observable 属性供 UI 绑定。 */
object Config {
    private val renderRef = AtomicReference(RenderConfig())

    /** core 渲染设置快照仓库（M4 起由 UI 配置桥接写入） */
    private lateinit var store: SettingsStore

    /** GL 线程读取的不可变快照 */
    val render: RenderConfig get() = renderRef.get()

    /** 绑定 core 设置仓库并做首次同步。 */
    fun init(store: SettingsStore) {
        this.store = store
        store.set(RenderSettingsMapper.map(render))
        store.autoRotate = render.autoRotate
        store.autoRotateSpeed = render.autoRotateSpeed
    }

    /** 原子更新渲染配置（同时同步 Observable 属性与 core 设置快照） */
    fun update(block: (RenderConfig) -> RenderConfig) {
        val newConfig = renderRef.updateAndGet(block)
        syncPropertiesFrom(newConfig)
        syncStore(newConfig)
    }

    /** 重置所有渲染设置为默认值 */
    fun resetToDefaults() {
        renderRef.set(RenderConfig())
        syncPropertiesFrom(render)
        syncStore(render)
    }

    private fun syncStore(config: RenderConfig) {
        if (!::store.isInitialized) return
        store.set(RenderSettingsMapper.map(config))
        store.autoRotate = config.autoRotate
        store.autoRotateSpeed = config.autoRotateSpeed
    }

    // ---- JavaFX Observable 属性（供 UI bindBidirectional） ----

    @JvmField
    val showWireframeProperty = SimpleBooleanProperty(false)

    @JvmField
    val showPointCloudProperty = SimpleBooleanProperty(false)

    @JvmField
    val showNormalsProperty = SimpleBooleanProperty(false)

    @JvmField
    val showBoundingBoxProperty = SimpleBooleanProperty(false)

    @JvmField
    val showGridProperty = SimpleBooleanProperty(true)

    @JvmField
    val showCoordinateAxesProperty = SimpleBooleanProperty(false)

    @JvmField
    val usePBRProperty = SimpleBooleanProperty(true)

    @JvmField
    val postProcessingProperty = SimpleBooleanProperty(true)

    @JvmField
    val ssaoEnabledProperty = SimpleBooleanProperty(false)

    @JvmField
    val bloomEnabledProperty = SimpleBooleanProperty(false)

    @JvmField
    val fxaaEnabledProperty = SimpleBooleanProperty(true)

    @JvmField
    val tonemapEnabledProperty = SimpleBooleanProperty(true)

    @JvmField
    val showSkyboxProperty = SimpleBooleanProperty(false)

    @JvmField
    val cullFaceProperty = SimpleBooleanProperty(true)

    @JvmField
    val showTextureProperty = SimpleBooleanProperty(true)

    @JvmField
    val fogEnabledProperty = SimpleBooleanProperty(false)

    // 数值属性
    @JvmField
    val pointSizeProperty = SimpleDoubleProperty(0.8)

    @JvmField
    val ambientStrengthProperty = SimpleDoubleProperty(0.65)

    @JvmField
    val emissiveIntensityProperty = SimpleDoubleProperty(0.25)

    // 交互/视口
    @JvmField
    val showMeasurementsProperty = SimpleBooleanProperty(true)

    @JvmField
    val showTrackballProperty = SimpleBooleanProperty(true)

    @JvmField
    val showStatsProperty = SimpleBooleanProperty(true)

    // 渲染管线
    @JvmField
    val ssrEnabledProperty = SimpleBooleanProperty(false)

    @JvmField
    val occlusionCullingProperty = SimpleBooleanProperty(true)

    @JvmField
    val lodEnabledProperty = SimpleBooleanProperty(false)

    @JvmField
    val clipPlaneEnabledProperty = SimpleBooleanProperty(false)

    @JvmField
    val autoRotateProperty = SimpleBooleanProperty(false)

    init {
        // 属性变更时同步到 RenderConfig
        showWireframeProperty.addListener { _, _, v -> update { it.copy(showWireframe = v) } }
        showPointCloudProperty.addListener { _, _, v -> update { it.copy(showPointCloud = v) } }
        showNormalsProperty.addListener { _, _, v -> update { it.copy(showNormals = v) } }
        showBoundingBoxProperty.addListener { _, _, v -> update { it.copy(showBoundingBox = v) } }
        showGridProperty.addListener { _, _, v -> update { it.copy(showGrid = v) } }
        showCoordinateAxesProperty.addListener { _, _, v -> update { it.copy(showCoordinateAxes = v) } }
        usePBRProperty.addListener { _, _, v -> update { it.copy(usePBR = v) } }
        postProcessingProperty.addListener { _, _, v -> update { it.copy(postProcessing = v) } }
        ssaoEnabledProperty.addListener { _, _, v -> update { it.copy(ssaoEnabled = v) } }
        bloomEnabledProperty.addListener { _, _, v -> update { it.copy(bloomEnabled = v) } }
        fxaaEnabledProperty.addListener { _, _, v -> update { it.copy(fxaaEnabled = v) } }
        tonemapEnabledProperty.addListener { _, _, v -> update { it.copy(tonemapEnabled = v) } }
        showSkyboxProperty.addListener { _, _, v -> update { it.copy(showSkybox = v) } }
        cullFaceProperty.addListener { _, _, v -> update { it.copy(cullFace = v) } }
        showTextureProperty.addListener { _, _, v -> update { it.copy(showTexture = v) } }
        fogEnabledProperty.addListener { _, _, v -> update { it.copy(fogMode = if (v) 1 else 0) } }

        pointSizeProperty.addListener { _, _, v -> update { it.copy(pointSize = v.toFloat()) } }
        ambientStrengthProperty.addListener { _, _, v -> update { it.copy(ambientStrength = v.toFloat()) } }
        emissiveIntensityProperty.addListener { _, _, v -> update { it.copy(emissiveIntensity = v.toFloat()) } }

        showMeasurementsProperty.addListener { _, _, v -> update { it.copy(showMeasurements = v) } }
        showTrackballProperty.addListener { _, _, v -> update { it.copy(showTrackball = v) } }
        showStatsProperty.addListener { _, _, v -> update { it.copy(showStats = v) } }
        ssrEnabledProperty.addListener { _, _, v -> update { it.copy(ssrEnabled = v) } }
        occlusionCullingProperty.addListener { _, _, v -> update { it.copy(occlusionCulling = v) } }
        lodEnabledProperty.addListener { _, _, v -> update { it.copy(lodEnabled = v) } }
        clipPlaneEnabledProperty.addListener { _, _, v -> update { it.copy(clipPlaneEnabled = v) } }
        autoRotateProperty.addListener { _, _, v -> update { it.copy(autoRotate = v) } }
    }

    private fun syncPropertiesFrom(config: RenderConfig) {
        showWireframeProperty.set(config.showWireframe)
        showPointCloudProperty.set(config.showPointCloud)
        showNormalsProperty.set(config.showNormals)
        showBoundingBoxProperty.set(config.showBoundingBox)
        showGridProperty.set(config.showGrid)
        showCoordinateAxesProperty.set(config.showCoordinateAxes)
        usePBRProperty.set(config.usePBR)
        postProcessingProperty.set(config.postProcessing)
        ssaoEnabledProperty.set(config.ssaoEnabled)
        bloomEnabledProperty.set(config.bloomEnabled)
        fxaaEnabledProperty.set(config.fxaaEnabled)
        tonemapEnabledProperty.set(config.tonemapEnabled)
        showSkyboxProperty.set(config.showSkybox)
        cullFaceProperty.set(config.cullFace)
        showTextureProperty.set(config.showTexture)
        fogEnabledProperty.set(config.fogMode > 0)
        pointSizeProperty.set(config.pointSize.toDouble())
        ambientStrengthProperty.set(config.ambientStrength.toDouble())
        emissiveIntensityProperty.set(config.emissiveIntensity.toDouble())
        showMeasurementsProperty.set(config.showMeasurements)
        showTrackballProperty.set(config.showTrackball)
        showStatsProperty.set(config.showStats)
        ssrEnabledProperty.set(config.ssrEnabled)
        occlusionCullingProperty.set(config.occlusionCulling)
        lodEnabledProperty.set(config.lodEnabled)
        clipPlaneEnabledProperty.set(config.clipPlaneEnabled)
        autoRotateProperty.set(config.autoRotate)
    }
}
