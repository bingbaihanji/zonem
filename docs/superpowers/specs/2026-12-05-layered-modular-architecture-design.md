# 分层模块化架构设计（api / draw / core / analysis / gui）

日期: 2026-12-05
状态: 实施完成（M0–M9；最终构建、测试、边界检查与启动冒烟均通过）
关联文档:
- `docs/superpowers/specs/2026-07-01-architecture-refactoring-layered-separation-design.md`（现有分层）
- `docs/superpowers/specs/2026-10-19-taskrunner-scene-manager-split-design.md`（TaskRunner / SceneManager 拆分）
- `design/gui与核心层分离设计.md`、`design/领域可视化分离设计.md`（参考思想，非直接套用）

## 1. 目标

将当前单模块项目拆分为 Maven 多模块、严格单向依赖的分层架构，使：

1. **换 GUI 只动 gui 模块**：core 不依赖 JavaFX，通过平台端口与 gui 解耦。
2. **换图形后端只动 draw-opengl 模块**：core 只依赖渲染器契约，不出现 LWJGL/GL 类型。
3. **算法与解析可独立复用**：algorithm、analysis 不依赖 UI、渲染、场景层。
4. **装配集中在 boot**：入口、依赖注入、打包只在 boot 模块。

本轮是**纯结构重构**：不改变现有渲染效果、交互行为和算法结果。

## 2. 现状评估

### 2.1 现有分层

当前为单 Maven 模块，包级分层：

```
view/ (view/ui, view/renderer) → controller → transformed → method → model
util/ graphics/ loader/ 横切
```

问题不在分层名称，而在**依赖不是物理隔离的**，且存在跨层硬耦合。

### 2.2 阻碍移植的耦合（代码证据）

| 位置 | 问题 | 影响 |
|---|---|---|
| `controller/SceneObject.kt:3-4` | 持有 `GPUBuffer`、`Texture` | core 场景对象依赖 GL 资源 |
| `controller/SceneObject.kt:129` | `prepareGPUData` 使用 `GL_POINTS/GL_LINES` 常量 | core 依赖 GL 枚举 |
| `controller/SceneManager.kt:22,52` | 直接 `new Renderer(sceneGraph, ...)`，导入 `view.renderer` | core 与具体渲染器强耦合 |
| `controller/SceneManager.kt:29` | `import javafx.application.Platform` | core 依赖 JavaFX |
| `util/Config.kt:4-5` | JavaFX `SimpleBooleanProperty` / `Color` 混入渲染配置 | 配置无法脱离 GUI |
| `loader/GltfLoader.kt` | 使用 LWJGL assimp（桌面原生） | Android 不可用，需隔离为 analysis 适配器 |
| `view/ui/panels/LightingDialog.kt:16` | UI 直接访问 `renderer.lightManager` | UI 反向依赖渲染器内部 |
| `view/ui/menu/MainMenuBar.kt:58` | UI 直接调用 `renderer.envMap.requestLoadHDR` | 同上 |
| `view/ui/viewport/InputHandler.kt:7` | 导入 `view.renderer.ShaderManager` | UI 依赖渲染器内部 |
| `util/` | 同时包含 JavaFX（FileDialog/Config）、GL（GpuPicker/Screenshot/GlTaskQueue）、通用工具 | 横切层无法按层归属 |

### 2.3 分析结论

- 原四层（draw / core / analysis / gui）方向正确，但：
  - **analysis 不应位于 core 之上**。解析器是输入适配器，只产出 `model` 数据；core 通过 Loader SPI 消费，boot 装配。
  - **"用户操作"要拆分**：原始输入事件属于 gui；语义操作（相机、gizmo、测量、撤销/重做）属于 core。
  - **缺 foundation（数据 + SPI）与 platform 端口**，否则 core 仍会被 JavaFX 绑住。
- draw 采用**渲染器级抽象**，不做全量 RHI：
  - `draw-api` 只定义 `Renderer` / `RenderFrame` / `RenderItem` / `MeshHandle` / `RenderSettings`。
  - 现有 GeometryPass / PBRPass / PostProcess 等整帧实现迁入 `draw-opengl`。
  - 未来 Vulkan/GLES 后端各自实现整帧渲染，不要求逐 API 调用对齐。

## 3. 目标架构

### 3.1 模块划分（8 个代码模块 + parent）

```
fxgl3d (parent, packaging pom)
├─ fxgl3d-foundation    model 数据 + EventBus/Disposable + 纯数学
├─ fxgl3d-algorithm     method/ 纯算法（可独立复用）
├─ fxgl3d-api           纯 Java 契约层：draw / loader / platform
├─ fxgl3d-draw-opengl   OpenGL 实现：passes/post/graphics/shaders
├─ fxgl3d-core          场景/相机/交互/动画/命令/设置 + RenderFrame 构建
├─ fxgl3d-analysis      loader/writer 具体实现（OBJ/STL/PLY/PCD/glTF-assimp）
├─ fxgl3d-gui           JavaFX UI + OpenGLFX 桥 + windows/ + JavaFX 配置适配
└─ fxgl3d-boot          入口、装配、打包（不写业务逻辑）
```

### 3.2 依赖方向（严格单向）

```
boot → gui + core + analysis + draw-opengl
gui  → core + api
core → foundation + algorithm + api
draw-opengl → api + foundation
analysis → foundation + api
algorithm → foundation
api → foundation
foundation → 仅 Kotlin stdlib / JOML
```

约束：

- `foundation / algorithm / api` 不得依赖 JavaFX、LWJGL、OpenGLFX。
- `core` 不得依赖 JavaFX、LWJGL、`draw.opengl`、`analysis`、`gui`。
- `draw-opengl` 不得依赖 `core`、`gui`、`analysis`、JavaFX。
- `analysis` 不得依赖 `core`、`gui`、OpenGL。
- `gui` 不得依赖 `draw.opengl` 实现类、`analysis`、LWJGL。
- `boot` 是唯一允许依赖全部模块的装配点。
- 不允许任何循环依赖；出现 A↔B 即视为设计错误，必须调整归属。

