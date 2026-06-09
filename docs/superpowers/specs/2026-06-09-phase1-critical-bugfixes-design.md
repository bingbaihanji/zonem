# Phase 1：关键 Bug 修复 设计

日期: 2026-06-09

## 概述

修复三个影响正确性/稳定性的关键 bug：Config 数据竞争、Phong shader 无光照、GL 线程同步加载纹理。

---

## Bug 1：Config 数据竞争

### 问题

`RenderConfig` 所有字段为 `var`，UI 线程直接修改字段值，GL 线程每帧读取快照。`@Volatile` 只保护 `Config.render` 引用的可见性，不保护 `RenderConfig` 内部字段的并发写入。当 JavaFX 线程写 `render.fogMode = 1` 时，GL 线程可能读到正在被另一个 UI 回调修改的 `render.backgroundColor`。

### 方案

`RenderConfig` 改为不可变（所有 `var` → `val`），`Config` 使用 `AtomicReference` 原子更新：

```kotlin
data class RenderConfig(
    val showWireframe: Boolean = false,   // 全部 var → val
    ...
)

object Config {
    private val renderRef = AtomicReference(RenderConfig())
    val render: RenderConfig get() = renderRef.get()  // 不可变快照，线程安全

    fun update(block: (RenderConfig) -> RenderConfig) {
        renderRef.updateAndGet(block)
    }

    fun resetToDefaults() {
        renderRef.set(RenderConfig())
    }
}
```

UI 代码从直接赋值改为 copy 更新：
```kotlin
// 单字段：Config.render.showWireframe = isSelected
// →
Config.update { it.copy(showWireframe = isSelected) }

// 多字段（如加载 HDR）：Config.render.skyboxMode = 1; Config.render.showSkybox = true
// →
Config.update { it.copy(skyboxMode = 1, showSkybox = true) }
```

`Config.resetToDefaults()` 改为 `renderRef.set(RenderConfig())`。

### 影响文件

| 文件 | 改动量 |
|---|---|
| `util/Config.kt` | 重写：var→val，AtomicReference |
| `ui/menu/MainMenuBar.kt` | ~30 处赋值改为 copy |
| `ui/viewport/ViewportContextMenu.kt` | ~8 处 |
| `ui/viewport/InputHandler.kt` | ~6 处 |
| `ui/toolbar/MainToolBar.kt` | ~3 处 |

---

## Bug 2：Phong shader 无光照

### 问题

`phong_multi_light.frag` 当前只做 `ambientStrength * color + emissive`，没有方向光/点光源的 diffuse/specular 计算。`GeometryPass` 不设置任何光源 uniform。

### 方案

复用现有的 `LightManager` 和 `ShadowMap`，为 Phong 路径添加：
- 方向光 Blinn-Phong diffuse + specular（max 4 个）
- 点光源（max 8 个）
- 阴影贴图采样
- 法线贴图支持（已有）

Shader 改动：`phong_multi_light.frag` 增加方向光/点光源的 Blinn-Phong 光照循环、阴影贴图、摄像机位置参数。

GeometryPass 改动：增加 `LightManager` 和 `ShadowMap` 依赖，每帧上传光照数据（与 PBRPass 对齐）。

### 影响文件

| 文件 | 改动量 |
|---|---|
| `shaders/phong_multi_light.frag` | 重写：添加 Blinn-Phong 光照 |
| `shaders/phong_multi_light.vert` | 添加 WorldPos/FragPosLightSpace 输出 |
| `renderer/pass/GeometryPass.kt` | 增加 LightManager/ShadowMap 依赖，上传光照 |
| `renderer/Renderer.kt` | 传递 lightManager/shadowMap 给 GeometryPass |

### 与 PBRPass 的对齐

Phong 和 PBR 共享：`LightManager`（方向光 + 点光源）、`ShadowMap`、`Fog` 参数。两者在 `Renderer` 中互斥选择（`usePBR` 标志）。

---

## Bug 3：纹理同步加载阻塞 GL 线程

### 问题

`SceneObject.uploadToGPU()` 在 GL 线程同步调用 `Texture.loadFromFile()`。STB 解码高分辨率 PNG/JPG 可阻塞渲染循环数百毫秒，造成可见卡顿。

### 方案

异步加载两阶段：

**阶段 1 — 后台解码**：`uploadToGPU()` 中将纹理加载提交到后台线程池（`Executors.newFixedThreadPool(2)`）。加载完成后将 `BufferedImage` / 像素缓冲区存到 `AtomicReference` 队列。

**阶段 2 — GL 上传**：`processPendingUploads()` 中轮询已完成的纹理加载，调用 `Texture.loadFromBuffer(pixels, ...)` 或等价方法在 GL 线程创建纹理对象。

关键改动点：
- `MeshEntry` 纹理字段从 `Texture?` 改为可延迟绑定
- 新增 `PendingTexture` 数据类（路径 + 类型标记）
- `SceneManager` 持有后台 executor，在 `dispose()` 时关闭
- `Texture` 增加静态工厂 `loadFromBuffer()`（跳过 STB 解码，直接上传像素）

### 影响文件

| 文件 | 改动量 |
|---|---|
| `graphics/Texture.kt` | 增加 `loadFromBuffer()` 工厂方法 |
| `scene/SceneObject.kt` | `uploadToGPU()` 改为异步提交 |
| `scene/SceneManager.kt` | 持有 executor，`processPendingUploads()` 上传纹理 |
| 新增 `graphics/AsyncTextureLoader.kt` | 后台纹理解码器 |

---

## 实施顺序

1. Bug 1（Config）— 影响面最大，先做
2. Bug 2（Phong shader）— 独立改动
3. Bug 3（异步纹理）— 依赖 Texture/SceneObject 改动
