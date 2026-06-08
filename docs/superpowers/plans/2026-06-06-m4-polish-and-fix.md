# M4 缺陷修复与补齐 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复后处理/MSAA冲突并启用Bloom+FXAA+ACES，启用阴影映射，新增动画播放控制面板。

**Architecture:** 关闭GLCanvas MSAA（FXAA替代抗锯齿），启用完整后处理链。AnimationPlayer通过SceneManager桥接接入渲染循环，AnimationPanel通过EventBus监听选中模型的变化。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6, OpenGL 3.3 Core, JOML 1.10.5, Maven

---

### Task 1: 后处理修复 + 阴影启用

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/LightManager.kt`

- [ ] **Step 1: 关闭 MSAA**

修改 `ViewportPanel.kt`，GLCanvas 构造参数 msaa 从 `4` 改为 `-1`：

```kotlin
canvas = GLCanvas(
    LWJGLExecutor.LWJGL_MODULE,
    false,              // flipY
    -1,                 // msaa (disabled, FXAA replaces it)
```

- [ ] **Step 2: 启用后处理 + 阴影默认**

修改 `Config.kt`：
```kotlin
var postProcessing: Boolean = true,   // was false
```

修改 `LightManager.kt`：
```kotlin
var castsShadows: Boolean = true,     // was false
```

- [ ] **Step 3: 注册后处理特效到 Renderer**

修改 `Renderer.kt`，在 `init()` 方法末尾添加特效注册：

```kotlin
fun init() {
    // ... existing init code ...
    postPipeline.init()

    // Register post-processing effects (order: Bloom → FXAA → ACES)
    val bloom = BloomEffect()
    bloom.init(viewportW, viewportH)
    postPipeline.addEffect(bloom)
    postPipeline.addEffect(FXAAEffect().also { it.init() })
    postPipeline.addEffect(ACESToneMapEffect().also { it.init() })
}
```

需要在文件顶部添加 import：
```kotlin
import com.bingbaihanji.fxgl3d.renderer.post.BloomEffect
import com.bingbaihanji.fxgl3d.renderer.post.FXAAEffect
import com.bingbaihanji.fxgl3d.renderer.post.ACESToneMapEffect
```

同时需要把 viewportW/viewportH 参数传入 init——当前 Renderer.init() 无参数。改为在首次 render() 调用时延迟初始化特效，或存储 viewport 尺寸。

**更简单的方案**：在 `render()` 方法第一次调用时初始化特效（懒加载），避免修改 init 签名：

```kotlin
private var effectsInitialized = false

fun render(...) {
    // ... existing code before postPipeline.apply() ...

    // Lazy init post effects on first frame
    if (Config.render.postProcessing && !effectsInitialized) {
        val bloom = BloomEffect()
        bloom.init(viewportW, viewportH)
        postPipeline.addEffect(bloom)
        postPipeline.addEffect(FXAAEffect().also { it.init() })
        postPipeline.addEffect(ACESToneMapEffect().also { it.init() })
        effectsInitialized = true
    }

    // Post-processing
    if (Config.render.postProcessing) {
        postPipeline.apply()
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        postPipeline.blitToScreen()
    }
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

---

### Task 2: 动画面板 UI

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/AnimationPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt`

- [ ] **Step 1: SceneManager 集成 AnimationPlayer**

修改 `SceneManager.kt`：

添加字段和导入：
```kotlin
import com.bingbaihanji.fxgl3d.animation.AnimationPlayer

val animationPlayer = AnimationPlayer()
```

在 `loadModel()` 中，模型加载成功后绑定动画：
```kotlin
// Bind animations from last loaded glTF
val loader = loaderRegistry.loaders[".${File(path).extension.lowercase()}"]
if (loader is com.bingbaihanji.fxgl3d.loader.GltfLoader) {
    animationPlayer.unbindAll()
    animationPlayer.bindObject(obj)
    animationPlayer.currentClip = loader.lastAnimations.firstOrNull()
    if (animationPlayer.currentClip != null) {
        animationPlayer.play()
    }
}
```

添加更新方法：
```kotlin
fun updateAnimation(deltaTime: Float) {
    animationPlayer.update(deltaTime)
}
```

- [ ] **Step 2: 渲染循环调用**

修改 `ViewportPanel.kt`，在 `addOnRenderEvent` 中添加动画更新：

在渲染事件开头添加 delta time 计算和动画更新：
```kotlin
private var lastFrameTime = System.nanoTime()

canvas.addOnRenderEvent {
    val now = System.nanoTime()
    val dt = ((now - lastFrameTime) / 1_000_000_000f).coerceAtMost(0.1f)
    lastFrameTime = now
    sceneManager.updateAnimation(dt)

    sceneManager.processPendingUploads()
    // ... rest of render code
```

- [ ] **Step 3: 创建 AnimationPanel**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/AnimationPanel.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.geometry.Pos
import javafx.scene.control.*
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox

class AnimationPanel(private val sceneManager: SceneManager) : VBox(4.0) {
    private val player get() = sceneManager.animationPlayer
    private val title = Label("动画").apply { style = "-fx-font-weight: bold; -fx-font-size: 12px;" }
    private val clipLabel = Label("无动画")
    private val timeLabel = Label("0.0s / 0.0s")
    private val progress = Slider(0.0, 1.0, 0.0).apply { prefWidth = 180.0 }
    private val speedSpinner = SpinnerValueFactory.DoubleSpinnerValueFactory(0.1, 5.0, 1.0, 0.1)
    private val loopCheck = CheckBox("循环").apply { isSelected = true }
    private var updatingUI = false
    private var lastTime = System.nanoTime()

    init {
        prefWidth = 220.0
        style = "-fx-padding: 8; -fx-background-color: #e8e8e8; -fx-border-color: #ccc; -fx-border-width: 1 0 0 0;"

        val controls = HBox(6.0, 
            Button("▶").apply { setOnAction { player.play() }; style = "-fx-font-size: 10px; -fx-padding: 1 6;" },
            Button("⏸").apply { setOnAction { player.pause() }; style = "-fx-font-size: 10px; -fx-padding: 1 6;" },
            Button("⏹").apply { setOnAction { player.stop() }; style = "-fx-font-size: 10px; -fx-padding: 1 6;" },
        ).apply { alignment = Pos.CENTER }

        val speedBox = HBox(4.0, Label("速度"), Spinner(speedSpinner).apply {
            prefWidth = 70.0; isEditable = true
            valueProperty().addListener { _, _, v -> player.speed = v.toFloat() }
        }).apply { alignment = Pos.CENTER }

        progress.valueProperty().addListener { _, _, v ->
            if (!updatingUI) { player.currentTime = v * (player.currentClip?.duration ?: 1.0) }
        }
        loopCheck.setOnAction { player.loop = loopCheck.isSelected }

        children.addAll(title, clipLabel, timeLabel, progress, controls, speedBox, loopCheck)
        isVisible = false; isManaged = false

        EventBus.subscribe<SelectionChangedEvent> { event ->
            val obj = event.sceneObject
            val clip = player.currentClip
            val hasAnim = obj != null && clip != null
            isVisible = hasAnim; isManaged = hasAnim
            if (hasAnim) {
                clipLabel.text = "动画: ${clip!!.name} (${"%.1f".format(clip.duration)}s)"
            }
        }
    }

    fun refresh() {
        val clip = player.currentClip ?: return
        updatingUI = true
        progress.value = if (clip.duration > 0) player.currentTime / clip.duration else 0.0
        timeLabel.text = "${"%.1f".format(player.currentTime)}s / ${"%.1f".format(clip.duration)}s"
        updatingUI = false
    }
}
```

- [ ] **Step 4: MainWindow 集成**

修改 `MainWindow.kt`，在右侧 VBox 添加 AnimationPanel：

```kotlin
root.right = VBox(
    PropertyPanel(),
    AnimationPanel(sceneManager),
    TransformPanel(sceneManager),
).apply {
    prefWidth = 220.0; minWidth = 220.0; maxWidth = 220.0
}
```

添加 import：
```kotlin
import com.bingbaihanji.fxgl3d.ui.panels.AnimationPanel
```

- [ ] **Step 5: 每帧刷新 AnimationPanel UI**

在 `ViewportPanel.addOnRenderEvent` 中，动画更新后刷新 UI：

```kotlin
sceneManager.updateAnimation(dt)
// Refresh animation panel on JavaFX thread
javafx.application.Platform.runLater {
    // Find the AnimationPanel and refresh it — 
    // simpler: store reference in ViewportPanel
}
```

更好的做法：把 AnimationPanel 引用存在 ViewportPanel 中，或者让 AnimationPanel 自己用 Timeline 定时刷新。最简单：在 ViewportPanel 中存储 AnimationPanel 引用。

修改 ViewportPanel 构造函数，添加参数或在 MainWindow 中传递引用。

**最简方案**：AnimationPanel 使用 JavaFX `AnimationTimer` 自驱动刷新，不依赖外部调用：

在 AnimationPanel init 块末尾添加：
```kotlin
val timer = object : javafx.animation.AnimationTimer() {
    override fun handle(now: Long) {
        refresh()
    }
}
timer.start()
```

不需要 ViewportPanel 传递引用。AnimationTimer 每帧在 JavaFX 线程自动刷新。

- [ ] **Step 6: 编译验证**

```bash
mvn compile
```

---

## 自检清单

- [x] M4.1 后处理修复 → Task 1 (MSAA关闭 + 特效注册 + Config启用)
- [x] M4.2 阴影启用 → Task 1 (castsShadows = true)
- [x] M4.3 动画面板 → Task 2 (AnimationPanel + SceneManager + 渲染循环 + MainWindow)
- [x] 无 TBD/TODO 占位符
