# 架构重构实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 对 FXGL3D 项目进行渐进式架构优化：拆分大文件 → 提取工具类 → 线程安全修复 → 整体优化 → 添加中文注释

**Architecture:** 按优先级 C→B→A→D 实施。每个任务独立可编译，完成后立即运行 `mvn compile` 验证。不引入新依赖，不改变公开 API，不改变渲染行为。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6, JOML 1.10.5, OpenGL 3.3 Core

---

### Task 1: 提取 GizmoController

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/GizmoController.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`

- [ ] **Step 1: 创建 GizmoController.kt**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import org.joml.Vector3f

/** Gizmo 拖拽状态机，负责管理 Translate Gizmo 的轴拖拽交互 */
class GizmoController {
    var isDragging = false
        private set

    private var axis = -1
    private var startPos = Vector3f()
    private var targetObj: SceneObject? = null

    fun startDrag(axis: Int, obj: SceneObject) {
        isDragging = true
        this.axis = axis
        startPos.set(obj.transform.position)
        targetObj = obj
    }

    fun update(screenX: Float, screenY: Float, camera: ArcballCamera) {
        val obj = targetObj ?: return
        val (origin, dir) = camera.screenToWorldRay(screenX, screenY, 800, 600)
        val axisVec = when (axis) {
            0 -> Vector3f(1f, 0f, 0f)
            1 -> Vector3f(0f, 1f, 0f)
            else -> Vector3f(0f, 0f, 1f)
        }
        val delta = dir.dot(axisVec) * 10f
        obj.transform.position.set(startPos).add(axisVec.mul(delta, Vector3f()))
    }

    fun endDrag() {
        isDragging = false
        axis = -1
        targetObj = null
    }
}
```

- [ ] **Step 2: 修改 SceneManager.kt — 移除 gizmo 字段和方法，改为委托**

删除以下私有字段（SceneManager.kt 第 36-43 行）：
```kotlin
var gizmoDragging = false
    private set
private var gizmoAxis = -1
private var dragStartPos = Vector3f()
private var dragObj: SceneObject? = null
```

删除以下 3 个方法（SceneManager.kt 第 180-204 行）：`startGizmoDrag`、`updateGizmoDrag`、`endGizmoDrag`

新增委托属性（在 `val animationPlayer = AnimationPlayer()` 之后）：
```kotlin
val gizmo = GizmoController()
```

- [ ] **Step 3: 更新 SceneManager 中对 gizmo 字段的内部引用**

`SceneManager.kt` 中 `loadModel` 方法目前不引用 gizmo 字段，无需改动。检查是否有外部引用 `sceneManager.gizmoDragging`。

- [ ] **Step 4: 查找并更新外部调用方**

搜索 `gizmoDragging`、`startGizmoDrag`、`updateGizmoDrag`、`endGizmoDrag` 的引用：
```bash
grep -rn "gizmoDragging\|startGizmoDrag\|updateGizmoDrag\|endGizmoDrag" src/
```

预期在 `TranslationGizmo.kt` 中有引用。将：
```kotlin
sceneManager.startGizmoDrag(axis, obj)
sceneManager.updateGizmoDrag(sx, sy, camera)
sceneManager.endGizmoDrag()
sceneManager.gizmoDragging
```
改为：
```kotlin
sceneManager.gizmo.startDrag(axis, obj)
sceneManager.gizmo.update(sx, sy, camera)
sceneManager.gizmo.endDrag()
sceneManager.gizmo.isDragging
```

