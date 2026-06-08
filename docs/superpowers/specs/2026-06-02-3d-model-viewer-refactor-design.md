# FXGL3D 3D模型查看器重构设计

**日期：** 2026-06-02
**状态：** 已确认
**目标：** 将现有 GLB 查看器重构为支持多格式、多渲染模式、类 MeshLab 的 3D 模型查看器

---

## 1. 目标与范围

### 1.1 开发目标

构建一个功能完整的 3D 模型查看器软件，支持常见 3D 格式加载、多渲染模式、完整交互变换。

### 1.2 范围边界

- **范围：** 查看器 + 基础编辑（翻转法线、变换模型、删除网格部件）
- **不做：** 高级网格处理（平滑、简化、补洞、重网格化等 MeshLab 级滤波器）

### 1.3 技术栈

| 层 | 选型 |
|----|------|
| 开发语言 | Kotlin 2.3.0 为主，Java 21 为辅 |
| UI 框架 | JavaFX 21 |
| 3D 渲染 | LWJGL 3.3.6 (OpenGL 3.3 Core) |
| JavaFX↔OpenGL 桥接 | OpenGLFX-LWJGL 4.2.3 |
| 数学库 | JOML 1.10.5 |
| 模型解析 | LWJGL-Assimp (GLB/glTF) + 手写解析器 (OBJ/STL/PLY/PCD) |
| 纹理加载 | LWJGL-STB |
| 构建系统 | Maven |
| 日志 | Logback 1.5.24 |

---

## 2. 整体架构

### 2.1 分层架构

```
┌─────────────────────────────────────────────────────────┐
│                    UI Layer (JavaFX)                      │
│  MainWindow, MenuBar, ToolBar, Panels, Viewport          │
├─────────────────────────────────────────────────────────┤
│                    Scene Layer (Core)                     │
│  SceneManager, SceneObject, SceneGraph, GridHelper       │
├─────────────────────────────────────────────────────────┤
│                    Renderer Layer                         │
│  Renderer, ShaderManager, RenderPasses, LightManager     │
├─────────────────────────────────────────────────────────┤
│                    Camera Layer                           │
│  ArcballCamera, Projection                               │
├─────────────────────────────────────────────────────────┤
│                    Model Layer                            │
│  Model, Mesh, Material, Vertex, Transform                │
├─────────────────────────────────────────────────────────┤
│                    Loader Layer                           │
│  ModelLoader interface, LoaderRegistry, 5 format loaders │
├─────────────────────────────────────────────────────────┤
│                    Infrastructure                         │
│  EventBus, Config, GPUBuffer, Texture                    │
└─────────────────────────────────────────────────────────┘
```

**依赖规则：** UI → Scene → Renderer → Model → Loader，下层不依赖上层。Infrastructure 层被所有层使用，不依赖任何上层。

### 2.2 模块树

