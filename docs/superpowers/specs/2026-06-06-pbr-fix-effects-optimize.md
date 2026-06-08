# PBR 黑屏修复 + SSAO/天空盒/雾效优化

日期：2026-06-06

## 概述

修复 PBR 渲染黑屏问题，优化 SSAO、天空盒、雾效并添加可配置参数。

## PBR 黑屏修复

**根因：** 纹理单元污染 + 后处理管线 FBO 绑定与 PBR 通道不兼容。

**修复：**
- `PBRPass.render()` 结束后调用 `glActiveTexture(GL_TEXTURE0)` 恢复默认
- 后处理 FBO 绑定后重设 viewport
- `fogEnabled` 默认 false，确保未配置时不干扰

## SSAO 优化

**当前问题：**
- 投影矩阵硬编码，与相机不匹配
- 无模糊通道，噪点明显
- 64 采样开销大，无配置项

**改进：**
- 传入实际相机投影矩阵
- 半分辨率渲染（w/2, h/2）+ 4×4 盒式模糊 + 上采样
- `Config` 新增 `ssaoSamples: Int = 16`、`ssaoRadius: Float = 0.5f`、`ssaoIntensity: Float = 1.0f`
- `PostProcessPipeline` 在 SSAO pass 后自动插入 `ssao_blur` pass

## 天空盒

**两种模式自动切换：**

| 条件 | 渲染方式 |
|---|---|
| `envMap.isLoaded == false` | 程序化天空（从 sunDir 计算顶点色渐变） |
| `envMap.isLoaded == true` | 已有 HDR Cubemap 天空盒 |

`Config` 新增：`skyboxMode: Int = 0`（0=程序化, 1=HDR）

## 雾效

**三种模式可切换：**

| `fogMode` | 效果 |
|---|---|
| 0 | 无雾 |
| 1 | 指数雾：`exp(-dist * density)` |
| 2 | 高度雾：`exp(-dist * density * exp(-worldY * heightFalloff))` |

`Config` 新增：`fogMode: Int = 0`、`fogDensity: Float = 0.003f`、`fogColor`、`fogHeightFalloff: Float = 0.01f`

## Config 新增字段汇总

```kotlin
// SSAO
var ssaoEnabled: Boolean = true,
var ssaoSamples: Int = 16,
var ssaoRadius: Float = 0.5f,
var ssaoIntensity: Float = 1.0f,
// Skybox
var skyboxMode: Int = 0, // 0=procedural, 1=HDR
// Fog
var fogMode: Int = 0, // 0=off, 1=exp, 2=height
var fogDensity: Float = 0.003f,
var fogColor: Color = Color.color(0.5, 0.6, 0.7),
var fogHeightFalloff: Float = 0.01f,
```

## 影响文件

| 文件 | 操作 | 变更 |
|---|---|---|
| `renderer/pass/PBRPass.kt` | 修改 | 纹理单元恢复 |
| `renderer/post/SSAOEffect.kt` | 修改 | 投影矩阵、半分辨率、可配置参数 |
| `renderer/post/PostProcessPipeline.kt` | 修改 | SSAO 后自动插 blur pass |
| `resources/shaders/ssao.frag` | 修改 | 采样数改为 uniform |
| `resources/shaders/ssao_blur.frag` | 新建 | 4×4 盒式模糊 |
| `resources/shaders/skybox_procedural.frag` | 新建 | 程序化天空 |
| `renderer/SkyboxRenderer.kt` | 修改 | 双模式切换 |
| `resources/shaders/pbr.frag` | 修改 | 三种雾模式 |
| `util/Config.kt` | 修改 | 新增字段 |