### 3.3 模块职责

| 模块 | 负责 | 不负责 |
|---|---|---|
| foundation | Model/Mesh/Material/Transform/AnimationClip/SkinningData；EventBus、Disposable、MathUtils、ArcballMath | 场景、渲染、IO、UI |
| algorithm | method/：几何、配准、特征、点云、KdTree/SparseMatrix | 加载、渲染、UI、场景编排 |
| api | 所有跨层契约：Renderer、RenderFrame、RenderItem、MeshHandle、RenderSettings、ModelLoader/Writer、LoaderRegistry、UiDispatcher、GpuTaskQueue | 任何实现、任何框架类型 |
| draw-opengl | OpenGL 渲染实现、GPU 资源、shaders、拾取、截图、GPU 统计 | 场景语义、业务规则、UI |
| core | SceneGraph/SceneObject、相机、选择/拾取协调、Gizmo、测量、动画、命令、LOD 调度、RenderFrame 构建、设置/灯光状态 | JavaFX、LWJGL、具体 loader、具体 renderer |
| analysis | 各格式 loader/writer 实现、assimp 适配 | 场景、算法、UI、渲染 |
| gui | JavaFX 窗口/面板/菜单/工具条/视口、GLCanvas 桥、输入事件映射、配置属性适配、windows/ 原生窗口 | 场景规则、算法、渲染实现 |
| boot | main/Application、模块装配、打包、bin 输出 | 业务逻辑 |

### 3.4 包名映射

为降低一次性重命名风险，只改层名，`model / method / loader` 保留原包名：

| 原包 | 新包 | 模块 |
|---|---|---|
| `model` | `model` | foundation |
| `util.EventBus / Disposable / MathUtils / ArcballMath / AABB` | `util` | foundation |
| `method` | `method` | algorithm |
| `method.common.TangentGenerator` | `util` | foundation（ObjLoader 依赖它，避免 analysis → algorithm） |
| `view.renderer` | `draw.opengl` | draw-opengl |
| `graphics` | `draw.opengl.graphics` | draw-opengl |
| `util.GpuPicker / Screenshot / GlTaskQueue` | `draw.opengl` 内部 | draw-opengl |
| `controller` | `core` | core |
| `scene.project` | `core.project` | core |
| `transformed` | `core.transformed` | core |
| `util.RayPicker` | `core.interaction` | core |
| `loader` | `loader` | analysis |
| `view.ui` | `gui` | gui |
| `util.FileDialog` | `gui.util` | gui |
| `util.Config` | `gui.settings`（JavaFX 适配器） | gui |
| `windows`（Java） | `windows` | gui |
| `App.kt` | `com.bingbaihanji.fxgl3d.AppKt` | boot |

资源归属：

| 资源 | 归属 |
|---|---|
| `shaders/` | draw-opengl |
| `styles/`、`icon/` | gui |
| `logback.xml` | boot |
| `.fxgl3d_tex/` | draw-opengl（纹理缓存资源） |
| `Fox.glb` 示例 | gui（示例资源，若确认无引用可删除） |

## 4. fxgl3d-api（纯 Java 契约层）

### 4.1 设计原则

- 模块内**只有 Java 源码**，不挂 Kotlin 插件，避免同模块混合编译顺序问题。
- 接口、抽象类、DTO 一律 Java；实现模块保持 Kotlin。
- 不可变 DTO 用 Java 17 `record`；需要每帧复用的帧对象用普通 `class` + `reset()`，明确线程归属。
- 包级 `@NullMarked`（JSpecify 1.0），避免 Kotlin 侧拿到失控平台类型。
- Java getter 命名（`getX()` / `isX()`）优先，便于 Kotlin 侧以属性语法访问。
- 不暴露 Kotlin 专有特性：默认参数、扩展函数、data class copy、协程、`kotlin.Pair`。
- 长字段设置对象按职责拆分，并提供 builder / 静态默认值工厂。

> 说明：api 模块会引用 foundation 中的 Kotlin `Model`/`Material` 类型（Java 编译依赖 foundation 产物，Maven reactor 顺序保证）。这是有意允许的边界；**不把 model 数据类改写成 Java**——Java 直接引用 Kotlin 编译产物是可行且已被用户确认的方案，搬迁 model 只会增加调用点改动量。

### 4.2 `api.draw`（接口）/ `api.structure`（数据）

`api.draw` 只保留绘制端口接口：`Renderer`、`MeshHandle`、`GpuTaskQueue`。
所有帧/材质/光源/设置/统计等数据契约放在 `api.structure`（`RenderFrame`、`RenderItem`、`RenderSubMesh`、`MaterialData`、`RenderSettings`、`OverlayData`、`RenderStats`、`ImageData` 等）。

更换绘制引擎时只需实现 `api.draw.Renderer` 及必要的 `MeshHandle` 实现，并消费 `api.structure` 的数据；例如 CPU 软件光栅化或 JavaFX Canvas 后端都可以在保留 core 的前提下实现。

核心类型：

```java
public interface Renderer {
    void init();
    void resize(int width, int height);
    void render(RenderFrame frame);
    void dispose();

    MeshHandle createMesh(RenderMeshData data);
    MeshHandle createLodMesh(RenderMeshData data, MeshHandle base);
    void destroyMesh(MeshHandle handle);
    void updateSkinnedMesh(MeshHandle handle, FloatBuffer vertexData);

    void loadEnvironmentMap(String path);
    EnvironmentStatus getEnvironmentStatus();
    void reloadShaders();

    void requestPick(int x, int y);
    int pollPickId();                 // -1 表示无结果

    ImageData readPixels();           // 截图原始像素
    RenderStats getStats();

    GpuTaskQueue getGpuTasks();
}
```

