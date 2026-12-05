# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 构建与运行

```bash
mvn -q clean package                     # 全模块构建 + 测试 + boot 打包 + bin 输出
mvn -pl fxgl3d-boot -am package          # 只构建 boot 及其依赖
mvn test                                 # 运行所有模块测试
java -jar bin/fxgl3d-1.0-SNAPSHOT.jar    # 运行（需 bin/libs/ 依赖目录，工作目录任意）
```

运行单个测试类（示例）：
```bash
mvn -pl fxgl3d-analysis test -Dtest=com.bingbaihanji.fxgl3d.loader.ObjLoaderTest
```

应用入口点：`com.bingbaihanji.fxgl3d.AppKt`（boot 模块 `App.kt` 中的 `main()`）。`main()` 通过 `prism.*` 系统属性配置 JavaFX 渲染后端（d3d 硬件加速 + sw 回退）后 `Application.launch`；`App.start()` 是唯一组合根：构造 loader/writer registry、`ArcballCamera`、`OpenGlRenderer`、`SettingsStore`、`JavaFxUiDispatcher`，执行 `Config.init` + `SceneManager.init`，再创建 `MainWindow(stage)`。

模块源码根：每个模块各自 `src/main/kotlin` 与 `src/main/java`；测试根对应 `src/test/kotlin`、`src/test/java`。`fxgl3d-api` 只有 Java 源码。

## 架构

一个 3D 模型查看器 / 点云处理桌面应用 —— UI 用 Kotlin + JavaFX 17，渲染用 LWJGL 3.3.6 + OpenGL 3.3 Core，Maven 多模块构建。

**8 个代码模块（parent + boot 之外）：**

```
fxgl3d-parent
├─ fxgl3d-foundation     model 数据 + EventBus/Disposable/数学工具
├─ fxgl3d-algorithm      method/ 纯算法（可独立复用）
├─ fxgl3d-api            纯 Java 契约：draw / loader / platform
├─ fxgl3d-draw-opengl    OpenGL 实现：OpenGlRenderer、passes/post、graphics、shaders
├─ fxgl3d-core           场景/相机/交互/动画/命令/设置/RenderFrame 构建
├─ fxgl3d-analysis       loader/writer 具体实现（assimp 只在这里）
├─ fxgl3d-gui            JavaFX UI + windows/ + Config 适配 + 平台端口实现
└─ fxgl3d-boot           App、组合根、打包（只有 App.kt）
```

**依赖规则（严格单向）：**

```
boot → gui + core + analysis + draw-opengl
gui  → core + api
core → foundation + algorithm + api
draw-opengl → api + foundation
analysis → foundation + api
algorithm → foundation
api → foundation
```

- `fxgl3d-api` 是唯一契约层，**纯 Java**（接口/record/枚举），不依赖 JavaFX/LWJGL/Gson；实现类保持 Kotlin。
- `fxgl3d-core` 零 JavaFX、零 LWJGL、零 `Config`/AWT；只通过 `api.draw.Renderer`、`api.loader.*`、`api.platform.UiDispatcher` 与外部交互。
- `fxgl3d-draw-opengl` 不得依赖 core/gui/analysis；passes 只消费 `RenderFrame`/`RenderItem`。
- `fxgl3d-analysis` 是输入/输出适配器，只依赖 foundation/api；assimp 只在这里。
- `fxgl3d-gui` 只依赖 core/api + JavaFX/OpenGLFX；不依赖 draw 实现与分析。
- `boot` 是唯一组合根。边界检查脚本：`scripts/check-architecture.sh`。

### foundation / algorithm

- `foundation`：`model/` 纯数据（Model/Mesh/Vertex/Material/Transform/AnimationClip/SkinningData/Measurement）+ `util/`（EventBus、Disposable、MathUtils、ArcballMath、TangentGenerator）。
- `algorithm`：`method/geometry`（曲面重建/QEM/Loop/Laplacian/MLS/谐波场/Hausdorff/LOD）、`registration`（ICP/FPFH/位姿图）、`feature`（法线/曲率/FPFH/ISS）、`cloud`（去重/降采样/DBSCAN/RANSAC/八叉树）、`common`（KdTree/SparseMatrix）。

### api / draw-opengl