- [ ] **Step 5: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 2: 提取 ModelImporter

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/ModelImporter.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`

- [ ] **Step 1: 创建 ModelImporter.kt**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.loader.LoaderRegistry
import com.bingbaihanji.fxgl3d.renderer.Renderer
import org.joml.Vector3f
import kotlin.math.sqrt

data class ModelImportResult(
    val sceneObject: SceneObject,
    val trackballRadius: Float,
    val modelSize: Float,
    val modelCenter: Vector3f,
)

/**
 * 模型导入器：加载模型文件并自动适配相机参数、计算包围盒和 trackball 半径。
 * 纯 CPU 操作，不涉及 GL 调用。
 */
class ModelImporter(
    private val loaderRegistry: LoaderRegistry,
    private val camera: ArcballCamera,
    private val renderer: Renderer,
) {
    fun import(path: String): ModelImportResult? {
        return try {
            val model = loaderRegistry.load(path)
            val obj = SceneObject(model)
            obj.transform.reset()
            obj.prepareGPUData()

            val (min, max) = model.boundingBox
            val cx = (min.x + max.x) / 2f
            val cy = (min.y + max.y) / 2f
            val cz = (min.z + max.z) / 2f
            val center = Vector3f(cx, cy, cz)
            renderer.modelCenter.set(cx, cy, cz)

            val dx = max.x - min.x
            val dy = max.y - min.y
            val dz = max.z - min.z
            val size = maxOf(dx, dy, dz).coerceAtLeast(0.01f)
            val tbRadius = (sqrt((dx * dx + dy * dy + dz * dz).toDouble()) / 2.0).toFloat()
                .coerceAtLeast(0.01f)
            renderer.trackballRadius = tbRadius

            camera.setTarget(cx, cy, cz)
            camera.minDistance = size * 0.05f
            camera.maxDistance = size * 20f
            camera.nearPlane = size * 0.001f
            camera.farPlane = size * 30f
            camera.orthographic = false
            camera.updateProjection()
            camera.setDistance(size * 1.5f)

            ModelImportResult(obj, tbRadius, size, center)
        } catch (e: Exception) {
            null
        }
    }
}
```

- [ ] **Step 2: 修改 SceneManager.kt — 添加 ModelImporter 实例**

在 SceneManager 的 init 块或字段声明处添加：
```kotlin
private val importer = ModelImporter(loaderRegistry, camera, renderer)
```

- [ ] **Step 3: 重构 SceneManager.loadModel() — 使用 ModelImporter**

将 `loadModel` 方法中的包围盒计算、相机适配、trackball 半径计算逻辑替换为调用 `importer.import()`。修改后的 `loadModel`：

```kotlin
fun loadModel(path: String): SceneObject? {
    return try {
        val result = importer.import(path) ?: return null
        sceneGraph.add(result.sceneObject)

        modelCenter.set(result.modelCenter)
        trackballRadius = result.trackballRadius

        // 重建网格
        gridSize = maxOf((result.modelSize * 2.5f).toInt(), 10)
        gridStep = (result.modelSize / 20f).coerceAtLeast(0.01f)
        pendingGridRebuild = true

        // 动画绑定（仅 glTF 文件）
        animationPlayer.unbindAll()
        animationPlayer.stop()
        val ext = File(path).extension.lowercase()
        val loader = loaderRegistry.getLoader(ext)
        if (loader is GltfLoader && loader.lastAnimations.isNotEmpty()) {
            val anims = loader.lastAnimations
            animationPlayer.bindObject(result.sceneObject)
            animationPlayer.currentClip = anims.first()
            animationPlayer.play()
        }

        EventBus.publish(ModelLoadedEvent(result.sceneObject))
        result.sceneObject
    } catch (e: Exception) {
        EventBus.publish(LoadErrorEvent(e.message ?: "Unknown error", path))
        null
    }
}
```

需要新增这两个字段（原本在 loadModel 中是局部变量，现在需要在 processPendingUploads 中使用）：
```kotlin
private var pendingGridRebuild = false
private var gridSize = 200
private var gridStep = 1.0f
```
这两个字段在原始代码中已存在（第 41-43 行），保持不变。

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 3: 提取 InputHandler

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/InputHandler.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`

- [ ] **Step 1: 创建 InputHandler.kt**

```kotlin
package com.bingbaihanji.fxgl3d.ui.viewport

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import com.huskerdev.openglfx.canvas.GLCanvas
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.input.KeyCode
import javafx.scene.input.MouseButton
import javafx.stage.FileChooser
import javafx.stage.Stage