- `MeshHandle`：不透明标记接口，core 只持有句柄，不知道 VAO/VBO/GL 常量。
- `RenderMeshData`：`FloatBuffer`/`IntBuffer` + `VertexFormat` + `PrimitiveTopology` + 顶点/索引数量；只描述几何，不描述材质。
- `VertexFormat`：`STANDARD_16F`（pos3 + normal3 + uv2 + color4 + tangent4）。
- `PrimitiveTopology`：`TRIANGLES / LINES / POINTS`（core 的 `model.RenderMode` 在边界转换为该枚举）。
- `Bounds3`：Java record，替代 foundation 中的 `AABB = Pair<Vector3f, Vector3f>`，避免在 Java API 暴露 Kotlin `Pair`。
- `Rgba`：Java record（r/g/b/a float），替代 JavaFX `Color`。
- `MaterialData`：Java record/class，包含颜色、标量、opacity、shininess、各贴图路径、`materialOverride` 标记、`hasSpecularWorkflow` 等当前 pass 需要的字段。
- `LightData`：`LightType`（DIRECTIONAL/POINT）+ 方向/位置/颜色/强度/范围/是否投影。
- `RenderStats`：帧时间、GPU 时间、draw call、三角形数等快照。
- `ImageData`：宽、高、RGBA `ByteBuffer`。
- `EnvironmentStatus`：`NONE / LOADING / READY / FAILED`，供 UI 显示 HDR 加载状态。
- `GpuTaskQueue`：`void enqueue(Runnable task)`；由 draw-opengl 实现，在渲染循环开头执行。

`RenderFrame` / `RenderItem` / `OverlayData`：

- 三者都是 **GL 线程独占的可复用对象**，不是不可变 record：
  - core 在 GL 线程构建，renderer 同步消费；
  - core 为每个 `SceneObject` 缓存一个 `RenderItem`，避免每帧分配；
  - `RenderFrame` 持有可复用的 `List<RenderItem>`、光源快照、设置快照、叠加层数据。
- `RenderItem`（每个可见 `SceneObject` 一个，core 复用）：
  - `itemKey`（稳定身份，供 OcclusionCuller 保留 1 帧延迟状态）、`pickId`；
  - `visible`、`transparent`、`materialOverride`；
  - `modelMatrix`、`worldPosition`、`scaleX`；
  - `boundsMin/boundsMax`（`Bounds3`）、`boundingRadius`、`modelCenter`；
  - `List<RenderSubMesh>`（对应 `MeshEntry`）：
    - `baseMeshHandle` + `lodMeshHandles` + `selectedLodIndex`（**LOD 由 core 在构建帧时选定，renderer 只读**，消除 `activeLOD` 跨边界写入）；
    - `topology`、`vertexCount`、`indexCount`、`meshIndex`；
    - 9 个贴图路径（diffuse/normal/metallicRoughness/ao/emissive/specular/opacity/roughness/metallic）；
    - `opacity`、`shininess`、`normalBumpMultiplier`、`hasSpecularSourceMaterial`；
    - 材质标量：`specularColor`、`emissiveFactor`、`metallic`、`roughness`、`ao`。
  - 蒙皮：**不携带蒙皮矩阵**；现有 CPU 蒙皮继续在 core 计算，经 `Renderer.updateSkinnedMesh(handle, vertexData)` 更新 VBO（与现行为一致）。
  - 阴影：沿用现状（所有可见对象用 base handle 进入 shadow pass，无 per-object 开关）。
  - 各 pass 的句柄约定：Geometry/PBR 用 `selectedLodIndex` 对应句柄；Outline/Wireframe/Normal/Shadow/Pick 用 `baseMeshHandle`。
- `RenderFrame`：
  - `viewMatrix`、`projectionMatrix`、`viewportWidth/Height`；
  - `cameraPosition`、`cameraTarget`、`cameraForward/Up/Right`（shadow CSM 用）；
  - `cameraNear`、`cameraFar`、`cameraFov`、`orthographic`、`targetDistance`（shadow pre-pass 用，renderer 不再访问 `ArcballCamera`）；
  - 光源快照：`ambientColor`、方向光 ≤4（direction/color/intensity/castsShadows）、点光 ≤8（position/color/intensity/attenuation）；
  - `items: List<RenderItem>`；
  - `selectedPickId`、`suppressOutline`；
  - `overlay`、`settings`、`frameTimeNanos`（测量吸附点淡出用，替代 renderer 内部 `System.nanoTime`）。
- `OverlayData`：
  - 网格：`gridVisible`、`gridCenterX/Z`、`gridSize`、`gridStep`、`gridVersion`（core 场景范围变化时递增，renderer 据此重建 VAO）；
  - `axesVisible`、`boundingBoxVisible`；
  - 测量：`measurements`（points + color）、`pendingPoints`、`previewPoint`、`snapPoints`（pos + placedAtNanos）、`showMeasurements`；
  - trackball：`showTrackball`、`trackballCenter`、`trackballRadius`；
  - gizmo：当前 TranslationGizmo 为死代码，不进入契约；若未来复活再补。