- `api.draw`：只放绘制端口接口 `Renderer`、`MeshHandle`、`GpuTaskQueue`；更换绘制引擎只需实现 `Renderer`（以及必要的 `MeshHandle` 实现）。
- `api.structure`：跨层数据契约 `RenderFrame`、`RenderItem`、`RenderSubMesh`、`MaterialData`、`RenderSettings`（分组 record）、`OverlayData`、`RenderStats`、`ImageData` 等；不包含任何绘制实现。
- `api.loader`：`ModelLoader`、`ModelWriter`、`LoadedModel`（收口 glTF 动画/蒙皮 side-channel）、`LoaderRegistry`、`ModelWriterRegistry`。
- `api.platform`：`UiDispatcher`。
- `draw-opengl`：`OpenGlRenderer` 实现 `api.draw.Renderer`；`pass/`（Geometry/PBR/Outline/Wireframe/Normal/Overlay）、`post/`（SSAO/SSR/Bloom/FXAA/ACES）、`ShadowMap`、`EnvironmentMap`、`LightManager`、`GridHelper`、`GpuPicker`、`GlTaskQueue`、`graphics/`（GPUBuffer/Texture/TextureCache/MaterialTextures/ScreenQuad）、`resources/shaders`。

### core（Kotlin object 单例，无框架依赖）

- `SceneManager` — 中央编排：模型加载/卸载、选择、相机适配、异步算法调度、项目存取、`tick(dt)`/`renderFrame(w,h)` 门面。
- `SceneGraph` / `SceneObject` — 线程安全场景列表；`SceneObject` 持有 `Model` + `Transform` + `MeshHandle` 列表 + `MaterialData`，CPU 数据经 `renderer.createMesh/createLodMesh/updateSkinnedMesh` 上传。
- `ArcballCamera` / `Projection`、`GizmoController`、`MeasureManager`、`AnimationPlayer`、`ModelImporter`、`CommandHistory`、`TaskRunner`。
- `SettingsStore`（`AtomicReference<RenderSettings>`）、`LightingState`（光源快照）、`RenderFrameBuilder`（复用 `RenderItem`、计算 `selectedLodIndex`、组装 `OverlayData`）。

### analysis / gui / boot

- `analysis.loader`：`GltfLoader`（assimp + 动画/蒙皮）、`ObjLoader`、`StlLoader`、`PlyLoader`、`PcdLoader`；`ObjWriter`、`StlWriter`；`LoaderRegistryFactory`、`WriterRegistryFactory`。
- `gui`：`MainWindow`、`panels/`、`menu/`、`toolbar/`、`viewport/`（`ViewportPanel` 驱动 `GLCanvas`，`InputHandler` 映射输入）、`profiler/`、`DarkTheme`；`settings/Config`（JavaFX 属性适配器 + `RenderSettingsMapper`）；`platform/JavaFxUiDispatcher`、`EventBusUiAdapter`；`util/FileDialog`、`ScreenshotSaver`；`windows/`（ByteBuddy + JNA 原生窗口样式，纯 Java）。
- `boot`：只有 `App.kt`；`bin/fxgl3d-1.0-SNAPSHOT.jar` + `bin/libs/`。

## 线程模型

三个线程：

1. **JavaFX Application Thread** — UI 事件、模型加载、场景修改。
2. **OpenGL Rendering Thread** — 渲染循环、GPU 操作、惯性更新、后处理。
3. **FXGL3D-Processing 线程池（2 个守护线程）** — CPU 密集的算法处理（`SceneManager.processingExecutor`）。

跨线程共享数据机制：

- `SettingsStore`（core）：不可变 `RenderSettings` 存在 `AtomicReference` 中，GL 线程每帧从 `RenderFrame.settings` 读取快照。gui 的 `Config` 保留 JavaFX 属性供 UI 绑定，变化时经 `RenderSettingsMapper` 写回 `SettingsStore`。
- `TaskRunner` / `SceneManager`：后台线程执行算法，`ProcessingContext` 用 `taskVersion` 支持取消；回到 FX 线程统一走 `UiDispatcher.post()`（gui 用 `Platform.runLater` 实现）。新任务取消旧任务。
- `GpuTaskQueue`（draw-opengl 的 `GlTaskQueue` 实现）：非 GL 线程提交 GPU 任务 → 渲染循环开头排空（网格上传、LOD 挂载、蒙皮更新）。
- `EventBus`：foundation 只保留纯发布/订阅；UI 订阅走 gui 的 `EventBusUiAdapter`（`Platform.runLater`）。
- `SceneObject.needsGpuUpload` / `gpuReady` 用 `@Volatile`；`SceneManager.pendingDisposals` 用 `@Synchronized` 延迟销毁 GPU 资源。

## 每帧渲染流程

清屏 → 天空盒（可选）→ 视锥体裁剪 → 硬件遮挡剔除（GL_ANY_SAMPLES_PASSED，1 帧延迟）→ 阴影级联深度预通道（CSM，仅 PBR 且方向光投射阴影时）→ 不透明物体绘制（PBRPass 或 GeometryPass，绘制时按相机距离选 LOD）→ 半透明物体按距离降序绘制 → OutlinePass（选中对象）→ WireframePass → NormalPass → OverlayPass（网格/轴/包围盒/测量）→ TrackballRenderer → MSAA resolve（若启用）→ 后处理管线（SSAO → SSR → Bloom → FXAA → ACES Tonemap）→ blit 到屏幕。