```
com.bingbaihanji.fxgl3d/
├── App.kt                          // JavaFX Application 入口
├── ui/                             // UI 层
│   ├── MainWindow.kt               // 主窗口组装
│   ├── menu/MainMenuBar.kt         // 文件/视图/渲染/帮助
│   ├── toolbar/MainToolBar.kt      // 快捷操作按钮
│   ├── panels/
│   │   ├── SceneTreePanel.kt       // 场景层级树
│   │   ├── PropertyPanel.kt        // 属性面板
│   │   └── StatusBar.kt            // FPS/对象数/面数
│   └── viewport/ViewportPanel.kt   // GLCanvas + 输入分发
├── scene/                          // 场景层
│   ├── SceneManager.kt             // 场景总管
│   ├── SceneObject.kt              // 场景对象 (Transform+AABB+visible)
│   ├── SceneGraph.kt               // 树结构遍历/查询
│   └── GridHelper.kt               // 参考网格
├── renderer/                       // 渲染层
│   ├── Renderer.kt                 // 渲染调度
│   ├── ShaderManager.kt            // 着色器加载/编译/缓存/热重载
│   ├── pass/
│   │   ├── GeometryPass.kt         // 前向几何渲染
│   │   ├── WireframePass.kt        // 线框覆盖
│   │   ├── NormalPass.kt           // 法线可视化
│   │   └── OverlayPass.kt          // 坐标轴+包围盒+网格覆盖
│   ├── LightManager.kt             // 光源管理
│   └── UniformBuffer.kt            // UBO 封装
├── camera/                         // 相机层
│   ├── ArcballCamera.kt            // Arcball 旋转+平移+缩放
│   └── Projection.kt               // 透视/正交切换
├── model/                          // 模型数据层
│   ├── Model.kt                    // 顶层模型
│   ├── Mesh.kt                     // 网格数据
│   ├── Material.kt                 // 材质
│   ├── Vertex.kt                   // 顶点
│   └── Transform.kt                // 变换
├── loader/                         // 加载器层
│   ├── ModelLoader.kt              // Loader 接口
│   ├── LoaderRegistry.kt           // 按扩展名分发
│   ├── GlbLoader.kt                // GLB/glTF (复用 Assimp)
│   ├── ObjLoader.kt                // Wavefront OBJ
│   ├── StlLoader.kt                // STL (ASCII+Binary)
│   ├── PlyLoader.kt                // PLY
│   └── PcdLoader.kt                // PCD 点云
├── animation/                      // 动画层 (保留 + Kotlin 迁移)
│   ├── Animation.kt
│   ├── Animator.kt
│   ├── Bone.kt / BoneInfo.kt / BoneNode.kt
│   └── KeyFrame.kt
├── graphics/                       // GPU 资源
│   ├── GPUBuffer.kt                // VAO/VBO/EBO 封装
│   └── Texture.kt                  // 纹理管理
└── util/                           // 工具
    ├── Config.kt                    // 全局配置+持久化
    ├── EventBus.kt                  // 事件总线
    ├── FileDialog.kt                // 文件对话框
    └── MathUtils.kt                 // JOML 扩展
```

**数据存储：** 删除 `src/main/java` 下全部旧代码，统一放在 `src/main/kotlin`。

---

## 3. 支持格式 & Loader 系统

### 3.1 格式优先级

| 优先级 | 格式 | 加载策略 | 依赖 |
|--------|------|----------|------|
| P0 | GLB/glTF | 复用 Assimp (现有逻辑 Kotlin 重写) | lwjgl-assimp |
| P1 | OBJ | 手写解析器 | 无 |
| P1 | STL | 手写解析器 (ASCII + Binary) | 无 |
| P1 | PLY | 手写解析器 (ASCII + LE + BE) | 无 |
| P2 | PCD | 手写解析器 (点云) | 无 |

### 3.2 ModelLoader 接口

```kotlin
interface ModelLoader {
    val extensions: List<String>  // e.g. listOf(".obj")
    fun load(path: String): Model
    fun probe(path: String): ModelInfo  // 快速探测元数据
}
```

### 3.3 Loader 注册分发

```kotlin
class LoaderRegistry {
    fun register(loader: ModelLoader)   // 注册
    fun load(path: String): Model       // 按扩展名分发
}
```

### 3.4 PCD 点云特殊处理

PCD 无三角形拓扑，封装为 `Mesh(indices = emptyList(), renderMode = RenderMode.POINTS)`，使用 `GL_POINTS` + `gl_PointSize` 着色器渲染，支持按深度/Z轴着色。

---

## 4. 相机系统

### 4.1 Arcball 旋转机制

- 屏幕坐标投影到虚拟单位球面 → 3D 点
- 拖拽前后两点 → 轴角旋转 → 四元数累积
- 屏幕外区域映射到球面赤道环，避免角度突变
- 四元数表示避免万向锁

### 4.2 输入映射

| 操作 | 鼠标 | 键盘备选 |
|------|------|----------|
| Arcball 旋转 | 左键拖拽 | - |
| 平移 | 中键拖拽 | Shift+左键拖拽 |
| 缩放 | 滚轮 | 右键拖拽 |
| 重置视角 | 双击中键 | R 键 |

### 4.3 投影模式

- `PERSPECTIVE` — 默认透视投影
- `ORTHOGRAPHIC` — 正交投影 (可切换)

---

## 5. 基础编辑操作