- `RenderSettings`：不可变快照，字段与现有 `RenderConfig` 渲染消费项一一对应：
  - `DebugSettings`：`showWireframe/showNormals/showBoundingBox/showGrid/showCoordinateAxes/showMeasurements/showTrackball/pointSize/normalLength`；
  - `PipelineSettings`：`usePBR/postProcessing/msaaSamples/showTexture/cullFace/occlusionCulling/lodEnabled/lodDistances/clipPlaneEnabled/clipNormalX/Y/Z/clipOffset`；
  - `ColorSettings`：`backgroundColor/baseColor/fogColor`（`Rgba`，不用 JavaFX `Color`）；
  - `LightingSettings`：`ambientStrength/emissiveIntensity`（环境色来自光源快照）；
  - `FogSettings`：`fogMode/fogDensity/fogColor/fogHeightFalloff`；
  - `PostProcessSettings`：`ssaoEnabled/ssaoSamples/ssaoRadius/ssaoIntensity`、`ssrEnabled/ssrMaxDistance/ssrStepSize/ssrThickness/ssrMaxSteps/ssrFadeEdge`、`bloomEnabled/bloomThreshold/bloomIntensity`、`fxaaEnabled/tonemapEnabled`；
  - `EnvironmentSettings`：`showSkybox/skyboxMode`；
  - 非渲染项（`rotationSensitivity/autoRotate/autoRotateSpeed/showStats/emissiveColor`）留在 core/gui 的 `AppSettings`，不进 `RenderSettings`。
  - 每类提供 `defaults()` 与 builder；core 用 `AtomicReference<RenderSettings>` 保存当前快照。

### 4.3 `api.loader`

```java
public record LoadedModel(
        Model model,
        List<AnimationClip> animations,
        @Nullable SkinningData skinningData,
        Map<String, String> boneToNode) {
    public static LoadedModel of(Model model) { ... }
}

public interface ModelLoader {
    List<String> getExtensions();
    LoadedModel load(String path);
    ModelInfo probe(String path);
}

public interface ModelWriter {
    String getExtension();
    void write(Model model, String path);
    void write(Model model, Transform transform, String path);
}
```

- `LoadedModel` 收口 `GltfLoader.lastAnimations/lastSkinData/lastBoneToNode` 这一 side-channel；core 不再做 `loader is GltfLoader` 强转。
- `ModelInfo`、`ModelLoadException`、`UnsupportedFormatException` 改为 Java 类型。
- `ModelWriter.write(Model, String)` 在 Java 接口中提供 default 实现，委托到 `write(Model, new Transform(), String)`，保留现有调用习惯。
- `LoaderRegistry` 改为 Java 的通用注册表（扩展名 → `ModelLoader`），不包含任何具体 loader。
- 具体 loader 的默认工厂放在 analysis（`LoaderRegistryFactory.createDefault()`），由 boot 调用。
- `GltfLoader` 的 assimp 依赖只存在于 analysis；Android 需要提供替代实现（本轮不做）。

### 4.4 `api.platform`

```java
public interface UiDispatcher {
    void post(Runnable task);
    boolean isUiThread();
}
```

- core 的 `runOnFx()` / `TaskRunner.runOnFx()` 改为 `UiDispatcher.post()`。
- gui 用 `Platform.runLater` 实现 `JavaFxUiDispatcher`。
- 文件选择、剪贴板、窗口生命周期等仍由 gui 负责，不下沉到 core。

### 4.5 线程与生命周期规则

| 操作 | 线程 | 说明 |
|---|---|---|
| `Renderer.init/resize/render/dispose` | GL 渲染线程 | gui 的 GLCanvas 回调驱动 |
| `createMesh/createLodMesh/destroyMesh` | GL 线程，或通过 `GpuTaskQueue` | core 在渲染循环的统一上传阶段调用 |
| `requestPick/pollPickId` | GL 线程 | `pollPickId` 在 `render()` 之后调用 |
| `readPixels` | GL 线程 | 截图在渲染帧末尾执行 |
| `loadEnvironmentMap` | 任意线程 | renderer 内部排队，在渲染线程完成 GPU 上传 |
| `reloadShaders` | GL 线程 | 或通过队列；失败回退旧 shader |
| `getStats` | 任意线程 | 返回不可变快照 |
| `RenderFrame` 构建/消费 | GL 线程 | 单线程独占，可复用对象 |
| `UiDispatcher.post` | 任意线程 | gui 实现切回 UI 线程 |

GPU 资源生命周期：

1. 后台线程解析模型 → `Model`（CPU 数据）。
2. core 创建 `SceneObject`，`prepareGPUData()` 准备 CPU 缓冲，置 `needsGpuUpload`。
3. GL 线程调用 `SceneObject.upload(renderer)` → `renderer.createMesh(...)`，得到 `MeshHandle`。
4. 渲染时 core 组装 `RenderItem`，renderer 只操作句柄。
5. 卸载时 core 在 GL 线程调用 `renderer.destroyMesh(...)`；纹理由 renderer 内部缓存与释放。

## 5. fxgl3d-draw-opengl

- 迁入：`view/renderer` 全部 29 个文件、`graphics` 5 个文件、`util/GpuPicker`、`util/Screenshot`、`util/GlTaskQueue`、`resources/shaders`。
- 实现 `OpenGlRenderer : Renderer`；`init()` 在 GLCanvas `onInit` 时调用。
- pass 改造：`GeometryPass`、`PBRPass`、`OutlinePass`、`WireframePass`、`NormalPass`、`OverlayPass` 不再接收 `SceneObject`/`SceneGraph`，改为消费 `RenderFrame` / `RenderItem`。
- 后端内部保留：
  - `LightManager`（由 `RenderFrame` 的光源快照更新）；
  - `ShadowMap`（CSM）；
  - `EnvironmentMap`（HDR/EXR 解析、IBL）；
  - `PostProcessPipeline`（SSAO/SSR/Bloom/FXAA/ACES）；
  - `ShaderManager`（热重载、编译失败回退）；
  - `FrustumCuller` / `OcclusionCuller`（用 `RenderItem.itemKey` 保持查询状态）；
  - `GridHelper`（renderer 拥有 VAO/VBO，按 `OverlayData.gridVersion` 重建）；
  - `MeasureRenderer` / `TrackballRenderer` / `Outline` 等叠加渲染；
  - `GpuPicker` / `Screenshot` / `RenderStats` 的 GL 实现。
