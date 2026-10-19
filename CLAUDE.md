# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 构建与运行

```bash
mvn compile          # 编译
mvn test             # 运行测试
mvn package          # 打包 JAR，复制依赖到 target/libs/，并拷贝到 bin/（含 bin/libs/）
java -jar bin/fxgl3d-1.0-SNAPSHOT.jar   # 运行（需 bin/libs/ 依赖目录，工作目录任意）
```

运行单个测试类：
```bash
mvn test -Dtest=com.bingbaihanji.fxgl3d.loader.ObjLoaderTest
```

应用入口点：`com.bingbaihanji.fxgl3d.AppKt`（`App.kt` 中的 `main()`）。`main()` 通过 `prism.*` 系统属性配置 JavaFX 渲染后端（d3d 硬件加速 + sw 回退）后 `Application.launch`；`App.start()` 内调用 `FxWindowFactory.register()` 启用 Windows 原生窗口样式。

源码根：`src/main/kotlin` 与 `src/main/java`（均为编译源根）；测试根：`src/test/kotlin` 与 `src/test/java`。

## 架构

一个 3D 模型查看器 / 点云处理桌面应用 —— UI 用 Kotlin + JavaFX 17，渲染用 LWJGL 3.3.6 + OpenGL 3.3 Core，Maven 构建。

**分层架构（严格单向依赖：`view → controller → transformed → method → model`）：**

```
view/            (视图层)
  ├─ view/ui/         JavaFX 控件、面板、菜单、视口
  └─ view/renderer/   OpenGL 渲染、pass、post、视觉辅助
controller/      (控制层 · 全部 Kotlin object 单例)
transformed/     (转换层) converter/ dto/ validator/
method/          (算法层) geometry/ registration/ feature/ cloud/ common/
model/ loader/ util/ graphics/  (基础设施)
```

- `util/`、`graphics/` 被所有层横切使用，不依赖任何业务层；`loader/` 只依赖 `model/`。
- `method/` 是算法层，**禁止**导入 JavaFX / OpenGL / 任何 UI 框架类型，输入输出只用 `model/` 数据类型与 JOML 数学类型。
- `transformed/` 负责 `method/ ↔ view/` 的数据转换（converter/）、跨层 DTO（dto/）、参数校验（validator/）。

### controller/ — 控制层（全部 Kotlin `object` 单例）

- `SceneManager` — 中央编排：模型加载/卸载、选择、相机适配、**异步算法处理调度**、项目存取。约 1300 行，是本层核心。
- `SceneGraph` — 线程安全场景对象列表（`ReentrantReadWriteLock` 保护）。
- `SceneObject` — 可渲染场景条目：包装 `Model` + `Transform`，管理 `MeshEntry` 列表（每个 mesh 最多 9 种纹理 + LOD 缓冲 + `pickId`）。延迟构建 GPU 缓冲区（`prepareGPUData()` → `uploadToGPU()` 在 GL 线程调用）。
- `ArcballCamera` / `Projection` — 四元数 arcball 相机与透视/正交投影。
- `GizmoController` — Gizmo 拖拽状态机；`MeasureManager` — 测量工具；`AnimationPlayer` — 动画播放（线性插值 + 四元数 SLERP）；`ModelImporter` — 导入流程 + 相机/网格自动适配。
- `CommandHistory` — 撤销/重做（Ctrl+Z/Y，64 步栈，命令实现 `Command` 接口）。

### method/ — 算法层（Open3D 算法迁移）

- `geometry/` — 曲面重建（BallPivoting、Poisson、MarchingCubes、QuickHull）、网格操作（QEM 简化、Loop 细分、Laplacian 平滑/变形、MLS 投影、谐波场）、拓扑/几何测量、Hausdorff 距离、LOD 生成。
- `registration/` — ICP（点对点/点对面）、快速全局配准（FPFH + Tukey）、位姿图优化、鲁棒核。
- `feature/` — 法线估计、曲率、FPFH 特征、ISS 关键点。
- `cloud/` — 去重/离群点移除/降采样、DBSCAN 聚类、RANSAC 平面检测、八叉树。
- `common/` — `KdTree`（KNN + 半径搜索）、`SparseMatrix`（CSR + CG 求解器）、`TangentGenerator`。

### view/renderer/ — OpenGL 渲染

`Renderer` 每帧按序分派多个渲染通道。`ShaderManager` 缓存从 `resources/shaders/` 加载的已编译 `ShaderProgram`，按 F5 热重载（`reloadAll()`）。每个通道通过 `ShaderManager.get("名称")` 取着色器，名称与 shader 文件名前缀匹配。

