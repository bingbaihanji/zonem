# 渲染品质提升 设计方案

日期：2026-06-06

## 概述

渐进式提升渲染品质：先修复已实现但未启用的后处理和阴影，再依次新增 SSAO、天空盒、雾效、统计覆盖层。所有改动在现有前向渲染管线基础上最小追加。

## 方案

采用渐进式顺管线追加：每个特性独立可控，改动文件少（1-3 个），不改架构。

---

## 1. 修复阶段

**问题：** 后处理（`postProcessing = false`）和阴影（`castsShadows = false`）已实现但默认关闭；GLCanvas MSAA 可能与后处理 FBO 冲突。

**方案：**
- `LightManager.kt`：`castsShadows` → `true`
- `Config.kt`：`postProcessing` → `true`
- `ViewportPanel.kt`：GLCanvas msaa 改为 `-1`（FXAA 替代抗锯齿，避免 MSAA FBO 与后处理 FBO 冲突）

**影响文件：** `LightManager.kt`、`Config.kt`、`ViewportPanel.kt`（各一行改动）

---

## 2. SSAO

**原理：** 屏幕空间对每像素采样周围深度，估算被遮挡程度，角落缝隙更暗，增强立体感。

**实现：**
- 新增 `resources/shaders/ssao.vert` + `ssao.frag`：从深度纹理重建视空间位置，64 个切线空间半球采样 + 范围检查 → 4×4 模糊降噪
- 新增 `renderer/post/SSAOEffect.kt`：实现 `PostProcessEffect`，加载采样核 uniform + 4×4 旋转噪声纹理
- 修改 `Config.kt`：新增 `ssaoEnabled: Boolean = true`
- 修改 `Renderer.kt`：`init()` 中注册 SSAOEffect，插入到 Bloom 之前

**依赖：** PostProcessPipeline 的 sceneFBO 需要深度纹理附件（当前仅用 RBO，需改为纹理以使着色器可采样深度）。深度纹理格式：`GL_DEPTH_COMPONENT24` → `GL_DEPTH_COMPONENT` / `GL_FLOAT`。

**后处理链顺序：** SSAO → Bloom → FXAA → ACES

**影响文件：**
- 新增 `ssao.vert`、`ssao.frag`、`SSAOEffect.kt`
- 修改 `Config.kt`、`Renderer.kt`、`PostProcessPipeline.kt`（FBO 深度附件改为纹理）

---

## 3. 天空盒

**原理：** 在几何体渲染前，渲染一个包含相机的巨大立方体，贴环境 cubemap 纹理作为可见背景。

**实现：**
- 新增 `resources/shaders/skybox.vert` + `skybox.frag`
- 新增 `renderer/SkyboxRenderer.kt`：构建 1×1×1 立方体 VAO，`render()` 中去除视图矩阵平移（`mat3(view)`），深度测试 `GL_LEQUAL`、深度写入关闭
- 修改 `Config.kt`：新增 `showSkybox: Boolean = true`
- 修改 `Renderer.kt`：几何体渲染之前调用 `skyboxRenderer.render()`

**纹理来源：** 复用 `EnvironmentMap.envCubemap`。若未加载 IBL（cubemap 为 0）则回退纯色背景，不渲染天空盒。

**影响文件：**
- 新增 `skybox.vert`、`skybox.frag`、`SkyboxRenderer.kt`
- 修改 `Config.kt`、`Renderer.kt`

---

## 4. 雾效

**原理：** 在 PBR 和 Phong 着色器中，根据片段-相机距离将颜色与雾色混合，远处物体淡入雾中。

**实现：**
- 修改 `pbr.frag`、`phong_multi_light.frag`：末尾加指数雾 `fogFactor = exp(-distance * density)`
- 修改 `Config.kt`：新增 `fogEnabled: Boolean = true`、`fogColor`（淡蓝灰）、`fogDensity: Float = 0.003f`
- 修改 `Renderer.kt`：每帧传入 `cameraPos`（已有）、`fogColor`/`fogDensity`/`fogEnabled` uniforms

**注意：** 雾在线性空间执行，ACES 色调映射在雾之后。效果链：几何渲染（含雾）→ SSAO → Bloom → FXAA → ACES。

**影响文件：**
- 修改 `pbr.frag`、`phong_multi_light.frag`、`Config.kt`、`Renderer.kt`

---

## 5. 统计覆盖层

**原理：** 视口左上角 JavaFX Label 显示 FPS、三角面数、DrawCall。

**实现：**
- 新增 `ui/viewport/StatsOverlay.kt`：JavaFX Label，半透明黑底白字等宽字体，StackPane 定位左上角
- 修改 `Config.kt`：新增 `showStats: Boolean = true`
- 修改 `ViewportPanel.kt`：StackPane 中叠加 StatsOverlay

**FPS 计算：** 最近 10 帧耗时滑动窗口均值取倒数。三角面数 = 各可见 mesh indexCount/3 累加。DrawCall = 可见对象数 × mesh 数。

**影响文件：**
- 新增 `StatsOverlay.kt`
- 修改 `Config.kt`、`ViewportPanel.kt`

---

## 不变项

- 不引入新 Maven 依赖
- 不改架构分层（UI → Scene → Renderer → Model → Loader）
- 现有所有功能不受影响
- SSAO/雾/天空盒/统计均可通过 Config 独立开关

## Config 新增字段汇总

```kotlin
var ssaoEnabled: Boolean = true,
var showSkybox: Boolean = true,
var fogEnabled: Boolean = true,
var fogColor: Color = Color.color(0.5, 0.6, 0.7),
var fogDensity: Float = 0.003f,
var showStats: Boolean = true,
```