- **不迁入**：`GPUProfiler`（JavaFX 窗口，留在 gui，只消费 `RenderStats`）；`TranslationGizmo`、`NavGizmo`、`AxisHelper`、`UniformBuffer` 为死代码，删除而非搬迁（M5 核对无调用后执行）。
- LOD 选择逻辑从 `LODSelector` 移到 core 的 `RenderFrameBuilder`：core 计算每项 `selectedLodIndex`，renderer 只读，不再写 `MeshEntry.activeLOD`。
- 拾取：renderer 内部渲染 id buffer 并读回像素；core 只拿到 `pickId`，再映射回 `SceneObject`。
- 截图：renderer 返回 `ImageData`；gui 负责 PNG 编码与保存。
- 着色器：GLSL 330 core 留在本模块；未来 GLES 后端使用各自的 shader 集。
- **禁止**：本模块不得 import core 的 `SceneObject`/`SceneGraph`/`SceneManager`，也不得 import JavaFX。

## 6. fxgl3d-core

### 6.1 SceneManager 与装配

- 保留现有 Kotlin `object` 单例模式（全项目一致，避免为 DI 而 DI），但依赖全部外部注入：

```kotlin
object SceneManager : Disposable {
    fun init(
        loaderRegistry: LoaderRegistry,
        camera: ArcballCamera,
        renderer: Renderer,
        uiDispatcher: UiDispatcher,
        settings: SettingsStore,
    )
}
```

- 删除 `val renderer = Renderer(...)`、`gpuPicker`、`gridHelper`、JavaFX `Platform`、`ShaderManager` 引用。
- 新增门面方法，供 gui 调用：
  - `initGL()` / `tick(dt)` / `renderFrame(width, height)` / `dispose()`
  - `loadEnvironmentMap(path)` / `reloadShaders()`
  - `requestPick(x, y)` / `processPendingPick(...)`
  - `captureScreenshot(): ImageData?`
  - `getRenderStats(): RenderStats`
  - 现有模型加载/选择/动画/项目/算法方法保持不变。
- `TaskRunner`、`ModelImporter`、`AlgorithmController` 的 `runOnFx` 改走 `uiDispatcher.post`。
- `SceneManager` 持有 `Renderer` 接口，不再暴露 `lightManager` / `envMap` 等实现细节。

### 6.2 SceneObject 与资源句柄

- `SceneObject` / `MeshEntry` 删除对 `GPUBuffer`、`Texture`、`TextureCache`、`GL_*` 的依赖：
  - `MeshEntry(handle: MeshHandle, lodHandles: List<MeshHandle>?, material: MaterialData, pickId: Int)`
  - `PendingMesh` 保留 CPU 顶点/索引缓冲、材质路径与标量；`renderMode` 改为 `PrimitiveTopology`。
  - `prepareGPUData()` 只准备 CPU 数据；`upload(renderer)` 在 GL 线程创建句柄。
  - `dispose(renderer)` 在 GL 线程销毁句柄。
  - `skinAndUpdate(renderer, boneMatrices, skinData)` 保留现有 CPU 蒙皮逻辑，但把 `glBufferSubData` 改为 `renderer.updateSkinnedMesh(handle, vertexData)`。
  - `MeshEntry` 必须保留**原始 `PendingMesh` 贴图路径**（不能只保留成功加载后的路径），renderer 按路径自行加载/缓存/释放纹理。
  - 删除 `boundingBoxVao/boundingBoxVbo`；包围盒由 `RenderItem.bounds` + overlay 开关驱动 renderer 绘制（renderer 可缓存单位包围盒线框并按 bounds 缩放）。
  - LOD 的 CPU 数据仍由 core 生成，上传后句柄存入 `MeshEntry.lodHandles`；`selectedLodIndex` 由 core 构建帧时计算。
  - `ModelImporter` 不再写入 `renderer.modelCenter/trackballRadius`；改为返回 `ImportResult(modelCenter, boundingRadius, trackballRadius)`，由 `SceneManager` 保存并进入 `RenderFrame`/`OverlayData`。
- 纹理只保留路径；renderer 内部 `TextureCache` 按路径引用计数加载/释放。

### 6.3 RenderFrame 构建

- 新增 core 内部 `RenderFrameBuilder`：
  - 复用 `RenderFrame`、`RenderItem`、列表，避免每帧分配。
  - 每帧更新：相机 view/proj/位置/朝向/near/far/fov/ortho、视口、光源快照、`RenderSettings` 快照、每个可见 `SceneObject` 的 `RenderItem`、叠加层数据、选中 pickId、`frameTimeNanos`。
  - LOD：用现有 `LODSelector` 逻辑（距离阈值）在 core 计算每个 `RenderSubMesh.selectedLodIndex`；renderer 不再写 `activeLOD`。
  - 网格：core 保存 `gridSize/gridStep/gridCenter`，场景范围变化时递增 `gridVersion`；renderer 据此重建网格 VAO。
  - `OverlayData` 从 `MeasurementOverlayState`、`GizmoController`、`SceneGraph` 的测量/预览/吸附点组装。
- `SceneGraph` 与 `SceneObject` 的读写仍按现有线程规则；`RenderFrame` 只在 GL 线程构建与消费。
- 测量/预览/吸附点从 `SceneGraph` 拆到 core 的 `MeasurementOverlayState`，由 `RenderFrameBuilder` 填入 `OverlayData`，`SceneGraph` 不再依赖 `MeasureManager.SnapPoint`。
- `EventBus.subscribeUI` 移到 gui 侧适配器；core 的 `EventBus` 只保留纯发布/订阅。