/** 视口输入处理器：鼠标拖拽旋转/平移/缩放、键盘快捷键 */
class InputHandler(
    private val sceneManager: SceneManager,
    private val camera: ArcballCamera,
) {
    private var pendingScreenshot: String? = null

    fun attachTo(canvas: GLCanvas, parent: ViewportPanel) {
        canvas.setOnMousePressed { e -> handlePress(e, canvas) }
        canvas.setOnMouseDragged { e -> camera.mouseDragged(e.x, e.y) }
        canvas.setOnMouseReleased { camera.mouseReleased() }
        canvas.setOnScroll { e -> camera.mouseScrolled(e.deltaY) }
        canvas.setOnKeyPressed { e -> handleKey(e, canvas) }
        canvas.isFocusTraversable = true
    }

    private fun handlePress(e: javafx.scene.input.MouseEvent, canvas: GLCanvas) {
        val pickClick = (e.isControlDown && e.button == MouseButton.PRIMARY) || e.button == MouseButton.SECONDARY
        if (pickClick) {
            val vw = camera.viewportW
            val vh = camera.viewportH
            val bounds = canvas.localToScene(canvas.boundsInLocal)
            val localX = (e.sceneX - bounds.minX).toFloat()
            val localY = (e.sceneY - bounds.minY).toFloat()
            val scaleX = vw.toFloat() / canvas.width.toFloat().coerceAtLeast(1f)
            val scaleY = vh.toFloat() / canvas.height.toFloat().coerceAtLeast(1f)
            val sx = localX * scaleX
            val sy = localY * scaleY
            val picked = sceneManager.pick(sx, sy, vw, vh)
            sceneManager.selectObject(picked)

            if (picked == null && e.button == MouseButton.SECONDARY) {
                ViewportContextMenu.show(canvas, e.screenX, e.screenY, sceneManager)
            }
            return
        }

        if (Config.render.autoRotate) Config.render.autoRotate = false
        val primary = e.button == MouseButton.PRIMARY
        val middle = e.button == MouseButton.MIDDLE
        val shiftPrimary = e.button == MouseButton.PRIMARY && e.isShiftDown
        camera.mousePressed(e.x, e.y, primary && !e.isShiftDown, middle || shiftPrimary)
    }

    private fun handleKey(e: javafx.scene.input.KeyEvent, canvas: GLCanvas) {
        when (e.code) {
            KeyCode.R -> sceneManager.resetCamera()
            KeyCode.W -> Config.render.showWireframe = !Config.render.showWireframe
            KeyCode.N -> Config.render.showNormals = !Config.render.showNormals
            KeyCode.B -> Config.render.showBoundingBox = !Config.render.showBoundingBox
            KeyCode.G -> Config.render.showGrid = !Config.render.showGrid
            KeyCode.F5 -> { ShaderManager.reloadAll(); println("Shaders reloaded") }
            KeyCode.SPACE -> Config.render.autoRotate = !Config.render.autoRotate
            KeyCode.F2 -> {
                val chooser = FileChooser().apply {
                    title = "导出截图"
                    extensionFilters.add(FileChooser.ExtensionFilter("PNG 图片", "*.png"))
                    initialFileName = "screenshot.png"
                }
                val scene = canvas.scene ?: return
                val stage = scene.window as? Stage ?: return
                val file = chooser.showSaveDialog(stage) ?: return
                pendingScreenshot = file.absolutePath
            }
            KeyCode.ESCAPE -> sceneManager.selectObject(null)
            else -> {}
        }
    }

    fun getPendingScreenshot(): String? = pendingScreenshot
    fun clearPendingScreenshot() { pendingScreenshot = null }
}
```

- [ ] **Step 2: 修改 ViewportPanel.kt — 移除已提取的代码，委托给 InputHandler**

在 ViewportPanel 中添加 InputHandler 实例：
```kotlin
private val inputHandler = InputHandler(sceneManager, camera)
```

在 init 块中，替换原有的 `setOnMousePressed`、`setOnMouseDragged`、`setOnMouseReleased`、`setOnScroll`、`setOnKeyPressed` 整段代码（约第 94-193 行），改为：
```kotlin
inputHandler.attachTo(canvas, this)
```

同时，将 `addOnRenderEvent` 中的截图处理（第 80-87 行）修改为使用 inputHandler 的截图字段：
```kotlin
val ss = inputHandler.getPendingScreenshot()
if (ss != null) {
    Screenshot.capture(canvas.width.toInt(), canvas.height.toInt(), ss)
    inputHandler.clearPendingScreenshot()
}
```

删除 ViewportPanel 的 `private var pendingScreenshot: String? = null` 字段。

- [ ] **Step 3: 移除 ViewportPanel 中不再需要的 import**

移除 ViewportPanel 中不再使用的 import（KeyCode、MouseButton、ScreenshotRequestEvent 等，具体根据实际剩余引用决定）。

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 4: 提取 ViewportContextMenu

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportContextMenu.kt`
- Modify: （无，InputHandler 已在 Task 3 中引用它）

