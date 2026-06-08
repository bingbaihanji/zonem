# M4 缺陷修复与补齐 设计方案

日期：2026-06-06

## 概述

修复 M1-M3 遗留的 3 个缺陷：后处理管线与 MSAA 冲突、阴影未启用、动画播放无 UI。

## 1. 后处理修复

**问题：** GLCanvas MSAA 的内部 FBO 与自定义后处理 FBO 冲突。

**方案：**
- `ViewportPanel.kt`：GLCanvas msaa `4` → `-1`（禁用 MSAA，FXAA 替代抗锯齿）
- `Config.kt`：`postProcessing = true`（默认启用后处理）
- `Renderer.init()`：创建 `BloomEffect` / `FXAAEffect` / `ACESToneMapEffect`，注册到 `postPipeline`
- 效果链顺序：Bloom → FXAA → ACES（色调映射在线性空间执行）
- PBR 着色器中 Gamma 校正移除，改由 ACES 后统一处理（可选，简化方案保留现有 gamma）

**影响文件：** `ViewportPanel.kt`、`Config.kt`、`Renderer.kt`

## 2. 阴影启用

**问题：** `DirectionalLight.castsShadows = false`，阴影管线已实现但未激活。

**方案：**
- `LightManager.kt`：`castsShadows = true`
- 验证 PBR 模式下深度预通道 + PCF 正常工作
- 2048² 深度贴图、3×3 PCF、方向光阴影

**影响文件：** `LightManager.kt`

## 3. 动画面板

**问题：** `AnimationPlayer` + `AnimationClip` 已实现，`GltfLoader.lastAnimations` 可读取动画数据，但无 UI 且未接入渲染循环。

### 3.1 SceneManager 集成

- 新增 `animationPlayer: AnimationPlayer` 字段
- 加载模型后自动绑定动画数据：`loadModel()` 中调用 `animationPlayer.bindObject(obj)` + `animationPlayer.currentClip = loader.lastAnimations.firstOrNull()`
- 新增 `updateAnimation(deltaTime)` 方法，每帧调用 `player.update(dt)`

### 3.2 渲染循环接入

`ViewportPanel.addOnRenderEvent` 中调用 `sceneManager.updateAnimation(deltaTime)`

### 3.3 AnimationPanel UI

新建 `ui/panels/AnimationPanel.kt`：

- 动画列表（ListView），列出所有 AnimationClip
- 播放控制按钮：播放/暂停/停止
- 速度控制：Spinner 或下拉框（0.5x / 1.0x / 2.0x）
- 进度条（Slider）+ 时间标签
- 循环复选框
- 仅选中带动画的模型时显示（通过 `GltfLoader.lastAnimations` 非空判断）

### 3.4 MainWindow 集成

右侧 VBox 添加 `AnimationPanel(sceneManager)`，在 PropertyPanel 之后、TransformPanel 之前。

**影响文件：**
- 新建 `ui/panels/AnimationPanel.kt`
- 修改 `scene/SceneManager.kt`、`ui/viewport/ViewportPanel.kt`、`ui/MainWindow.kt`