### 6.4 设置与灯光

- `SettingsStore`（core）：
  - `AtomicReference<RenderSettings>` 保存渲染设置的不可变快照；
  - `AtomicReference<AppSettings>` 保存 autoRotate 等应用设置；
  - 提供 Kotlin 便捷更新方法（如 `updateDebug { it.copy(...) }` 的等价扩展）。
- GUI 的 JavaFX 属性适配器（原 `Config`）在 gui 模块：
  - 暴露 `SimpleBooleanProperty` / `SimpleDoubleProperty` 供 UI 绑定；
  - 监听器变化时写回 `SettingsStore`；
  - 初始化时从 `SettingsStore` 读取。
- `LightingState`（core）：环境光、方向光列表、点光列表；`LightingDialog` 编辑该状态；每帧生成 `List<LightData>` 快照。
- 环境贴图：gui 菜单设置路径，core 调 `renderer.loadEnvironmentMap(path)`；renderer 内部异步加载。

### 6.5 交互与命令

- `ArcballCamera`、`Projection`、`GizmoController`、`MeasureManager`、`CommandHistory`、`AnimationPlayer` 保留在 core。
- `InputHandler` 留在 gui：把 JavaFX 鼠标/键盘事件映射为 core 的语义调用（旋转/平移/缩放/拾取/gizmo 拖拽/测量/撤销重做/快捷键）。
- `RayPicker` 从 util 移到 `core.interaction`；GPU 拾取由 renderer 提供，core 负责 pickId → SceneObject 回查。
- `ShaderManager` 热重载由 `InputHandler` 快捷键调用 `SceneManager.reloadShaders()`，gui 不 import 实现类。

### 6.6 动画与 LOD

- `AnimationPlayer` 继续在 core 计算局部变换与 CPU 蒙皮；蒙皮后的顶点数据经 `renderer.updateSkinnedMesh` 上传，core 不直接调用 GL。
- LOD 生成仍在处理线程池（`method` 的 QEM / 点云抽样）；CPU 数据经 `GpuTaskQueue` 上传到 renderer。
- LOD 选择（距离阈值）移到 core 的 `RenderFrameBuilder`，每帧计算 `selectedLodIndex`；renderer 只读。`Config.render.lodEnabled` → `PipelineSettings.lodEnabled`。
- 统计：renderer 产出 `RenderStats`（draw calls/三角形/点数/帧时间），gui 通过 core 门面读取；`ViewportPanel` 不再遍历 `SceneObject.entries` 统计。

## 7. fxgl3d-analysis

- 迁入 `loader/`（GltfLoader、ObjLoader、StlLoader、PlyLoader、PcdLoader、ObjWriter、StlWriter、internal/）。
- 实现 `api.loader.ModelLoader` / `ModelWriter`；`ModelInfo`、异常使用 api 中的 Java 类型。
- 新增 `LoaderRegistryFactory.createDefault()`（Kotlin），注册全部内置 loader；boot 调用并注入 core。
- `GltfLoader` 继续使用 LWJGL assimp；该依赖只在本模块。
- `ObjLoader` 等纯 Kotlin 解析器保留，便于未来 Android 复用。
- **Android 限制**：assimp 与 `File` 路径在 Android 不可用；未来需要 analysis 的 Android 适配实现（纯 Kotlin glTF 解码器 / 资源流访问）。本轮不做。

## 8. fxgl3d-gui

- 迁入 `view/ui/`（MainWindow、panels、menu、toolbar、viewport、profiler、DarkTheme）、`windows/`（Java）、`util/FileDialog.kt`、`util/Config.kt`（JavaFX 适配器）。
- `MainWindow` 不再构造 `SceneManager`/`ArcballCamera`；由 boot 创建后注入。面板继续通过 `sceneManager` 实例调用 core 门面。
- `ViewportPanel`：
  - 仍使用 `GLCanvas`（OpenGLFX-LWJGL）负责 JavaFX ↔ OpenGL 互操作；
  - `onInit` → `sceneManager.initGL()`；
  - `onReshape` → 更新相机视口；
  - `onRender` → `sceneManager.tick(dt)` + `sceneManager.renderFrame(w, h)`；
  - 不再直接调用 `GlTaskQueue.processPending`（renderer 在 `render()` 内自行排空队列）、不再直接调用 `Screenshot`；
  - `onDispose` → `sceneManager.dispose()`。
- `InputHandler`：不再 import `ShaderManager` / 直接调用 renderer；改为 core 门面方法。
- `LightingDialog`：编辑 `LightingState`，不访问 `renderer.lightManager`。
- `MainMenuBar`：HDR 加载走 `sceneManager.loadEnvironmentMap(path)`。
- `StatsOverlay` / `GPUProfiler`：读取 `RenderStats` 快照；`GPUProfiler` 仍是 JavaFX 窗口，留在 gui，不迁入 draw-opengl。
- GUI 不依赖 analysis / draw-opengl；刷新率/帧驱动由 gui 负责，业务与渲染编排在 core。

## 9. fxgl3d-boot

- `App.kt`（包名保持 `com.bingbaihanji.fxgl3d`，主类 `com.bingbaihanji.fxgl3d.AppKt`）：
  - 保留 `prism.*` 系统属性配置；
  - `FxWindowFactory.register()`；
  - 构造 `LoaderRegistry`（analysis 工厂）、`OpenGlRenderer`（draw-opengl）、`JavaFxUiDispatcher`（gui）、`SettingsStore`（core）；
  - `SceneManager.init(...)`；
  - 构造 `MainWindow(stage, sceneManager, camera)` 并显示。