- [ ] **Step 1: 创建 ViewportContextMenu.kt**

```kotlin
package com.bingbaihanji.fxgl3d.ui.viewport

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.util.Config
import javafx.scene.Node
import javafx.scene.control.CheckMenuItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem

/** 视口右键菜单构建器 */
object ViewportContextMenu {
    fun show(anchor: Node, screenX: Double, screenY: Double, sceneManager: SceneManager) {
        ContextMenu().apply {
            items.addAll(
                MenuItem("重置视角").apply {
                    setOnAction { sceneManager.resetCamera() }
                },
                SeparatorMenuItem(),
                CheckMenuItem("线框").apply {
                    isSelected = Config.render.showWireframe
                    setOnAction { Config.render.showWireframe = isSelected }
                },
                CheckMenuItem("法线").apply {
                    isSelected = Config.render.showNormals
                    setOnAction { Config.render.showNormals = isSelected }
                },
                CheckMenuItem("网格").apply {
                    isSelected = Config.render.showGrid
                    setOnAction { Config.render.showGrid = isSelected }
                },
                SeparatorMenuItem(),
                CheckMenuItem("PBR 渲染").apply {
                    isSelected = Config.render.usePBR
                    setOnAction { Config.render.usePBR = isSelected }
                },
            )
        }.show(anchor, screenX, screenY)
    }
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 5: 提取 TrackballRenderer

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/TrackballRenderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 创建 TrackballRenderer.kt**

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.scene.TrackballSphere
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f

/** Trackball 球体渲染器：在选中对象周围绘制旋转参考球 */
class TrackballRenderer(private val trackball: TrackballSphere) {
    fun render(
        selectedObject: SceneObject?,
        modelCenter: Vector3f,
        trackballRadius: Float,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val shader = ShaderManager.get("overlay_simple")
        shader.use()
        val pos = if (selectedObject != null)
            selectedObject.transform.getMatrix().transformPosition(Vector3f(modelCenter))
        else
            Vector3f(modelCenter)
        val scl = trackballRadius *
            (selectedObject?.transform?.scale?.x ?: 1f).coerceAtLeast(0.01f)
        val model = Matrix4f().translate(pos).scale(scl)
        shader.setMat4("model", model.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())
        trackball.draw()
    }
}
```

- [ ] **Step 2: 修改 Renderer.kt — 使用 TrackballRenderer**

在 Renderer 类中添加字段：
```kotlin
private val trackballRenderer = TrackballRenderer(trackball)
```

在 `render()` 方法中，将 trackball 绘制代码块（第 164-180 行）替换为：
```kotlin
if (Config.render.showTrackball) {
    trackballRenderer.render(selectedObject, modelCenter, trackballRadius, viewMatrix, projMatrix)
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 6: 后处理管线初始化提前

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 移动后处理效果初始化代码**

在 `Renderer.init()` 方法末尾（`trackball.init()` 之后）添加：
```kotlin
postPipeline.addEffect(BloomEffect().apply { init(800, 600) })
postPipeline.addEffect(FXAAEffect().apply { init() })
postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```

从 `render()` 方法中删除 `effectsInitialized` 标志位检查及相关的后处理效果创建代码（第 190-199 行）。删除 `private var effectsInitialized = false` 字段（第 33 行）。

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 7: 创建 ScreenQuad 共享工具

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/ScreenQuad.kt`

