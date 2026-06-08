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
- **`ui/`** — `MainWindow` 组装完整的 BorderPane 布局。`ViewportPanel` 封装 `GLCanvas`（来自 OpenGLFX-LWJGL），委托 `InputHandler`（鼠标/键盘事件）和 `ViewportContextMenu`（右键菜单）。`ViewingAxes` 为视口右上角的 2D 方向指示器。
- **`scene/`** — `SceneManager` 核心编排：管理 `SceneGraph`（`SceneObject` 的扁平列表，由 `ReentrantReadWriteLock` 保护）、`Renderer`、`GridHelper`、`AxisHelper`、`GizmoController`（Gizmo 拖拽状态机）。`ModelImporter` 封装模型加载 + 相机/网格自动适配。`SceneObject` 将 `Model` 与 `Transform` 包装在一起，通过 `prepareGPUData()` → `uploadToGPU()` 延迟构建 GPU 缓冲区（在渲染循环的 GL 线程上调用）。
- **`renderer/`** — `Renderer` 每帧按顺序分派 4 个渲染通道：`GeometryPass`（多光源 Phong 光照）、`WireframePass`（线框）、`NormalPass`（法线）、`OverlayPass`（网格、坐标轴、包围盒）。`ShaderManager` 缓存从 `resources/shaders/` 加载的已编译 `ShaderProgram` 实例。每个通道通过 `ShaderManager.get("phong_multi_light")` 按名称获取着色器 —— 名称与 `resources/shaders/` 中的文件名前缀匹配。`TrackballRenderer` 负责绘制选中对象周围的旋转参考球。
- **`camera/`** — `ArcballCamera`：基于四元数的 arcball 旋转（左键拖拽）、平移（中键拖拽或 Shift+左键拖拽）、滚轮缩放。屏幕坐标 → 球面投影算法委托给 `ArcballMath.projectToSphere()`（MeshLab 风格双曲面投影）。视图/投影矩阵在参数变化时重新计算，每帧重新获取。
- **`model/`** — 数据类：`Model`（名称、`Mesh` 列表、`Material` 列表、包围盒 AABB）、`Mesh`（顶点、索引、`RenderMode`）、`Vertex`（位置/法线/纹理坐标/颜色）、`Transform`（位置/旋转/缩放 → 通过 JOML 生成 `Matrix4f`）。
- **`loader/`** — `ModelLoader` 接口，包含 `load(path): Model` 和 `probe(path): ModelInfo`。`LoaderRegistry` 将文件扩展名映射到加载器。内置加载器：`GltfLoader`（基于 assimp）、`ObjLoader`、`StlLoader`、`PlyLoader`、`PcdLoader`。
- **`graphics/`** — GPU 资源：`GPUBuffer`（VAO/VBO/EBO）、`Texture`、`EnvironmentMap`（IBL 环境贴图）。`ScreenQuad` 为共享的全屏四边形 VAO 单例（所有后处理效果共用）。
- **`animation/`** — `AnimationPlayer` 在 `SceneObject` 上播放 `AnimationClip`（矢量线性插值 + 四元数 SLERP）。
- **`util/`** — `EventBus`（类型化发布/订阅，解耦 UI ↔ Scene 层）、`Config`（渲染设置：线框/法线/网格/包围盒开关、背景色、光源，使用 `@Volatile` 保护跨线程可见性）、`Disposable` 接口（GPU 资源清理）、`RayPicker`（射线-三角形相交拾取）、`ArcballMath`（球面投影数学工具）、`Screenshot`（截屏）。

**每帧渲染流程：** 清屏 → Shadow depth pre-pass（PBR 模式）→ GeometryPass（带纹理的多光源 Phong 光照）/ PBRPass → OutlinePass → WireframePass（可选）→ NormalPass（可选）→ OverlayPass（网格、坐标轴、包围盒，均可选）→ TrackballRenderer → TranslationGizmo → 后处理管线（Bloom → FXAA → ACES Tonemap）。

**GPU 资源生命周期：** 所有 GPU 对象实现 `Disposable` 接口。`SceneManager.dispose()` 级联调用 `SceneGraph` → 每个 `SceneObject` → `GPUBuffer` + `Texture`。dispose 钩子注册在 `GLCanvas.addOnDisposeEvent` 上。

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

## 着色器

GLSL 文件位于 `src/main/resources/shaders/`。命名规则：`<名称>.vert` + `<名称>.frag`（可选的 `<名称>.geom`）。通过 `ShaderManager.get(name)` 加载。按 F5 触发热重载，调用 `ShaderManager.reloadAll()`。

## 关键依赖

| 依赖 | 版本 | 用途 |
|---|---|---|
| Kotlin | 2.3.0 | 主要开发语言 |
| JavaFX | 21.0.10 | UI 框架 |
| LWJGL | 3.3.6 (BOM) | OpenGL 绑定 + assimp + stb |
| OpenGLFX-LWJGL | 4.2.3 | JavaFX ↔ OpenGL 互操作 (GLCanvas) |
| JOML | 1.10.5 | 数学库（矩阵、向量、四元数） |
| JUnit 5 | 5.10.1 | 测试框架 |
| Logback | 1.5.24 | 日志 |
| JSpecify | 1.0.0 | 空安全注解 |

## 代码约定

- Kotlin 代码风格：`official`。Kotlin 为主要语言，Java 21 允许作为辅助语言。
- 源码目录：`src/main/kotlin/` 和 `src/main/java/`（两者均配置为编译源根目录）。
- Kotlin 编译器 JVM 目标：17。
- `Config` 对象持有运行时的渲染设置。尚未实现持久化配置（计划使用 Java Preferences API）。
- 着色器编译错误抛出 `ShaderCompileException` —— 调用方应捕获该异常并回退到旧的着色器。
