# CLAUDE.md

本文件为 Claude Code（claude.ai/code）在此仓库中工作时提供指导。

## 构建与运行

```bash
mvn compile          # 编译
mvn test             # 运行测试
mvn package          # 打包 JAR（将依赖复制到 target/libs/）
```

运行单个测试类：
```bash
mvn test -Dtest=com.bingbaihanji.fxgl3d.loader.ObjLoaderTest
```

应用入口点：`com.bingbaihanji.fxgl3d.AppKt`（`App.kt` 中的 Kotlin `main()` 函数）。

## 架构

一个 3D 模型查看器桌面应用 —— UI 使用 Kotlin + JavaFX 21，渲染使用 LWJGL 3.3.6 + OpenGL 3.3 Core，Maven 构建。

**分层架构（自上而下，每层仅依赖其下层）：**

```
UI (JavaFX) → Scene → Renderer → Model → Loader
                    ↘ Camera
              Infrastructure (EventBus, Config, GPUBuffer, Texture) — 被所有层使用
```

- **`App.kt`** — JavaFX `Application` 入口。创建 `LoaderRegistry` 和 `MainWindow`。
- **`ui/`** — `MainWindow` 组装完整的 BorderPane 布局。`ViewportPanel` 封装 `GLCanvas`（来自 OpenGLFX-LWJGL），委托 `InputHandler`（鼠标/键盘事件）和 `ViewportContextMenu`（右键菜单）。`ViewingAxes` 为视口右上角的 2D 方向指示器。`StatsOverlay` 显示帧率等性能统计。`NavGizmo` 绘制视角方向立方体。
- **`scene/`** — `SceneManager` 核心编排：管理 `SceneGraph`（`SceneObject` 的扁平列表，由 `ReentrantReadWriteLock` 保护）、`Renderer`、`GridHelper`、`AxisHelper`、`GizmoController`（Gizmo 拖拽状态机）、`AnimationPlayer`。`ModelImporter` 封装模型加载 + 相机/网格自动适配。`SceneObject` 将 `Model` 与 `Transform` 包装在一起，通过 `prepareGPUData()` → `uploadToGPU()` 延迟构建 GPU 缓冲区（在渲染循环的 GL 线程上调用）。
- **`renderer/`** — `Renderer` 每帧按顺序分派多个渲染通道。`ShaderManager` 缓存从 `resources/shaders/` 加载的已编译 `ShaderProgram` 实例，按 F5 触发热重载。每个通道通过 `ShaderManager.get("phong_multi_light")` 按名称获取着色器 —— 名称与 `resources/shaders/` 中的文件名前缀匹配。
  - **`pass/`** — 渲染通道：`GeometryPass`（Phong 多光源）、`PBRPass`（PBR + IBL + 阴影）、`OutlinePass`（选中轮廓）、`WireframePass`、`NormalPass`、`OverlayPass`（网格/坐标轴/包围盒）。
  - **`post/`** — 后处理管线：`PostProcessPipeline` 管理双 FBO 乒乓切换，按序执行 SSAO → Bloom → FXAA → ACES Tonemap。支持 MSAA（通过 multisample RBO 实现，resolve 到 sceneFBO 后再后处理）。
  - `LightManager` — 方向光 + 点光源管理。
  - `ShadowMap` — 方向光阴影映射（2048×2048 深度纹理，正交投影）。
  - `SkyboxRenderer` — 天空盒绘制（程序化 / HDR 等距柱状投影两种模式）。
  - `FrustumCuller` — 视锥体裁剪。
  - `TrackballRenderer` — 选中对象周围的旋转参考球。
  - `UniformBuffer` — UBO 抽象。
  - `NavGizmo` — 视角方向操纵杆。