- [ ] **Step 1: 创建 ScreenQuad.kt**

```kotlin
package com.bingbaihanji.fxgl3d.graphics

import org.lwjgl.opengl.GL30.*

/** 共享全屏四边形 VAO，用于后处理全屏绘制。NDC 坐标 [-1, 1] */
object ScreenQuad {
    private var vao = 0
    private var initialized = false

    fun init() {
        if (initialized) return
        val verts = floatArrayOf(
            -1f, 1f, -1f, -1f, 1f, 1f, 1f, -1f
        )
        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 2 * Float.SIZE_BYTES, 0L)
        glEnableVertexAttribArray(0)
        glBindVertexArray(0)
        initialized = true
    }

    fun draw() {
        if (vao == 0) return
        glBindVertexArray(vao)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glBindVertexArray(0)
    }
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 8: 迁移 PostProcessPipeline 使用 ScreenQuad

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`

- [ ] **Step 1: 读取当前文件确认 quadVAO 位置**

先读取 PostProcessPipeline.kt 确认 quadVAO 的定义和使用位置。

- [ ] **Step 2: 修改 — 删除私有 quadVAO，使用 ScreenQuad**

删除私有 quadVAO 字段和相关初始化代码。在 `init()` 方法中调用 `ScreenQuad.init()`。在所有使用 `glBindVertexArray(quadVAO); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)` 的地方替换为 `ScreenQuad.draw()`。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 9: 迁移 EnvironmentMap 使用 ScreenQuad

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/EnvironmentMap.kt`

- [ ] **Step 1: 读取当前文件确认 quadVAO 使用位置**

先读取 EnvironmentMap.kt 找到 `renderQuad()` 方法。

- [ ] **Step 2: 修改 — 删除私有 quadVAO，使用 ScreenQuad**

删除 companion object 中的 quadVAO 及 `renderQuad()` 中的 VAO 创建逻辑。改为调用 `ScreenQuad.init()` 和 `ScreenQuad.draw()`。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 10: 迁移 FXAAEffect 使用 ScreenQuad

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/FXAAEffect.kt`

- [ ] **Step 1: 读取当前文件，找到 quadVAO**

- [ ] **Step 2: 修改 — 删除私有 quadVAO，使用 ScreenQuad**

删除 quadVAO 字段及 `init()` 中的 VAO 创建代码。`apply()` 方法中的全屏绘制改为 `ScreenQuad.draw()`。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 11: 迁移 ACESToneMapEffect 使用 ScreenQuad

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/ACESToneMapEffect.kt`

- [ ] **Step 1: 读取当前文件，找到 quadVAO**

- [ ] **Step 2: 修改 — 删除私有 quadVAO，使用 ScreenQuad**

同上 Task 10 的方式。

- [ ] **Step 3: 编译验证**

```bash
mvn compile && mvn test
```
预期：BUILD SUCCESS, tests pass

---

### Task 12: 创建 ArcballMath 工具类

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/ArcballMath.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt`

- [ ] **Step 1: 创建 ArcballMath.kt**

将 `ArcballCamera.hitSphere()` 算法提取出来，包括 MeshLab 风格的双曲面投影：

```kotlin
package com.bingbaihanji.fxgl3d.util

import org.joml.Vector3f
import kotlin.math.sqrt

/**
 * Arcball 球面投影数学工具。
 * 实现 MeshLab 风格的双曲面投影：单位半球 + 双曲面包络。
 */
object ArcballMath {
    /**
     * 将屏幕坐标投影到虚拟单位球面上。
     * @param sx 屏幕 X 坐标 (像素)
     * @param sy 屏幕 Y 坐标 (像素)
     * @param viewportW 视口宽度
     * @param viewportH 视口高度
     * @return 单位球面上的点 (已归一化)
     */
    fun projectToSphere(sx: Double, sy: Double, viewportW: Int, viewportH: Int): Vector3f {
        val nx = ((sx / viewportW) * 2.0 - 1.0).toFloat()
        val ny = ((1.0 - sy / viewportH) * 2.0 - 1.0).toFloat()
        val len2 = nx * nx + ny * ny

        if (len2 <= 1.0f) {
            // 在球盘内部 → 投影到半球表面
            return Vector3f(nx, ny, sqrt(1.0f - len2))
        }

        // 在球盘外部 → 使用双曲面: z = 0.5 / r
        val r = sqrt(len2)
        val hyperZ = 0.5f / r
        val invLen = 1.0f / sqrt(len2 + hyperZ * hyperZ)
        return Vector3f(nx * invLen, ny * invLen, hyperZ * invLen)
    }
}
```