- `pass/` — `GeometryPass`（Phong 多光源）、`PBRPass`（PBR+IBL+阴影）、`OutlinePass`、`WireframePass`、`NormalPass`、`OverlayPass`。
- `post/` — `PostProcessPipeline` 双 FBO 乒乓切换：SSAO / SSR / Bloom / FXAA / ACES Tonemap（按注册顺序执行，均可单独开关）。
- 其他 — `LightManager`、`ShadowMap`（CSM）、`SkyboxRenderer`、`FrustumCuller`、`OcclusionCuller`（硬件遮挡剔除）、`LODSelector`、`TrackballRenderer`、`NavGizmo`、`TranslationGizmo`、`GridHelper`、`AxisHelper`、`MeasureRenderer`、`UniformBuffer`。

### view/ui/ — JavaFX UI

`MainWindow`（BorderPane 布局）、`panels/`（Property/Transform/Material/Animation/SceneTree/LightingDialog/StatusBar，以及 `texture/` 纹理查看器子模块）、`menu/`、`toolbar/`、`viewport/`（`ViewportPanel`、`InputHandler`、`ViewportContextMenu`、`StatsOverlay`、`ViewingAxes`、`MeasurementLabelOverlay`）、`profiler/`（GPUProfiler）、`DarkTheme`。

### model/ loader/ graphics/ util/ — 基础设施

- `model/` — 纯数据类：`Model`、`Mesh`、`Vertex`、`Material`、`Transform`、`AnimationClip`、`SkinningData`、`Measurement`。被所有层依赖。
- `loader/` — `ModelLoader`/`ModelWriter` 接口 + `LoaderRegistry`（扩展名映射）。加载器：`GltfLoader`（基于 assimp，动画+蒙皮）、`ObjLoader`、`StlLoader`、`PlyLoader`、`PcdLoader`；导出：`ObjWriter`、`StlWriter`。
- `graphics/` — GPU 资源：`GPUBuffer`（VAO/VBO/EBO）、`Texture`、`TextureCache`（路径→纹理引用计数缓存）、`EnvironmentMap`（IBL）、`ScreenQuad`（全屏四边形单例）。
- `util/` — `EventBus`（类型化发布/订阅）、`Config`（渲染设置）、`GlTaskQueue`（跨线程 GPU 任务队列）、`Disposable`、`RayPicker`（CPU 射线拾取）、`GpuPicker`（id 颜色缓冲 GPU 拾取）、`ArcballMath`、`MathUtils`、`Screenshot`、`FileDialog`。
- `scene/project/ProjectFile.kt` — `scene/` 包下唯一保留文件，用 Gson 实现项目（场景状态）JSON 序列化。

### windows/ — Windows 原生窗口（独立 Java 包）

`src/main/java/com/bingbaihanji/windows/` 是独立的原生窗口样式库：`jfx/FxWindowFactory` 用 ByteBuddy 字节码插桩（AgentBuilder + Advice）给所有 JavaFX `Window` 子类自动应用原生窗口样式（圆角/背景模糊/暗色标题栏），`platform/win32/` 通过 JNA 调用 Win32 API，另有 `swing/` 适配 Swing 窗口。

## 线程模型

三个线程：

1. **JavaFX Application Thread** — UI 事件、模型加载、场景修改。
2. **OpenGL Rendering Thread** — 渲染循环、GPU 操作、惯性更新、后处理。
3. **FXGL3D-Processing 线程池（2 个守护线程）** — CPU 密集的算法处理（`SceneManager.processingExecutor`）。

跨线程共享数据机制：

- `Config`：不可变 `RenderConfig` data class 存在 `AtomicReference` 中，GL 线程每帧读不可变快照；同时暴露 JavaFX `SimpleBooleanProperty`/`SimpleDoubleProperty` 供 UI `bindBidirectional`，双向同步（属性监听器 → `update { it.copy(...) }`）。
- `SceneManager.runProcessing()`：后台线程执行算法，`ProcessingContext` 用 `taskVersion` 支持取消（`ensureActive()` 抛 `InterruptedException` 协作取消），`runOnFx()` 回到 FX 线程修改场景。新任务会 cancel 旧任务。
- `GlTaskQueue`：非 GL 线程提交 GPU 任务 → 渲染循环执行（如 LOD 缓冲挂载）。
- `EventBus`：类型化发布/订阅，解耦 UI ↔ Scene 层。
- `SceneObject.needsGpuUpload` / `gpuReady` 用 `@Volatile`；`SceneManager.pendingDisposals` 用 `@Synchronized` 延迟销毁 GPU 资源。

## 每帧渲染流程

清屏 → 天空盒（可选）→ 视锥体裁剪 → 硬件遮挡剔除（GL_ANY_SAMPLES_PASSED，1 帧延迟）→ 阴影级联深度预通道（CSM，仅 PBR 且方向光投射阴影时）→ 不透明物体绘制（PBRPass 或 GeometryPass，绘制时按相机距离选 LOD）→ 半透明物体按距离降序绘制 → OutlinePass（选中对象）→ WireframePass → NormalPass → OverlayPass（网格/轴/包围盒/测量）→ TrackballRenderer → MSAA resolve（若启用）→ 后处理管线（SSAO → SSR → Bloom → FXAA → ACES Tonemap）→ blit 到屏幕。