- **`camera/`** — `ArcballCamera`：基于四元数的 arcball 旋转（左键拖拽）、平移（中键拖拽或 Shift+左键拖拽）、滚轮缩放。屏幕坐标 → 球面投影算法委托给 `ArcballMath.projectToSphere()`（MeshLab 风格双曲面投影）。视图/投影矩阵在参数变化时重新计算，每帧重新获取。`Projection` 定义透视/正交投影参数。
- **`model/`** — 数据类：`Model`（名称、`Mesh` 列表、`Material` 列表、包围盒 AABB）、`Mesh`（顶点、索引、`RenderMode`）、`Vertex`（位置/法线/纹理坐标/颜色）、`Transform`（位置/旋转/缩放 → 通过 JOML 生成 `Matrix4f`）。
- **`loader/`** — `ModelLoader` 接口，包含 `load(path): Model` 和 `probe(path): ModelInfo`。`LoaderRegistry` 将文件扩展名映射到加载器。内置加载器：`GltfLoader`（基于 assimp，支持 glTF 动画和蒙皮）、`ObjLoader`、`StlLoader`、`PlyLoader`、`PcdLoader`。导出端：`ModelWriter` 接口，`ObjWriter` 和 `StlWriter` 实现。
- **`graphics/`** — GPU 资源：`GPUBuffer`（VAO/VBO/EBO）、`Texture`、`EnvironmentMap`（IBL 环境贴图：HDR 等距柱状 → 立方体贴图 → 辐照度图 → 预过滤图 → BRDF LUT）。`ScreenQuad` 为共享的全屏四边形 VAO 单例（所有后处理效果共用）。
- **`animation/`** — `AnimationPlayer` 在 `SceneObject` 上播放 `AnimationClip`（矢量线性插值 + 四元数 SLERP）。`SkinningData` 持有骨骼蒙皮矩阵数据。
- **`scene/project/`** — `ProjectFile` 使用 Gson 实现项目（场景状态）的 JSON 序列化/反序列化。
- **`util/`** — `EventBus`（类型化发布/订阅，解耦 UI ↔ Scene 层）、`Config`（渲染设置，使用 `@Volatile` 保护跨线程可见性）、`Disposable` 接口（GPU 资源清理）、`RayPicker`（射线-三角形相交拾取）、`ArcballMath`（球面投影数学工具）、`Screenshot`（截屏）、`FileDialog`（文件选择对话框封装）。

### 每帧渲染流程

清屏 → 天空盒（可选）→ 视锥体裁剪 → 阴影深度预通道（PBR 模式下有投射阴影的方向光）→ 不透明物体排序绘制（PBRPass 或 GeometryPass）→ 半透明物体按深度降序绘制 → OutlinePass（选中对象）→ WireframePass（可选）→ NormalPass（可选）→ OverlayPass（网格/坐标轴/包围盒，均可选）→ TrackballRenderer → MSAA resolve（若启用）→ 后处理管线（SSAO → Bloom → FXAA → ACES Tonemap，均可单独开关）→ blit 到屏幕。

### PBR 渲染

当 `Config.render.usePBR = true` 时使用 `PBRPass`，支持：
- **IBL**：漫反射（辐照度图）+ 镜面反射（预过滤环境贴图 + BRDF LUT）
- **阴影**：方向光 shadow map（`shadowMap` 绑定到纹理单元 2）
- **多光源**：方向光（最多 4 个）+ 点光源（最多 8 个）
- **PBR 贴图**：albedo (0)、法线 (6)、金属粗糙度 (7)、AO (8)、自发光 (9)
- **Fog**：指数雾 / 高度雾，由 `Config.render.fogMode` 控制

### 后处理管线

双 FBO 乒乓切换，按注册顺序执行。各效果可通过 Config 独立开关：
- `SSAOEffect` — 屏幕空间环境光遮蔽（需要深度纹理，MSAA 激活时自动跳过）
- `BloomEffect` — 亮度提取 → 降采样 → 上采样混合（`bloomEnabled`）
- `FXAAEffect` — 快速近似抗锯齿（`fxaaEnabled`）
- `ACESToneMapEffect` — ACES 色调映射 + gamma 校正（`tonemapEnabled`）

MSAA 通过 multisample RBO（`msaaFBO`）实现，场景渲染到 MSAA FBO 后 `glBlitFramebuffer` resolve 颜色到 `sceneFBO`，再执行后处理。

### 环境贴图（IBL）

