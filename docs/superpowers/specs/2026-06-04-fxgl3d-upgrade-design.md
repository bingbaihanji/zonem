# FXGL3D 升级设计方案

日期：2026-06-04

## 概述

在现有 3D 模型查看器基础上，分三个里程碑均衡地提升渲染品质和工具功能。总计 18 个功能点。

## 整体架构变更

现有分层不变：UI → Scene → Renderer → Model → Loader

新增模块：
- `renderer/post/` — 后处理 Effect 框架（M3）
- `renderer/ShadowMap.kt` — 阴影映射（M2）
- `graphics/EnvironmentMap.kt` — IBL 环境贴图处理（M2）
- `scene/project/` — 场景项目文件序列化（M3）
- `animation/` — glTF 动画播放（M3）
- `util/Screenshot.kt` — 截图工具（M1）

关键设计原则：
- PBR 与 Phong 并存，通过 Config 切换
- 后处理用离屏 FBO → 全屏四边形管线
- 所有新增 GPU 资源实现 `Disposable` 接口
- 场景层级用 parent/children 树结构，子对象继承父 Transform

---

## M1: 基础增强

### M1.1 Gamma 校正

**问题：** 着色器在线性空间计算，输出未做 Gamma 校正，画面偏暗。
**方案：** `phong_multi_light.frag` 末尾加 `color = pow(color, vec3(1.0/2.2))`；`Texture.kt` 加载纹理时使用 `GL_SRGB8_ALPHA8` 内部格式。
**影响文件：** `phong_multi_light.frag`、`Texture.kt`

### M1.2 MSAA 多重采样

**问题：** GLCanvas 构造中 msaa=-1（禁用），画面边缘有明显锯齿。
**方案：** 改为 msaa=4，GLCanvas 内部自动创建多重采样 FBO。需验证 OpenGLFX Blit 模式兼容性。
**影响文件：** `ViewportPanel.kt`

### M1.3 透明物体排序

**问题：** 半透明物体渲染顺序错误，透过透明部分看到错误的面。
**方案：** 渲染前分不透明/透明两组。不透明先渲染（深度写入开），透明按相机距离降序排列后渲染（深度写入关）。`SceneObject` 增加 `isTransparent` 标记。
**影响文件：** `Renderer.kt`、`SceneObject.kt`

### M1.4 点云大小控制

**问题：** PCD 加载后点大小固定，无调节手段。
**方案：** `Config.render` 加 `pointSize: Float = 1.0f`。`GeometryPass` 通过 `glPointSize()` 设置。菜单加滑块控件。
**影响文件：** `Config.kt`、`GeometryPass.kt`、`MainMenuBar.kt`

### M1.5 拖放加载

**问题：** 只能通过菜单/工具栏对话框打开文件。
**方案：** `MainWindow` 注册 `setOnDragOver`/`setOnDragDropped`。从 `DragEvent.dragboard` 取文件，根据扩展名过滤，逐个调用 `loadModel()`。
**影响文件：** `MainWindow.kt`

### M1.6 截图导出

**问题：** 无法保存当前视口画面。
**方案：** `glReadPixels` 读取帧缓冲 → LWJGL stb 写 PNG。快捷键 F2。文件路径通过 `FileDialog` 选择。
**影响文件：** 新增 `util/Screenshot.kt`、`MainMenuBar.kt`、`ViewportPanel.kt`

### M1.7 Transform 面板增强

**问题：** 当前 `MovePanel` 只能平移，无旋转和缩放。
**方案：** 重命名为 `TransformPanel`。三个 Tab：位置(X/Y/Z)、旋转(欧拉角度数)、缩放(统一+各轴)。输入框 + 步进按钮。旋转内部转为四元数作用于 `Transform`。
**影响文件：** `MovePanel.kt` → 重命名 `TransformPanel.kt`、`Transform.kt`

---

## M2: PBR + 环境

### M2.1 PBR 渲染管线

**问题：** Phong 模型无法表现金属/非金属材质，画面缺乏真实感。
**方案：** 新增 `pbr.vert/frag` 实现 Cook-Torrance BRDF + Lambert 漫反射。金属度/粗糙度工作流。新建 `PBRPass` 与 `GeometryPass` 通过 Config 切换。`Material` 加 `metallic`、`roughness`、`ao` 字段。`GltfLoader` 扩展解析 glTF PBR 材质参数。
**影响文件：** 新增 `pbr.vert/frag`、`PBRPass.kt`，修改 `Material.kt`、`GltfLoader.kt`、`Config.kt`

