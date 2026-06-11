# FXGL3D 渲染管线优化设计

日期：2026-06-11 | 状态：待审批

## 目标

在不添加新功能的前提下，修复现有 Bug、减少每帧 GC 压力、清理 GPU 资源泄漏、提升代码质量。

## 非目标

- 不添加新的渲染特性（无新着色器、无新后处理效果、无新 UI 功能）
- 不重构架构（不修改模块划分、不改变类继承关系）
- 不改变用户可感知的行为

---

## A1. PostProcessPipeline FBO 交换状态污染（Bug）

**问题**：`apply()` 在奇数个 effect 后交换成员变量 `fboA`/`fboB`，导致下一帧 `resolveToSceneFbo` 写入错误的 FBO。

**当前代码**（`PostProcessPipeline.kt:88-91`）：
```kotlin
if (effectCount % 2 == 1) {
    val tmpF = fboA; fboA = fboB; fboB = tmpF
    val tmpT = texA; texA = texB; texB = tmpT
}
```

**修改方案**：
1. `apply()` 开始时保存 `fboA`/`texA` 到局部变量
2. 使用局部变量进行乒乓，始终以 `fboA`/`texA`（scene 内容）为起点
3. 最后通过一次 blit 确保最终结果在 `fboA`/`texA` 中

**影响文件**：`PostProcessPipeline.kt`

---

## B1. GLCanvas 移除冗余 MSAA

**问题**：`ViewportPanel.kt` 中 `GLCanvas(msaa = -1, interopType = Blit)` 开启了最大 MSAA，但 Renderer 通过 `PostProcessPipeline` 有独立的 MSAA resolve。GLCanva 层的 MSAA 在 `BlitCanvas` 内部 `glBlitFramebuffer` 后被回读，对最终画面无贡献。

**修改**：`msaa = -1` → `msaa = 0`

**影响文件**：`ViewportPanel.kt`

---

## B2. 光照 FloatArray 每帧分配

**问题**：`PBRPass` 和 `GeometryPass` 每次 `render()` 新建 4 个 FloatArray。

**修改**：在 Pass 类内部持有可复用的 FloatArray，在 `render()` 中覆盖写入。

**影响文件**：`PBRPass.kt`, `GeometryPass.kt`

---

## B3. ArcballCamera getter 减少对象分配

**问题**：`getViewMatrix()` 等 5 个 getter 每次都 `new Matrix4f(xxx)`，ViewportPanel 每帧调用 7 次。

**修改**：在 `updatePosition()`/`updateProjection()` 时更新缓存副本，getter 直接返回缓存引用（文档标注调用方不得修改）。

**影响文件**：`ArcballCamera.kt`, `ViewportPanel.kt`

---

## B4. 透明物体排序预计算包围盒中心

**问题**：`Renderer.kt:111-119` 每个透明物体每帧新建 `Vector3f` 并做 `transformPosition`。

**修改**：在 `Transform` 中增加 `dirty` 标记和 `cachedWorldCenter`，仅矩阵变更时更新。

**影响文件**：`Renderer.kt`, `Transform.kt`

---

## B5. FrustumCuller 减少临时对象

**问题**：`isVisible()` 每物体每帧 `arrayOf(Vector3f(...), ...)` 分配 8 个临时对象。

**修改**：使用预分配的 `Vector3f[8]` 和 `Vector3f[8]` 临时数组，在 `cull()` 方法级别分配一次，每次调用复用。

**影响文件**：`FrustumCuller.kt`

---

## B6. 方向光规范化缓存

**问题**：`PBRPass` 和 `GeometryPass` 每帧 `direction.normalize(Vector3f())`。

**修改**：`LightManager` 在设置方向时存储规范化结果，或 Pass 中直接使用不重复规范化。

**影响文件**：`PBRPass.kt`, `GeometryPass.kt`, `LightManager.kt`

---

## C1. ScreenQuad VBO 泄漏

**问题**：`ScreenQuad.init()` 创建 VBO 后 ID 被丢弃。

**修改**：保存 `vboId`，添加 `dispose()` 释放。

**影响文件**：`ScreenQuad.kt`

---

## C2. EnvironmentMap captureViews 重复

**问题**：完全相同的 6 个 `lookAt` 矩阵在 3 个方法中各自定义。

**修改**：提取为 `companion object` 的常量。

**影响文件**：`EnvironmentMap.kt`

---

## C3. 正交投影检测

**问题**：`projMatrix.m33() > 0.5f` 不可靠，依赖矩阵内部表示细节。

**修改**：改为读取 `camera.orthographic` 布尔标志。

**影响文件**：`Renderer.kt`

---

## C4. PostProcessPipeline depthTexB 浪费

**问题**：`fboB` 附带了 `depthTexB`，但后处理链中无使用场景。

**修改**：`fboB` 不再创建和附加深度纹理。

**影响文件**：`PostProcessPipeline.kt`

---

## C5. ShadowMap PCF 从 9-tap 降为 4-tap

**问题**：PBR shader 中 3×3 = 9 次采样 + 3 级联 = 27 次额外采样每片段。

**修改**：替换 `for x in -1..1 / for y in -1..1` 的双重循环为 4 个 offset 的 Poisson disk 模式。

**影响文件**：`pbr.frag`

---

## 变更文件清单

| 文件 | 涉及项 |
|------|--------|
| `PostProcessPipeline.kt` | A1, C4 |
| `ViewportPanel.kt` | B1, B3 |
| `PBRPass.kt` | B2, B6 |
| `GeometryPass.kt` | B2, B6 |
| `ArcballCamera.kt` | B3 |
| `Renderer.kt` | B4, C3 |
| `Transform.kt` | B4 |
| `LightManager.kt` | B6 |
| `FrustumCuller.kt` | B5 |
| `ScreenQuad.kt` | C1 |
| `EnvironmentMap.kt` | C2 |
| `pbr.frag` | C5 |

共 12 个文件，无新增文件，无 API 变更，无可见行为变更。