`EnvironmentMap` 加载 HDR (.hdr/.exr) 等距柱状投影图，生成：
1. 立方体贴图（equirect → cubemap）
2. 辐照度图（漫反射 IBL 卷积）
3. 预过滤环境贴图（镜面反射 IBL，多级 mipmap 粗糙度）
4. BRDF 积分 LUT（2D 纹理）

加载是异步的（在渲染线程通过 `processPendingLoad()` 完成 GPU 上传）。

### 阴影映射

`ShadowMap` 为方向光生成 2048×2048 深度贴图。从光源视角使用正交投影渲染场景深度，PBR 着色器在纹理单元 2 采样。使用 `GL_CLAMP_TO_BORDER`（边界白色 = 无阴影）。

## 线程模型

应用有两个线程：

- **JavaFX Application Thread**: UI 事件、模型加载、场景修改
- **OpenGL Rendering Thread**: 渲染循环、GPU 操作、惯性更新、后处理

跨线程共享数据保护：
- `SceneGraph` 使用 `ReentrantReadWriteLock` 保护 `objects` 列表（写锁：add/remove/clear，读锁：getVisibleObjects/allObjects）
- `Config.render` 字段使用 `@Volatile` 修饰，渲染线程每帧拍一次快照
- `SceneObject.needsGpuUpload` 使用 `@Volatile` 修饰
- `SceneManager.clearAll()` 和 `processPendingUploads()` 使用 `@Synchronized` 保护 `pendingDisposals`
- `InputHandler` 的截图字段使用 `@Synchronized` 保护

## GPU 资源生命周期

所有 GPU 对象实现 `Disposable` 接口。`SceneManager.dispose()` 级联调用 `SceneGraph` → 每个 `SceneObject` → `GPUBuffer` + `Texture`。dispose 钩子注册在 `GLCanvas.addOnDisposeEvent` 上。

## 着色器

GLSL 文件位于 `src/main/resources/shaders/`。命名规则：`<名称>.vert` + `<名称>.frag`（可选的 `<名称>.geom`）。通过 `ShaderManager.get(name)` 加载。按 F5 触发热重载，调用 `ShaderManager.reloadAll()`。

可用着色器：`phong_multi_light`、`pbr`、`shadow`、`wireframe`、`normal_viz`、`outline`、`overlay_simple`、`pointcloud`、`skybox`、`skybox_procedural`、`skybox_equirect`、`equirect_to_cubemap`、`irradiance_convolution`、`prefilter`、`brdf_lut`、`post`（后处理通用顶点着色器）、`bloom_extract`、`bloom_blur`、`bloom_composite`、`bloom_downsample`、`bloom_upsample`、`fxaa`、`tonemap`、`ssao`、`ssao_blur`、`blit`。

着色器编译错误抛出 `ShaderCompileException` —— 调用方应捕获该异常并回退到旧的着色器。

## 关键依赖

| 依赖 | 版本 | 用途 |
|---|---|---|
| Kotlin | 2.3.0 | 主要开发语言 |
| JavaFX | 21.0.10 | UI 框架 |
| LWJGL | 3.3.6 (BOM) | OpenGL 绑定 + assimp + stb + tinyexr |
| OpenGLFX-LWJGL | 4.2.3 | JavaFX ↔ OpenGL 互操作 (GLCanvas) |
| JOML | 1.10.5 | 数学库（矩阵、向量、四元数） |
| Gson | 2.11.0 | JSON 序列化（项目文件存取） |
| JUnit 5 | 5.10.1 | 测试框架 |
| Logback | 1.5.24 | 日志 |
| JSpecify | 1.0.0 | 空安全注解 |

## 代码约定

- Kotlin 代码风格：`official`。Kotlin 为主要语言，Java 21 允许作为辅助语言。
- 源码目录：`src/main/kotlin/` 和 `src/main/java/`（两者均配置为编译源根目录）。
- Kotlin 编译器 JVM 目标：17。
- `Config` 对象持有运行时的渲染设置。尚未实现持久化配置（计划使用 Java Preferences API）。
- 着色器编译错误抛出 `ShaderCompileException` —— 调用方应捕获该异常并回退到旧的着色器。