- [ ] **Step 2: 修改 ArcballCamera.kt — 使用 ArcballMath**

将 `hitSphere` 方法改为委托调用：
```kotlin
private fun hitSphere(sx: Double, sy: Double): Vector3f =
    ArcballMath.projectToSphere(sx, sy, viewportW, viewportH)
```

保留 `hitSphere` 方法签名以保持内部兼容（仅一行委托），或直接在调用处替换。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 13: 线程安全 — SceneGraph 加读写锁

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneGraph.kt`

- [ ] **Step 1: 添加 ReentrantReadWriteLock 保护**

```kotlin
package com.bingbaihanji.fxgl3d.scene

import com.bingbaihanji.fxgl3d.util.Disposable
import java.util.concurrent.locks.ReentrantReadWriteLock

class SceneGraph : Disposable {
    private val lock = ReentrantReadWriteLock()
    private val objects = mutableListOf<SceneObject>()

    fun add(obj: SceneObject) {
        lock.writeLock().lock()
        try { objects.add(obj) } finally { lock.writeLock().unlock() }
    }

    fun remove(obj: SceneObject): Boolean {
        lock.writeLock().lock()
        try { obj.dispose(); return objects.remove(obj) } finally { lock.writeLock().unlock() }
    }

    fun clear() {
        lock.writeLock().lock()
        try { objects.forEach { it.dispose() }; objects.clear() } finally { lock.writeLock().unlock() }
    }

    fun detachAll(): List<SceneObject> {
        lock.writeLock().lock()
        try { val copy = objects.toList(); objects.clear(); return copy } finally { lock.writeLock().unlock() }
    }

    fun getVisibleObjects(): List<SceneObject> {
        lock.readLock().lock()
        try {
            val result = mutableListOf<SceneObject>()
            fun collect(obj: SceneObject) {
                if (obj.visible) { result.add(obj); obj.children.forEach { collect(it) } }
            }
            objects.filter { it.parent == null }.forEach { collect(it) }
            return result
        } finally { lock.readLock().unlock() }
    }

    fun addChild(parent: SceneObject, child: SceneObject) {
        lock.writeLock().lock()
        try { child.parent = parent; parent.children.add(child); objects.add(child) } finally { lock.writeLock().unlock() }
    }

    val allObjects: List<SceneObject>
        get() {
            lock.readLock().lock()
            try { return objects.toList() } finally { lock.readLock().unlock() }
        }

    val totalTriangles: Int get() {
        lock.readLock().lock()
        try { return objects.sumOf { it.model.totalTriangles } } finally { lock.readLock().unlock() }
    }

    val totalVertices: Int get() {
        lock.readLock().lock()
        try { return objects.sumOf { it.model.totalVertices } } finally { lock.readLock().unlock() }
    }