## PBR 渲染

`RenderSettings.pipeline.usePBR = true` 时用 `PBRPass`，支持：
- **IBL**：漫反射（辐照度图）+ 镜面反射（预过滤环境贴图 + BRDF LUT）
- **阴影**：CSM 方向光阴影（见下）
- **多光源**：方向光 + 点光源
- **PBR 贴图单元**：albedo (0)、阴影数组 (2)、辐照度 (3)、预过滤 (4)、BRDF LUT (5)、法线 (6)、金属粗糙度 (7)、AO (8)、自发光 (9)、specular (10)、opacity (11)、roughness (12)、metallic (13)；后四项属经典 Phong 工作流
- **Fog**：指数雾 / 高度雾（`RenderSettings.fog.fogMode`）
- **剖切平面**：shader discard 实现（`RenderSettings.pipeline.clipPlaneEnabled`）

## 阴影映射（CSM）

`ShadowMap` 实现级联阴影映射：3 级联，用 `GL_TEXTURE_2D_ARRAY` 存储，每层 1024×1024，对数+线性混合计算级联分割。PBR 着色器采样该数组纹理。

## 环境贴图（IBL）

`EnvironmentMap` 加载 HDR (.hdr/.exr) 等距柱状投影图，依次生成：立方体贴图 → 辐照度图（漫反射卷积）→ 预过滤环境贴图（多级 mipmap 粗糙度）→ BRDF LUT。加载异步，在渲染线程 `processPendingLoad()` 完成 GPU 上传。

## LOD

`SceneManager.scheduleLodGeneration()` 在后台线程为大型几何生成 LOD：三角形网格（≥5000 面）用 QEM 简化出 50%/25% 两级；点云（≥10 万点）用 `PointCloudOctree` 代表点抽样出 1/4、1/16 两级索引 LOD（共享主 VBO）。CPU 数据经 `renderer.getGpuTasks().enqueue` 上传，句柄存入 `MeshEntry.lodMeshes`；`RenderFrameBuilder` 按相机距离计算 `RenderSubMesh.selectedLodIndex`（renderer 只读，不再写 `activeLOD`）。默认关闭（`RenderSettings.pipeline.lodEnabled`）。

## GPU 资源生命周期

GPU 资源由 `draw-opengl` 的 `OpenGlRenderer` 拥有：`createMesh/createLodMesh/destroyMesh/updateSkinnedMesh` 管理 `GPUBuffer`，纹理走 renderer 内部缓存。core 的 `SceneObject` 只持 `MeshHandle`；`SceneManager.dispose()` 通知 renderer 销毁句柄，再由 `renderer.dispose()` 释放全部 GPU 资源。dispose 钩子注册在 `GLCanvas.addOnDisposeEvent`。

## 着色器

GLSL 文件在 `fxgl3d-draw-opengl/src/main/resources/shaders/`。命名规则：`<名称>.vert` + `<名称>.frag`（可选 `.geom`）。可用着色器：`phong_multi_light`、`pbr`、`shadow`、`wireframe`、`normal_viz`、`outline`、`overlay_simple`、`pointcloud`、`picking`、`occlusion`、`skybox`、`skybox_procedural`、`skybox_equirect`、`equirect_to_cubemap`、`irradiance_convolution`、`prefilter`、`brdf_lut`、`post`、`bloom_extract`、`bloom_blur`、`bloom_downsample`、`bloom_upsample`、`bloom_composite`、`fxaa`、`tonemap`、`ssao`、`ssao_blur`、`ssr`、`blit`。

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

- Kotlin 代码风格：`official`。Kotlin 为主要语言，Java 17 为辅助语言；`fxgl3d-api` 契约层为纯 Java（record/接口/枚举），`windows/` 为纯 Java。
- Kotlin 编译器 JVM 目标：17。
- 讨论用中文、代码标识符用英文、注释用中文、commit message 用中文简短说明（不加 `feat:`/`fix:` 等前缀）。
- 分层依赖严格单向（见「架构」）：`core` 不得引入 JavaFX/LWJGL/`Config`/AWT；`draw-opengl` 不得依赖 core/gui/analysis；`analysis` 不得依赖 core/gui/algorithm；`gui` 不得依赖 draw 实现/analysis。
- 新增跨模块依赖前先跑 `bash scripts/check-architecture.sh`。
- 直接 NIO 缓冲上传 GPU 时必须 `.order(ByteOrder.nativeOrder())`；`ByteBuffer.allocateDirect` 默认 BIG_ENDIAN（曾导致模型顶点/索引错位、模型不显示）。
- 着色器编译错误抛 `ShaderCompileException`，调用方捕获并回退。
- 设计文档与计划存于 `docs/superpowers/specs/` 与 `docs/superpowers/plans/`（按日期命名），bug 报告存于 `docs/bugs/`。