采用命令模式执行编辑操作，支持撤销/重做。

### 5.1 已计划操作

| 操作 | 实现方式 | UI 入口 |
|------|----------|---------|
| 翻转法线 | `Mesh.flipNormals()` → 重建 VBO | 右键菜单 / 菜单栏 Render |
| 模型变换 | 修改 `SceneObject.transform` (position/rotation/scale) | PropertyPanel 数值输入 或 拖拽 Gizmo |
| 删除网格 | `SceneGraph.remove(node)` + `GPUBuffer.close()` | SceneTreePanel 右键菜单 |

### 5.2 实现周期

变换操作在第一版中通过 PropertyPanel 数值输入实现。Gizmo（3D 拖拽手柄）和撤销/重做在后续迭代中加入。

---

## 6. 渲染管线

### 6.1 渲染顺序

```
每帧:
1. Clear Buffer (可配置背景色)
2. GeometryPass   — 前向渲染: 纹理+材质+多光源 Phong 光照
3. WireframePass  — 线框覆盖 (可开关)
4. NormalPass     — 法线线段可视化 (可开关)
5. OverlayPass    — 坐标轴 + 包围盒 + 参考网格 (可独立开关)
```

每个 Pass 可独立开关，由 `RenderConfig` 控制。

### 6.2 着色器管理

- 着色器文件放 `resources/shaders/`：`phong_multi_light.vert/.frag`、`wireframe.vert/.frag`、`normal_viz.vert/.geom/.frag`、`overlay_simple.vert/.frag`、`pointcloud.vert/.frag`
- `ShaderManager` 负责：加载文件 → 编译 → 缓存 → 错误上报 → F5 热重载
- 编译失败时保留旧 shader 作为回退

### 6.3 多光源

- **环境光：** ambientColor + ambientIntensity
- **方向光：** 最多 4 个 (direction, color, intensity)
- **点光源：** 最多 8 个 (position, color, intensity, attenuation)
- 光照数据通过 UBO 共享给所有 shader

### 6.4 UBO 布局

```
UBO #1 — 矩阵 (每帧更新): view, projection, cameraPosition
UBO #2 — 光照 (参数变化时更新): ambient, directionalLights[4], pointLights[8]
```

### 6.5 第一版渲染功能

- ✅ 线框模式
- ✅ 顶点/面法线可视化
- ✅ 顶点着色（按位置/法线伪彩色）
- ✅ 可配置多光源
- ✅ 坐标轴 (XYZ 红绿蓝，固定屏幕左下角)
- ✅ 包围盒 (AABB 线框)
- ✅ 参考地面网格

---

## 7. UI 布局

```
┌────────────────────────────────────────────────────────┐
│ MenuBar:  File | View | Render | Help                   │
├────────────────────────────────────────────────────────┤
│ ToolBar: [Open] [Save] [Reset] | Wireframe Normal Coord│
├──────────┬──────────────────────────────┬──────────────┤
│ Scene    │                              │  Property    │
│ Tree     │         Viewport             │  Panel       │
│ Panel    │       (GLCanvas)             │              │
│          │                              │  Name/Path   │
│ Model1 ☑ │                              │  Verts/Faces │
│ Model2 ☑ │                              │  BBox Size   │
│          │                              │  Has Normal  │
│          │                              │  Has Texture │
├──────────┴──────────────────────────────┴──────────────┤
│ StatusBar:  FPS:60 | Objects:2 | Tris:12,345 | Mem:256 │
└────────────────────────────────────────────────────────┘
```

### 7.1 面板说明

| 面板 | 功能 |
|------|------|
| MainMenuBar | 文件(打开/保存/退出)、视图(重置/投影/背景色)、渲染(线框/法线/坐标轴/光源/包围盒)、帮助 |
| MainToolBar | 高频按钮: 打开/保存/重置/线框/法线/坐标轴 |
| SceneTreePanel | 已加载模型树，复选框控制可见性，右键菜单(居中/删除/导出) |
| PropertyPanel | 选中模型元数据: 文件名/顶点数/面数/纹理/法线/AABB |
| ViewportPanel | GLCanvas 容器 + 鼠标键盘事件分发 + 拖放文件支持 |
| StatusBar | 实时 FPS、对象数、总面数、选中对象名 |

