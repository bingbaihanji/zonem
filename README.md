# ZONEM（纵目）· 桌面版 3D 模型查看器

ZONEM 是一套跨端 3D 模型查看与点云处理应用：

- **桌面端（本仓库）**：Kotlin + JavaFX 17 + LWJGL（OpenGL 3.3 Core），面向 Windows / macOS / Linux。
- **Android 端**：[`zonem-android`](file:///E:/Programming/android/zonem-android)（Kotlin + Jetpack Compose + Vulkan），复用本仓库的 `zonem-*` 核心模块。

两端共享同一套相机与交互手感（Arcball 轨道球、松手惯性、裁剪面/缩放范围），桌面端可通过右键菜单切换「网格化（彩色线框）」与「点云化（顶点散点）」显示。

---

## 1. 功能特性

### 模型查看
- 支持格式：glTF/GLB、OBJ（含 MTL/贴图）、STL、PLY、PCD 点云
- PBR 渲染：IBL 环境光照、方向光/点光、CSM 阴影、SSAO/SSR、Bloom、FXAA、ACES Tonemap
- 参考网格、坐标轴、包围盒、法线可视化、线框（彩色材质线框）、点云化
- 轨道球相机：左键旋转（松手惯性）、中键/Shift+左键平移、滚轮缩放、视角复位
- 拾取与高亮（Ctrl+左键）、部件级选择、测量工具
- 动画/蒙皮播放（glTF/assimp 资产）

### 点云处理（`zonem-algorithm` / `zonem-analysis`）
- 几何：曲面重建（QEM / Loop / Laplacian / MLS / 谐波场）、LOD、Hausdorff 距离
- 配准：ICP / FPFH / 位姿图
- 特征：法线、曲率、FPFH、ISS
- 点云：去重、降采样、DBSCAN、RANSAC、八叉树、KdTree

### 交互与手感（与 Android 端对齐）
| 项 | 值 |
|---|---|
| FOV / near / far | 45° / 模型尺寸×0.01（≤0.1）/ 尺寸×100（1~10000） |
| 缩放距离范围 | [尺寸×0.02, 尺寸×20] |
| 旋转惯性 | 增益 1.0、每帧衰减 0.9975、停止阈值 2.5e-6 |
| 自动旋转 | 空格（0.005 rad/帧，绕目标 Y 轴） |
| 复位 | `R` 或右键「重置视角」 |

---

## 2. 构建与运行

### 环境要求
- JDK 17+（推荐 JDK 21/25）
- Maven 3.9+
- 图形环境需支持 OpenGL 3.3 Core（macOS/Windows/Linux 桌面均可）

### 构建
```bash
mvn -q clean package          # 全模块构建、测试、boot 打包并输出到 bin/
mvn -pl zonem-boot -am package  # 只构建启动模块及其依赖
```

### 运行
```bash
java -jar bin/zonem-1.0-SNAPSHOT.jar
```
> `bin/libs/` 由打包过程生成，必须与 jar 同目录保留。

### 测试
```bash
mvn test
mvn -pl zonem-analysis test -Dtest=com.bingbaihanji.zonem.loader.ObjLoaderTest
```

---

## 3. 模块架构

```
zonem-parent
├─ zonem-foundation   模型数据(model/) + 工具(EventBus/Disposable/MathUtils/ArcballMath/TangentGenerator)
├─ zonem-algorithm    纯算法(method/geometry、registration、feature、cloud、common)
├─ zonem-api          纯 Java 契约：draw / loader / platform / structure
├─ zonem-draw-opengl  OpenGL 渲染实现(OpenGlRenderer、passes、post、graphics、shaders、环境贴图/阴影/拾取)
├─ zonem-analysis     加载器与写出器(assimp 仅在此模块)
├─ zonem-core         场景/相机/交互/动画/命令/设置/RenderFrame 构建（零 JavaFX、零 LWJGL）
├─ zonem-gui          JavaFX UI(主窗口/面板/菜单/工具栏/视口输入/设置)
└─ zonem-boot         启动入口与组合根(App.kt)、打包输出 bin/
```

### 依赖规则（严格单向）
```
boot      → gui + core + analysis + draw-opengl
gui       → core + api
core      → foundation + algorithm + api
draw-opengl → api + foundation
analysis  → foundation + api
algorithm → foundation
api       → foundation
```
- `zonem-api` 是唯一契约层（纯 Java，无 JavaFX/LWJGL/Gson）
- `zonem-core` 通过 `api.draw.Renderer` / `api.loader.*` / `api.platform.UiDispatcher` 与外部交互
- 边界检查脚本：`scripts/check-architecture.sh`

### 关键类
| 模块 | 类 |
|---|---|
| core | `SceneManager`（加载/选择/相机适配/tick/renderFrame）、`ArcballCamera`、`Projection`、`GizmoController`、`MeasureManager`、`AnimationPlayer`、`ModelImporter`、`CommandHistory`、`SettingsStore`、`RenderFrameBuilder` |
| api | `Renderer`、`MeshHandle`、`GpuTaskQueue`、`RenderFrame/RenderItem/RenderSubMesh/MaterialData/RenderSettings`、`ModelLoader/ModelWriter/LoadedModel` |
| draw-opengl | `OpenGlRenderer`、`GeometryPass/PBRPass/OutlinePass/WireframePass/NormalPass/OverlayPass`、`ShadowMap`、`EnvironmentMap`、`PostProcessPipeline`、`GpuPicker` |
| gui | `MainWindow`、`ViewportPanel`（GLCanvas + `InputHandler`）、`ViewportContextMenu`、`MainMenuBar`、`MainToolBar`、`Config`、`RenderSettingsMapper` |

### 线程模型
1. **JavaFX Application Thread**：UI、模型加载、场景修改
2. **OpenGL Rendering Thread**：渲染循环、GPU 操作、惯性/自动旋转、后处理
3. **Processing 线程池（2 守护线程）**：CPU 算法（`SceneManager.processingExecutor`）

跨线程通过 `SettingsStore`（不可变 `RenderSettings` + `AtomicReference`）、`GpuTaskQueue`（渲染循环开头排空）、`UiDispatcher.post()`、`EventBus` 协作。

---

## 4. 目录结构

```
zonem/
├─ pom.xml                 父工程（Maven，JDK17，JavaFX 17，LWJGL 3.3.6，Kotlin 2.3）
├─ zonem-foundation/ … zonem-boot/   8 个代码模块
├─ bin/                    启动 jar（zonem-1.0-SNAPSHOT.jar）与 libs/
├─ scripts/                架构检查、依赖发布等脚本
├─ design/                 设计素材
└─ rename_to_oa.py         历史命名迁移脚本（可忽略）
```

---

## 5. 操作说明

### 鼠标
| 操作 | 功能 |
|---|---|
| 左键拖动 | 轨道球旋转（松手有惯性） |
| 中键拖动 / Shift+左键 | 平移 |
| 滚轮 | 缩放（靠近模型不会被近裁面切掉） |
| 右键 | 视口菜单：重置视角、**网格化(线框)**、**点云化**、法线、参考网格、PBR、天空盒、SSAO、雾、后处理 |
| Ctrl+左键 / Ctrl+Shift+左键 | 拾取部件 / 整实体 |
| Alt+左键 | 放置测量点 |

### 键盘
`R` 复位 · `W` 网格化 · `N` 法线 · `B` 包围盒 · `G` 参考网格 · `M` 测量 · `空格` 自动旋转 · `F5` 重载着色器 · `F2` 截图 · `Delete` 撤销测量点 · `Esc` 取消选择 · `Ctrl+Z / Ctrl+Shift+Z / Ctrl+Y` 撤销/重做

---

## 6. 与 Android 端协同

Android 端通过 `mvn install` 将 `com.bingbaihanji:zonem-api / zonem-foundation / zonem-algorithm / zonem-core / zonem-analysis:1.0-SNAPSHOT` 发布到本地 Maven 仓库后引用；两端共享同一套 `ArcballCamera`、`ModelImporter` 相机适配、材质/蒙皮数据结构。

```bash
# 桌面端发布核心模块供 Android 使用
mvn -q -pl zonem-api,zonem-foundation,zonem-algorithm,zonem-analysis,zonem-core -am install -DskipTests
```