## PBR 渲染

`Config.render.usePBR = true` 时用 `PBRPass`，支持：
- **IBL**：漫反射（辐照度图）+ 镜面反射（预过滤环境贴图 + BRDF LUT）
- **阴影**：CSM 方向光阴影（见下）
- **多光源**：方向光 + 点光源
- **PBR 贴图单元**：albedo (0)、阴影数组 (2)、辐照度 (3)、预过滤 (4)、BRDF LUT (5)、法线 (6)、金属粗糙度 (7)、AO (8)、自发光 (9)、specular (10)、opacity (11)、roughness (12)、metallic (13)；后四项属经典 Phong 工作流
- **Fog**：指数雾 / 高度雾（`Config.render.fogMode`）
- **剖切平面**：shader discard 实现（`clipPlaneEnabled`）

## 阴影映射（CSM）

`ShadowMap` 实现级联阴影映射：3 级联，用 `GL_TEXTURE_2D_ARRAY` 存储，每层 1024×1024，对数+线性混合计算级联分割。PBR 着色器采样该数组纹理。

## 环境贴图（IBL）

`EnvironmentMap` 加载 HDR (.hdr/.exr) 等距柱状投影图，依次生成：立方体贴图 → 辐照度图（漫反射卷积）→ 预过滤环境贴图（多级 mipmap 粗糙度）→ BRDF LUT。加载异步，在渲染线程 `processPendingLoad()` 完成 GPU 上传。

## LOD

`SceneManager.scheduleLodGeneration()` 在后台线程为大型几何生成 LOD：三角形网格（≥5000 面）用 QEM 简化出 50%/25% 两级；点云（≥10 万点）用 `PointCloudOctree` 代表点抽样出 1/4、1/16 两级索引 LOD（共享主 VBO）。完成后经 `GlTaskQueue` 挂到 `MeshEntry.lodBuffers`，由 `LODSelector` 按相机距离切换 `activeLOD`。默认关闭（`Config.render.lodEnabled`）。

## GPU 资源生命周期

所有 GPU 对象实现 `Disposable`。`SceneManager.dispose()` 级联调用 `SceneGraph` → 每个 `SceneObject` → `GPUBuffer` + `Texture`，并 `TextureCache.clear()`。dispose 钩子注册在 `GLCanvas.addOnDisposeEvent`。

## 着色器

GLSL 文件在 `src/main/resources/shaders/`。命名规则：`<名称>.vert` + `<名称>.frag`（可选 `.geom`）。可用着色器：`phong_multi_light`、`pbr`、`shadow`、`wireframe`、`normal_viz`、`outline`、`overlay_simple`、`pointcloud`、`picking`、`occlusion`、`skybox`、`skybox_procedural`、`skybox_equirect`、`equirect_to_cubemap`、`irradiance_convolution`、`prefilter`、`brdf_lut`、`post`、`bloom_extract`、`bloom_blur`、`bloom_downsample`、`bloom_upsample`、`bloom_composite`、`fxaa`、`tonemap`、`ssao`、`ssao_blur`、`ssr`、`blit`。

着色器编译错误抛 `ShaderCompileException` —— 调用方应捕获并回退到旧着色器。磁盘上的 `pointcloud`、`bloom_blur`、`post`（仅 .vert）目前无代码引用，属遗留文件。

## 关键依赖

| 依赖 | 版本 | 用途 |
|---|---|---|
| Kotlin | 2.3.0 | 主要开发语言 |
| JavaFX | 17.0.6 | UI 框架 |
| LWJGL | 3.3.6 (BOM) | OpenGL 绑定 + assimp + stb + tinyexr |
| OpenGLFX-LWJGL | 4.2.3 | JavaFX ↔ OpenGL 互操作 (GLCanvas) |
| JOML | 1.10.5 | 数学库（矩阵、向量、四元数） |
| Gson | 2.11.0 | JSON 序列化（项目文件存取） |
| JUnit 5 | 5.10.1 | 测试框架 |
| Logback | 1.5.24 | 日志 |
| JSpecify | 1.0.0 | 空安全注解 |
| ByteBuddy | 1.18.10 | 字节码插桩（JavaFX 窗口样式注入） |
| JNA | 5.18.1 | Win32 原生 API 调用 |

## 代码约定

- Kotlin 代码风格：`official`。Kotlin 为主要语言，Java 21 允许作为辅助语言（`windows/` 包即纯 Java）。
- Kotlin 编译器 JVM 目标：17。
- 讨论用中文、代码标识符用英文、注释用中文、commit message 用英文。
- 分层依赖严格单向（见「架构」），`method/` 算法层不得引入 UI/渲染框架类型。
- 着色器编译错误抛 `ShaderCompileException`，调用方捕获并回退。
- 设计文档与计划存于 `docs/superpowers/specs/` 与 `docs/superpowers/plans/`（按日期命名），bug 报告存于 `docs/bugs/`。