### 7.2 键盘快捷键

| 快捷键 | 动作 |
|--------|------|
| Ctrl+O | 打开文件 |
| R | 重置视角 |
| W | 切换线框 |
| N | 切换法线 |
| B | 切换包围盒 |
| G | 切换网格 |
| F5 | 热重装着色器 |

---

## 8. 数据流 & 事件系统

### 8.1 数据流

```
File → LoaderRegistry.load(path) → Model
       → SceneObject(model) → SceneGraph.add(obj)
       → Renderer.render(graph, camera, config) → GLCanvas
```

### 8.2 EventBus (解耦 UI ↔ Scene)

| 事件 | 发布者 | 订阅者 |
|------|--------|--------|
| ModelLoadedEvent | SceneManager | SceneTreePanel, StatusBar, PropertyPanel |
| ModelRemovedEvent | SceneTreePanel | SceneManager, StatusBar |
| SelectionChangedEvent | SceneTreePanel | PropertyPanel, Renderer |
| RenderConfigChangedEvent | MenuBar/ToolBar | Renderer |
| LoadErrorEvent | LoaderRegistry | UI (Alert 对话框) |

### 8.3 配置持久化

`Config` 对象管理所有可配置项（渲染开关、背景色、光源、相机默认值），使用 Java Preferences API 持久化。

---

## 9. 错误处理

| 层级 | 策略 |
|------|------|
| Loader | `ModelLoadException` (含文件名+格式), `UnsupportedFormatException` (未知扩展名) |
| Scene | 加载失败 → EventBus `LoadErrorEvent` → UI Alert，不中断渲染循环 |
| Renderer | Shader 编译失败 → `ShaderCompileException`，保留旧 shader 回退 |
| Camera | 输入值 clamp 约束，无异常路径 |
| UI | `Thread.setUncaughtExceptionHandler` 捕获全局异常 → Alert |

### 9.1 资源生命周期

所有 GPU 资源实现 `Disposable` 接口（扩展 `AutoCloseable`）。
`SceneManager.track(disposable)` 统一追踪，`GLCanvas.onDisposeEvent` 触发 `disposeAll()`，逆序释放。

---

## 10. 测试策略

| 类型 | 范围 | 目标覆盖率 |
|------|------|------------|
| Loader 单元测试 | 手写解析器 (无 OpenGL 依赖) | 80%+ |
| 数学单元测试 | ArcballCamera.projectToSphere 等 | 视复杂度 |
| 数据模型单元测试 | Vertex, Mesh, Model records | 按需 |
| 集成测试 | 用测试资源文件完整加载管线 | 每格式 ≥1 个 |
| 手动测试 | UI 交互、渲染视觉效果 | N/A |

---

## 11. 实施策略

采用模块化重构策略：保留现有底层组件（Assimp 集成逻辑、GPUMesh 思路、Texture），自上而下重写上层架构。

### 11.1 建议实施顺序

1. **基础设施** — EventBus, Config, Disposable, MathUtils
2. **模型数据层** — Vertex, Mesh, Material, Model, Transform
3. **Loader 层** — ModelLoader 接口, LoaderRegistry, 各格式 Loader
4. **相机层** — ArcballCamera, Projection
5. **渲染层** — ShaderManager, 各 RenderPass, LightManager, UniformBuffer
6. **场景层** — SceneManager, SceneObject, SceneGraph, GridHelper
7. **UI 层** — MainWindow, 各 Panel
8. **集成 & 测试** — 端到端联调、单元测试编写
9. **清理** — 删除旧 Java 代码

---

## 12. 删除内容

- `src/main/java/com/bingbaihanji/fxgl3d/` 下全部 Java 文件
- `src/main/kotlin/com/bingbaihanji/fxgl3d/` 下旧 Kotlin 文件 (Example.kt, ExampleScene.kt, Mesh.kt, Shader.kt, Cube.kt, Plane.kt, Matrix4.kt, Vec3.kt)
- 旧的 `Main.java`
- 旧的 `App.kt`