- 装配顺序固定：foundation → api → renderer/loader → core → gui；禁止 gui 内部隐式初始化 core。
- 打包：
  - `maven-jar-plugin`：`finalName = fxgl3d-1.0-SNAPSHOT`、`Main-Class = com.bingbaihanji.fxgl3d.AppKt`、`classpathPrefix = libs/`。
  - `maven-dependency-plugin`：复制全部依赖（含模块 jar）到 `target/libs`。
  - `maven-antrun-plugin`：复制 boot jar 到根 `bin/`，依赖到 `bin/libs/`（路径用 `${maven.multiModuleProjectDirectory}`）。
  - 最终产物仍为 `bin/fxgl3d-1.0-SNAPSHOT.jar` + `bin/libs/`。

## 10. Maven 构建

### 10.1 Parent POM

- `artifactId = fxgl3d-parent`，`packaging = pom`，`version = 1.0-SNAPSHOT`。
- `dependencyManagement`：Kotlin stdlib、JOML、JavaFX 17.0.6、LWJGL BOM 3.3.6、OpenGLFX-LWJGL 4.2.3、Gson、Logback/slf4j、ByteBuddy、JNA、JSpecify、JUnit 5。
- `pluginManagement`：maven-compiler（release 17）、kotlin-maven-plugin（2.3.0，JVM target 17，sourceDirs 含 kotlin/java）、jar、dependency、antrun。
- Kotlin 模块应用 kotlin 插件；`fxgl3d-api` 仅用 maven-compiler-plugin。
- 注意混合编译：gui 的 `windows/`（Java）不得引用 Kotlin 类型，保持当前可编译状态；如需混合依赖，再显式配置 Kotlin 先编译。

### 10.2 各模块依赖

| 模块 | 主要依赖 |
|---|---|
| foundation | kotlin-stdlib、JOML、JSpecify（可选） |
| algorithm | foundation、JOML、slf4j-api |
| api | foundation、JOML、JSpecify |
| draw-opengl | api、foundation、LWJGL core/opengl/stb/tinyexr + natives-windows、slf4j-api |
| core | foundation、api、algorithm、JOML、Gson、slf4j-api |
| analysis | foundation、api、LWJGL core/assimp + natives-windows、slf4j-api |
| gui | core、api、JavaFX base/graphics/controls/fxml（含 win classifier）、OpenGLFX-LWJGL、slf4j-api、ByteBuddy、JNA |
| boot | gui、core、analysis、draw-opengl、api、foundation、logback-classic |

### 10.3 构建命令

```bash
mvn -q clean package                      # 全模块构建 + boot 打包 + bin 输出
mvn -pl fxgl3d-boot -am package           # 只构建 boot 及其依赖
mvn -pl fxgl3d-core -am compile           # 单模块编译
mvn test                                  # 现有测试
java -jar bin/fxgl3d-1.0-SNAPSHOT.jar
```

## 11. 迁移阶段（绞杀者模式）

每个阶段结束必须 `mvn -q -DskipTests compile`（或 package）通过；M4/M5/M7/M8 结束追加一次人工启动冒烟。

### M0 基线

- 记录当前 `mvn clean package`、`java -jar` 启动、加载一个模型的结果。
- 不修改代码。

### M1 多模块骨架

- 根 pom 改为 parent；现有 `src/`、资源、测试迁入 `fxgl3d-boot`（临时单体）。
- boot 继承现有打包配置；根目录 `mvn package` + `java -jar` 仍可用。
- 验证：构建、打包、启动、加载模型。

### M2 foundation

- 创建 `fxgl3d-foundation`：迁入 `model/`、`util/EventBus.kt`、`Disposable.kt`、`MathUtils.kt`（含 `AABB` typealias）、`ArcballMath.kt`。
- 同步把 `method/common/TangentGenerator.kt` 移到 foundation 的 `util` 包（ObjLoader 依赖它；避免 analysis → algorithm），并更新 `ObjLoader` 的 import。
- boot 依赖 foundation；删除 boot 内重复源码。
- 验证编译。

### M3 algorithm

- 创建 `fxgl3d-algorithm`：迁入 `method/`。
- boot 依赖 algorithm。
- 验证编译。

### M4 api + 契约改造（仍在 boot 单体）

> 本阶段 core 归属的代码（`controller` 等）暂留 boot，M7 再整体迁出；此处的"core 侧"指职责归属，不是模块位置。

- 创建 `fxgl3d-api`（纯 Java）：全部接口/DTO（第 4 节）。
- 在 boot 内完成契约改造：
  - `SceneObject` 改持 `MeshHandle`，删除 GL 依赖；
  - `Renderer`/passes 改为消费 `RenderFrame`/`RenderItem`；
  - `Config` 引入 `RenderSettings` 快照与设置存储；
  - 灯光状态移到 core 侧；
  - `SceneManager` 改为注入 `Renderer`；删除 `GpuPicker`/`GridHelper` 直接持有；
  - 新增 `UiDispatcher` 并替换 `Platform.runLater`。
- M4 前先列出 pass 输入清单（第 4.2 节 RenderItem 字段）逐项核对。
- 验证：编译 + 启动 + 一个模型/一个算法操作。

### M5 draw-opengl

- 创建 `fxgl3d-draw-opengl`：迁入 `graphics/`、`view/renderer/`、`shaders/`、`GpuPicker`/`Screenshot`/`GlTaskQueue`。
- 实现 `OpenGlRenderer : Renderer`；boot 注入。
- 验证：编译 + 启动 + PBR/Phong/线框/后处理/IBL/阴影冒烟。

### M6 analysis

- 创建 `fxgl3d-analysis`：迁入 `loader/`（含 internal）与 loader 测试。
- `LoaderRegistry` 改用 api 的 Java 类型；新增 `LoaderRegistryFactory.createDefault()`。
- boot 通过工厂注入 core。
- 验证：编译 + 各格式加载（OBJ/STL/PLY/PCD/GLB）。