### M2.2 IBL 环境光照

**问题：** 无环境光照时 PBR 金属物体过暗，反射无内容。
**方案：** `EnvironmentMap` 类：加载 HDR 等距矩形图 → 生成辐照度图 + 预过滤环境图 + BRDF LUT（三张 Cubemap）。用 stb 加载 .hdr。PBR 着色器中采样辐照图做漫反射 IBL，采样预过滤图做镜面 IBL。内置几张默认环境贴图。
**影响文件：** 新增 `graphics/EnvironmentMap.kt`、`equirect_to_cubemap.vert/frag`

### M2.3 阴影映射

**问题：** 无阴影，场景缺乏立体感和空间关系。
**方案：** 方向光阴影：2048x2048 深度贴图（正交投影）。深度预通道（`shadow.vert/frag`）。PBR 着色器采样阴影贴图 + PCF 软阴影。`DirectionalLight` 加 `castsShadows` 开关。
**影响文件：** 新增 `renderer/ShadowMap.kt`、`shadow.vert/frag`，修改 `pbr.frag`、`LightManager.kt`

### M2.4 右键上下文菜单

**问题：** 操作分散在菜单栏，选中模型后缺乏快捷操作入口。
**方案：** `SceneTreePanel` 列表项右键：删除、居中观察、切换可见。`ViewportPanel` 空白处右键：重置视角、切换投影、切换线框/法线。通过 JavaFX `ContextMenu` 实现。
**影响文件：** `SceneTreePanel.kt`、`ViewportPanel.kt`

### M2.5 相机预设视图

**问题：** 只能手动旋转，无法快速切到标准视角。
**方案：** 6 个预设：前/后/左/右/上/下。工具栏加按钮组（小图标）。`ArcballCamera` 加 `lookAtPreset(axis, sign)` 方法，计算目标四元数并平滑插值过渡。
**影响文件：** `ArcballCamera.kt`、`MainToolBar.kt`

---

## M3: 高级特性

### M3.1 后处理管线

**问题：** 无后处理，画面缺乏电影感和质感。
**方案：** 渲染到离屏 FBO → 全屏四边形管线。`PostProcessEffect` 接口：`init()` / `apply(inputTex, outputFBO)` / `dispose()`。`PostProcessPipeline` 管理 effect 链。首批三个 effect：
- **Bloom:** 亮度提取 → 双线性下采样高斯模糊 → 叠加原图
- **FXAA:** 单 pass 抗锯齿
- **ACES 色调映射:** HDR → LDR 电影级映射
**影响文件：** 新增 `renderer/post/` 目录、`post.vert`、`bloom.frag`、`fxaa.frag`、`tonemap.frag`

### M3.2 线框反锯齿

**问题：** 线框模式有明显锯齿。
**方案：** 在 `wireframe.frag` 中用 `fwidth()` 做基于屏幕空间导数的反锯齿。
**影响文件：** `wireframe.frag`

### M3.3 场景项目文件

**问题：** 无法保存/恢复工作状态，每次需重新加载所有模型。
**方案：** `.fx3d` 项目文件（JSON）。保存：模型引用路径、Transform、可见性、相机状态、渲染设置。打开项目 → 批量加载并恢复。支持新建/打开/保存/另存为。
**影响文件：** 新增 `scene/project/ProjectFile.kt`、`scene/project/ProjectSerializer.kt`

### M3.4 模型分组/层级

**问题：** 场景图为扁平列表，无法表达模型间的父子关系。
**方案：** `SceneObject` 加 `parent: SceneObject?` 和 `children: MutableList<SceneObject>`。`SceneGraph` 改为树结构。`SceneTreePanel` 支持嵌套展开。选中多个右键"创建组"生成空 Group 节点。子对象世界矩阵 = 父世界矩阵 × 本地矩阵。
**影响文件：** `SceneObject.kt`、`SceneGraph.kt`、`SceneTreePanel.kt`

### M3.5 glTF 动画播放

**问题：** 加载带动画的 glTF 文件完全静态。
**方案：** `AnimationClip`：名称、时长、关键帧列表（每节点 TRS 采样）。`AnimationPlayer`：播放/暂停/停止、进度条、速度控制。仅支持节点 TRS 动画（不包含骨骼蒙皮）。选中动画模型时显示底部时间轴控制条。GltfLoader 扩展解析 animation 数据。
**影响文件：** 新增 `animation/AnimationClip.kt`、`animation/AnimationPlayer.kt`，修改 `GltfLoader.kt`