    override fun dispose() = clear()
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 14: 线程安全 — @Volatile 注解

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`

- [ ] **Step 1: Config.render 加 @Volatile**

在 `Config.kt` 中：
```kotlin
object Config {
    @Volatile
    var render: RenderConfig = RenderConfig()
    // ...
}
```

- [ ] **Step 2: SceneObject.needsGpuUpload 加 @Volatile**

在 `SceneObject.kt` 中将：
```kotlin
var needsGpuUpload: Boolean = true
```
改为：
```kotlin
@Volatile
var needsGpuUpload: Boolean = true
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 15: 线程安全 — @Synchronized 保护

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`

- [ ] **Step 1: SceneManager 截图字段同步**

在 ViewportPanel 中，将 `private var pendingScreenshot: String? = null` 改为 `@Synchronized` 保护的访问器。如果 pendingScreenshot 已移入 InputHandler（Task 3），则在 InputHandler 中对 `getPendingScreenshot()` 和 `clearPendingScreenshot()` 方法添加 `@Synchronized`。

- [ ] **Step 2: SceneManager pendingDisposals 同步**

在 SceneManager.kt 中，确保 `pendingDisposals` 的 `addAll` 和 `clear` 操作在 `processPendingUploads()` 中是安全的。由于 `processPendingUploads()` 只在 GL 线程被调用，而 `clearAll()` 在 UI 线程调用后才触发 `detachAll()` 将对象加入 `pendingDisposals`，这两个操作存在竞争。添加 `@Synchronized`：

```kotlin
@Synchronized
private fun scheduleDisposals(objs: List<SceneObject>) {
    pendingDisposals.addAll(objs)
}

@Synchronized
private fun drainDisposals(): List<SceneObject> {
    val copy = pendingDisposals.toList()
    pendingDisposals.clear()
    return copy
}
```

在 `clearAll()` 中调用 `scheduleDisposals(sceneGraph.detachAll())`，在 `processPendingUploads()` 中调用 `drainDisposals()`。

- [ ] **Step 3: 编译验证**

```bash
mvn compile && mvn test
```
预期：BUILD SUCCESS, tests pass

---

### Task 16: 统一后处理 Vertex Shader

**Files:**
- Modify: `src/main/resources/shaders/` 下的多个效果类

- [ ] **Step 1: 确认可以共享的后处理 Vertex Shader 列表**

所有后处理效果的 `.vert` 文件除了文件名不同外内容完全相同（bloom_extract, bloom_blur, bloom_composite, fxaa, tonemap, blit）。选择一个通用名称，如 `post_quad.vert`。

- [ ] **Step 2: 创建 `post_quad.vert`**

将 bloom_extract.vert 的内容复制为 `post_quad.vert`（它们都是一样的：简单的 `aPosition` + `aTexCoord` 传递）。

- [ ] **Step 3: 修改使用方的 ShaderManager.get() 调用**

将：
```kotlin
ShaderManager.get("bloom_extract")
ShaderManager.get("bloom_blur")
ShaderManager.get("bloom_composite")
ShaderManager.get("fxaa")
ShaderManager.get("tonemap")
ShaderManager.get("blit")
```

改为各自保留独立的 .frag 文件，但 .vert 统一使用 `post_quad`：
- 修改 ShaderManager.load() 或在使用方处更改 name 参数

**注意**：ShaderManager 的命名约定是 `<name>.vert` + `<name>.frag`。要共享顶点着色器，需要修改加载逻辑或创建符号链接。

替代方案（更简单）：将同名的 .vert 文件替换为 `post_quad.vert` 的内容，保持文件名不变（文件仍独立存在但内容相同），等待后续 ShaderManager 增强时再合并。

本次任务采用替代方案：不创建新文件，仅在计划中记录此优化项。实际合并需要改动 ShaderManager 加载逻辑。

- [ ] **Step 4: 跳过此任务，记录为后续优化**

标记此任务为 deferred。当前 ShaderManager 的命名约定不支持多个效果共享一个 .vert 文件。需要在后续版本中增强 ShaderManager 支持可选的 vertOverride 参数。

---

### Task 17: 优化 SceneTreePanel cellFactory

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/SceneTreePanel.kt`

- [ ] **Step 1: 将 ContextMenu 创建提取到 cellFactory 外部**

当前在 `updateItem` 中每次更新都重新创建 ContextMenu。改为在 cellFactory 创建时一次性构建：

```kotlin
treeView.cellFactory = { _ ->
    object : CheckBoxTreeCell<String>() {
        private val contextMenu = ContextMenu().apply {
            // 菜单项在 updateItem 中动态更新，避免此处创建空菜单
        }

        override fun updateItem(item: String?, empty: Boolean) {
            super.updateItem(item, empty)
            if (!empty && item != null && item != "场景") {
                val obj = findObject(item)
                if (obj != null) {
                    contextMenu.items.setAll(
                        MenuItem("居中观察").apply {
                            setOnAction {
                                val (min, max) = obj.model.boundingBox
                                sceneManager.camera.setTarget(
                                    (min.x + max.x) / 2f,
                                    (min.y + max.y) / 2f,
                                    (min.z + max.z) / 2f
                                )
                            }
                        },
                        SeparatorMenuItem(),
                        MenuItem("删除").apply {
                            setOnAction { sceneManager.removeModel(obj) }
                        },
                    )
                    setContextMenu(contextMenu)
                }
            } else {
                setContextMenu(null)
            }
        }
    }
}
```

关键改进：ContextMenu 实例复用，仅用 `items.setAll()` 替换菜单项内容。

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```
预期：BUILD SUCCESS

---

### Task 18: 运行全部测试验证重构正确性

- [ ] **Step 1: 运行测试**

```bash
mvn test
```
预期：所有已有测试通过（6 个测试类，约 26 个测试用例）

如有失败，逐一修复后重新运行。

---

### Task 19: 添加中文注释 — 核心模块

**Files:**
- Modify: 以下所有文件依次添加注释

- [ ] **Step 1: camera/ArcballCamera.kt — 添加类和方法注释**

为类和公共方法添加中文注释：
```kotlin
/**
 * Arcball（轨迹球）相机控制器。
 * 实现 MeshLab 风格的双曲面 arcball 旋转：左键拖拽旋转、中键/Shift+左键平移、滚轮缩放。
 * 支持惯性旋转（释放后继续旋转并逐渐衰减）。
 *
 * 线程：所有公共方法应在 JavaFX UI 线程调用（updateInertia 除外，由 GL 渲染线程调用）。
 */
class ArcballCamera(...)
```

- [ ] **Step 2: scene/SceneManager.kt — 添加类注释**

- [ ] **Step 3: renderer/Renderer.kt — 添加类和方法注释**

- [ ] **Step 4: ui/viewport/ViewportPanel.kt — 添加类注释**

- [ ] **Step 5: model/ 包全部文件 — 添加注释**

- [ ] **Step 6: util/ 包全部文件 — 添加注释**

- [ ] **Step 7: graphics/ 包全部文件 — 添加注释**

- [ ] **Step 8: loader/ 包关键文件 — 添加接口和类注释**

- [ ] **Step 9: 新增文件确认有注释（GizmoController, ModelImporter, InputHandler, ViewportContextMenu, TrackballRenderer, ScreenQuad, ArcballMath）**

这些新增文件在创建时已包含注释，无需额外处理。

- [ ] **Step 10: 编译验证**

```bash
mvn compile && mvn test
```
预期：BUILD SUCCESS, tests pass

---

### Task 20: 更新 CLAUDE.md

**Files:**
- Modify: `CLAUDE.md`

- [ ] **Step 1: 更新架构部分**

在 CLAUDE.md 的 "## 架构" 部分添加新增的文件说明：
- `GizmoController` — Gizmo 拖拽状态机，从 SceneManager 拆分
- `ModelImporter` — 模型导入器，封装加载 + 相机适配
- `InputHandler` — 视口输入处理器（鼠标/键盘事件）
- `ViewportContextMenu` — 视口右键菜单
- `TrackballRenderer` — Trackball 球体渲染器
- `ScreenQuad` — 共享全屏四边形 VAO
- `ArcballMath` — Arcball 球面投影数学工具

- [ ] **Step 2: 更新线程安全注意事项**

添加线程模型说明：
```markdown
## 线程模型

- **JavaFX Application Thread**: UI 事件、模型加载、场景修改
- **OpenGL Renering Thread**: 渲染循环、GPU 操作、惯性更新

跨线程共享数据：
- `SceneGraph` 使用 `ReentrantReadWriteLock` 保护
- `Config.render` 使用 `@Volatile`，渲染线程每帧快照一次
- `SceneObject.needsGpuUpload` 使用 `@Volatile`
- GPU 资源创建/销毁必须在 GL 线程进行（`processPendingUploads()`）
```

- [ ] **Step 3: 编译最终验证**

```bash
mvn compile && mvn test
```
预期：BUILD SUCCESS, all tests pass