### M7 core

- 创建 `fxgl3d-core`：迁入 `controller/` → `core`、`scene/project/` → `core.project`、`transformed/` → `core.transformed`、`util/RayPicker` → `core.interaction`。
- 删除 core 内 JavaFX/LWJGL/具体 renderer/具体 loader 引用；`SceneManager` 注入装配；`SettingsStore`/`LightingState`/`RenderFrameBuilder` 落地。
- boot 暂时仍含 gui 代码；验证编译 + 启动 + 交互冒烟。

### M8 gui

- 创建 `fxgl3d-gui`：迁入 `view/ui/` → `gui`、`windows/`、`FileDialog`、`Config` 适配器。
- `MainWindow` 改为接收 core 依赖；`ViewportPanel` 改为 core 门面驱动；`InputHandler`/`LightingDialog`/`MainMenuBar` 去除 renderer 内部访问。
- boot 装配 gui；验证启动与完整冒烟。

### M9 收尾

- boot 只保留 `App.kt`、装配类、打包配置；删除临时单体残留。
- 增加 `scripts/check-architecture.sh` 边界检查。
- 更新 `CLAUDE.md`：模块图、构建命令、依赖规则；更新本 spec 状态。
- 运行完整验收。

## 12. 验收标准

### 12.1 构建

- 根目录 `mvn clean package` 成功。
- `java -jar bin/fxgl3d-1.0-SNAPSHOT.jar` 启动。
- `mvn test` 现有测试通过（不新增测试类）。

### 12.2 模块边界

`scripts/check-architecture.sh` 检查：

- `foundation / algorithm / api`：无 `javafx`、`org.lwjgl`、`com.huskerdev`。
- `core`：无 `javafx`、`org.lwjgl`、`com.bingbaihanji.fxgl3d.draw.opengl`、`...analysis`、`...gui`。
- `draw-opengl`：无 `...core`、`...gui`、`...analysis`、`javafx`。
- `analysis`：无 `javafx`、`org.lwjgl.opengl`、`...core`、`...gui`、`...algorithm`。
- `gui`：无 `...draw.opengl`、`...analysis`、`org.lwjgl` 直接导入。
- `boot`：允许全部。
- 任一违规退出非 0。

### 12.3 功能冒烟（人工）

1. 启动主窗口，原生窗口样式正常。
2. 打开 OBJ / STL / PLY / PCD / GLB（含动画）。
3. 旋转、平移、缩放、惯性。
4. 左键/右键拾取、选择、gizmo 拖拽。
5. 线框、法线、包围盒、网格、坐标轴、测量显示切换。
6. PBR/Phong 切换；HDR/IBL 加载；CSM 阴影；SSAO/SSR/Bloom/FXAA/Tonemap 开关。
7. 距离/角度测量。
8. 截图保存。
9. 工程保存/加载。
10. 至少一项算法处理（法线估计/简化/重建等）。
11. 关闭窗口无异常日志、无资源泄漏报警。

### 12.4 行为不变

- 渲染结果、交互手感、算法输出与重构前一致（允许无关紧要的浮点差异）。
- 不修与架构无关的 bug，不新增功能。

## 13. 风险与缓解

| 风险 | 缓解 |
|---|---|
| `RenderItem` 漏字段导致 draw-opengl 反向依赖 core | M4 前列出 pass 输入清单，逐项对照；边界脚本兜底 |
| 每帧构造 DTO 造成 GC 压力 | `RenderFrame`/`RenderItem` 可复用 + GL 线程独占；只对设置/灯光建不可变快照 |
| Java API 样板代码膨胀（长字段 Settings） | 按职责拆分 record + builder/静态工厂；只在 api 放契约 |
| Kotlin ↔ Java 空安全/默认参数差异 | JSpecify `@NullMarked`；Java getter 命名；不暴露 Kotlin 专有类型 |
| Maven 混合编译顺序 | api 纯 Java；gui 的 Java 不引用 Kotlin；必要时显式配置 Kotlin 先编译 |
| 静态单例初始化顺序 | boot 统一装配；`SceneManager.init` 只执行一次；gui 不做隐式初始化 |
| 资源打包丢失（shaders/styles/icon） | 资源随模块 jar 进 classpath；M5/M8 启动验证；manifest classpath 包含全部模块 |
| GPU 资源跨模块释放时机 | 所有创建/销毁在 GL 线程或 `GpuTaskQueue`；core 不持有 GL id |
| 纹理生命周期泄漏 | draw-opengl 内部按路径/句柄做引用计数，`destroyMesh` 时释放对应纹理；不允许 renderer 生命周期级只增不减 |
| 截图编码进入 core | core 只返回 `ImageData`（RGBA ByteBuffer）；PNG 编码/文件写入由 gui 的 `ScreenshotSaver` 完成，避免 `java.desktop` 进入 core |
| pass 重写引入渲染回归 | 每阶段人工冒烟对照 M0 基线；不顺手改渲染逻辑 |
| Android 预期过高 | 明确 analysis 也需 Android 适配（assimp/File），core/algorithm 可复用 |

## 14. 非目标

- 不实现 Vulkan / OpenGL ES 后端；只保证契约可被未来后端实现。
- 不做全量 RHI（不抽象 Buffer/Texture/Shader/Pipeline/CommandBuffer 层）。
- 不做 Android 工程、不改 JavaFX 为其他 GUI。
- 不引入 DI 框架、协程重构、DSL/主题系统。
- 不做与本次架构无关的功能、性能优化、bug 修复。
- 不主动新增测试类；验证以编译 + 人工冒烟为主。
- 不做 `model / method / loader` 的包名重命名（只做第 3.4 节列出的层名映射）。
