# FXGL3D 3D 模型查看器 Bug 修复与功能增强 — 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 修复 3 个 Bug，新增 6 项功能（可见性复选框、清空模型、导航 Gizmo、惯性旋转、自动旋转、拾取高亮、平移 Gizmo）。

**Architecture:** 分层增量式改动 — 每项功能独立实现，不破坏现有渲染管线。核心改动集中在 camera（旋转）、renderer（新 Pass）、ui（交互绑定）三层。新增 RayPicker（射线求交）、NavGizmo、OutlinePass、TranslationGizmo 四个独立模块。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6 OpenGL 3.3 Core, JOML 1.10.5

---

## 文件结构

```
新增文件:
  src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/NavGizmo.kt     — 视口角落导航坐标轴
  src/main/kotlin/com/bingbaihanji/fxgl3d/util/RayPicker.kt         — 射线生成 + 三角形求交
  src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/OutlinePass.kt — Stencil 轮廓高亮
  src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/TranslationGizmo.kt — 3D 平移手柄

修改文件:
  Texture.kt          — stbi_set_flip_vertically_on_load(true)
  NormalPass.kt       — normalLength 改为从 Config 读取
  Config.kt           — 新增 normalLength, autoRotate, autoRotateSpeed, rotationSensitivity
  PropertyPanel.kt    — 订阅 ModelLoadedEvent
  SceneManager.kt     — clearAll(), selectObject 自动调用, pick(), gizmo 状态
  SceneTreePanel.kt   — CheckBoxTreeItem 替换 TreeItem
  MainMenuBar.kt      — 清空场景菜单项
  MainToolBar.kt      — 清空按钮
  ArcballCamera.kt    — 惯性、灵敏度、screenToWorldRay()、rotateAroundY()
  Renderer.kt         — NavGizmo 集成、OutlinePass 集成、TranslationGizmo 渲染
  ViewportPanel.kt    — 空格自动旋转、Ctrl+点击拾取、Gizmo 拖拽
  OverlayPass.kt      — NavGizmo 渲染复用 overlay shader
```

---

### Task 1: 修复 OBJ 纹理 Y 轴翻转

**Files:** Modify `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt:32,53`

- [ ] **Step 1: 翻转纹理加载方向**

将 `Texture.kt` 中两处 `stbi_set_flip_vertically_on_load(false)` 改为 `true`：

```kotlin
// loadFromFile() — line 32
stbi_set_flip_vertically_on_load(true)

// loadFromMemory() — line 53
stbi_set_flip_vertically_on_load(true)
```

- [ ] **Step 2: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 3: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt
git commit -m "fix: flip OBJ texture vertically by enabling stbi flip on load"
```

---

### Task 2: 修复法线长度过长

**Files:** Modify `Config.kt`, `NormalPass.kt`

- [ ] **Step 1: 在 Config 中新增法线长度配置**

在 `Config.kt` 的 `RenderConfig` 中添加字段：

```kotlin
data class RenderConfig(
    // ... 现有字段保持不变 ...
    var normalLength: Float = 0.1f,  // 新增，原硬编码值 0.2f 减半
)
```

- [ ] **Step 2: 修改 NormalPass 从 Config 读取**

修改 `NormalPass.kt` 第 13 行：

```kotlin
fun render(objects: List<SceneObject>, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
    shader.use()
    shader.setFloat("normalLength", Config.render.normalLength)  // 改为从 Config 读取
    // ... 其余不变 ...
}
```

- [ ] **Step 3: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/NormalPass.kt
git commit -m "fix: reduce normal length to 0.1 and make it configurable via Config"
```

---

### Task 3: 修复属性面板加载后不同步

**Files:** Modify `PropertyPanel.kt`, `SceneManager.kt`

- [ ] **Step 1: SceneManager.loadModel 加载成功后自动选中**

修改 `SceneManager.kt` `loadModel()` 方法，在 `EventBus.publish(ModelLoadedEvent(obj))` 之后加一行：

```kotlin
EventBus.publish(ModelLoadedEvent(obj))
selectObject(obj)  // 新增：加载后自动选中
obj
```

- [ ] **Step 2: PropertyPanel 额外订阅 ModelLoadedEvent**

在 `PropertyPanel.kt` 的 `init` 块中，在 `SelectionChangedEvent` 订阅之后增加 `ModelLoadedEvent` 订阅：

```kotlin
import com.bingbaihanji.fxgl3d.scene.ModelLoadedEvent

// 在 init 块中，SelectionChangedEvent 订阅之后添加：
EventBus.subscribe<ModelLoadedEvent> { event ->
    val m = event.sceneObject.model
    nameLabel.text = "名称: ${m.name}"
    vertsLabel.text = "顶点: ${m.totalVertices}"
    facesLabel.text = "三角面: ${m.totalTriangles}"
    bboxLabel.text = "包围盒: ${formatVec3(m.boundingBox.first)} - ${formatVec3(m.boundingBox.second)}"
    normalLabel.text = "法线: ${if (m.meshes.firstOrNull()?.hasNormals == true) "是" else "否"}"
    texLabel.text = "纹理: ${if (m.meshes.firstOrNull()?.hasTexCoords == true) "是" else "否"}"
}
```

- [ ] **Step 3: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/PropertyPanel.kt src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt
git commit -m "fix: sync property panel on model load by auto-selecting new model"
```

---

### Task 4: 场景树可见性复选框

**Files:** Rewrite `SceneTreePanel.kt`

- [ ] **Step 1: 用 CheckBoxTreeItem 重写 SceneTreePanel**

替换 `SceneTreePanel.kt` 全文：

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.ModelLoadedEvent
import com.bingbaihanji.fxgl3d.scene.ModelRemovedEvent
import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.CheckBoxTreeItem
import javafx.scene.control.TreeView
import javafx.scene.control.cell.CheckBoxTreeCell
import javafx.scene.layout.VBox

class SceneTreePanel(private val sceneManager: SceneManager) : VBox() {
    private val rootItem = CheckBoxTreeItem<String>("场景")
    private val treeView = TreeView(rootItem)

    init {
        rootItem.isIndependent = true
        treeView.isShowRoot = true
        treeView.cellFactory = CheckBoxTreeCell.forTreeView()
        children.add(treeView)
        prefWidth = 200.0

        treeView.selectionModel.selectedItemProperty().addListener { _, _, newVal ->
            val item = newVal?.value ?: return@addListener
            if (item == "场景") return@addListener
            val obj = findObject(item)
            sceneManager.selectObject(obj)
        }

        EventBus.subscribe<ModelLoadedEvent> { event ->
            val item = CheckBoxTreeItem<String>(event.sceneObject.name)
            item.isIndependent = true
            item.isSelected = true
            item.selectedProperty().addListener { _, _, selected ->
                findObject(event.sceneObject.name)?.let { it.visible = selected }
            }
            rootItem.children.add(item)
        }

        EventBus.subscribe<ModelRemovedEvent> { event ->
            rootItem.children.removeIf { it.value == event.sceneObject.name }
        }

        EventBus.subscribe<SelectionChangedEvent> { event ->
            treeView.selectionModel.clearSelection()
            event.sceneObject?.let { obj ->
                rootItem.children.find { it.value == obj.name }?.let { item ->
                    val idx = rootItem.children.indexOf(item)
                    if (idx >= 0) {
                        treeView.selectionModel.select(idx)
                    }
                }
            }
        }
    }

    private fun findObject(name: String) =
        sceneManager.sceneGraph.allObjects.find { it.name == name }
}
```

- [ ] **Step 2: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 3: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/SceneTreePanel.kt
git commit -m "feat: add visibility checkboxes to scene tree panel"
```

---

### Task 5: 一键清空所有模型

**Files:** Modify `SceneManager.kt`, `MainMenuBar.kt`, `MainToolBar.kt`

- [ ] **Step 1: SceneManager 添加 clearAll() 方法**

在 `SceneManager.kt` 中添加方法：

```kotlin
fun clearAll() {
    sceneGraph.clear()
    selectObject(null)
    resetCamera()
}
```

- [ ] **Step 2: 菜单栏添加「清空场景」选项**

修改 `MainMenuBar.kt` 的 `createFileMenu()`，在分隔线之前加入：

```kotlin
import javafx.scene.control.Alert
import javafx.scene.control.ButtonType

val clearItem = MenuItem("清空场景").apply {
    setOnAction {
        if (sceneManager.sceneGraph.allObjects.isEmpty()) return@setOnAction
        val alert = Alert(Alert.AlertType.CONFIRMATION, "确定要清空所有已加载的模型吗？", ButtonType.YES, ButtonType.NO)
        alert.title = "清空场景"
        alert.showAndWait().ifPresent { result ->
            if (result == ButtonType.YES) sceneManager.clearAll()
        }
    }
}
// 添加到 file.items 中，在 exitItem 之前
file.items.addAll(openItem, clearItem, SeparatorMenuItem(), exitItem)
```

- [ ] **Step 3: 工具栏添加「清空」按钮**

修改 `MainToolBar.kt`，在现有 items 中添加：

```kotlin
items.addAll(
    // ... 现有 buttons ...
    Button("打开").apply { ... },
    Button("重置").apply { ... },
    Button("清空").apply {
        setOnAction {
            if (sceneManager.sceneGraph.allObjects.isEmpty()) return@setOnAction
            val alert = Alert(Alert.AlertType.CONFIRMATION, "确定要清空所有已加载的模型吗？", ButtonType.YES, ButtonType.NO)
            alert.title = "清空场景"
            alert.showAndWait().ifPresent { result ->
                if (result == ButtonType.YES) sceneManager.clearAll()
            }
        }
    },
    Separator(),
    // ... 其余 toggle buttons ...
)
```

需要添加 import：
```kotlin
import javafx.scene.control.Alert
import javafx.scene.control.ButtonType
```

- [ ] **Step 4: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/toolbar/MainToolBar.kt
git commit -m "feat: add clear all models with confirmation dialog"
```

---

### Task 6: 视口角落固定 XYZ 导航 Gizmo

**Files:** Create `NavGizmo.kt`, modify `Renderer.kt`, `ArcballCamera.kt`

- [ ] **Step 1: 在 ArcballCamera 中添加获取纯旋转方向的方法**

在 `ArcballCamera.kt` 中添加：

```kotlin
/** 获取不含平移的纯旋转 view matrix（用于导航 Gizmo） */
fun getRotationViewMatrix(): Matrix4f {
    val pos = Vector3f(0f, 0f, 1.5f)  // 固定距离
    return Matrix4f().lookAt(pos, Vector3f(0f, 0f, 0f), rotation.transform(Vector3f(0f, 1f, 0f)))
}
```

- [ ] **Step 2: 创建 NavGizmo.kt**

创建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/NavGizmo.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class NavGizmo : Disposable {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private var axesVao = 0
    private var indexCount = 0

    fun init() {
        val verts = floatArrayOf(
            // X axis — red
            0f, 0f, 0f,  1f, 0f, 0f,
            1f, 0f, 0f,  1f, 0f, 0f,
            // Y axis — green
            0f, 0f, 0f,  0f, 1f, 0f,
            0f, 1f, 0f,  0f, 1f, 0f,
            // Z axis — blue
            0f, 0f, 0f,  0f, 0f, 1f,
            0f, 0f, 1f,  0f, 0f, 1f,
        )
        indexCount = 6

        axesVao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(axesVao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun render(rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int) {
        val gizmoSize = 100
        val x = viewportW - gizmoSize - 10
        val y = viewportH - gizmoSize - 10

        glViewport(x, y, gizmoSize, gizmoSize)
        glClear(GL_DEPTH_BUFFER_BIT) // 独立深度

        shader.use()
        val proj = Matrix4f().ortho(-1.2f, 1.2f, -1.2f, 1.2f, 0.1f, 10f)
        shader.setMat4("view", rotationViewMatrix.toFloatArray())
        shader.setMat4("projection", proj.toFloatArray())
        shader.setMat4("model", Matrix4f().toFloatArray())

        glLineWidth(2f)
        glBindVertexArray(axesVao)
        glDrawArrays(GL_LINES, 0, indexCount)
        glLineWidth(1f)

        glBindVertexArray(0)
    }

    override fun dispose() {
        if (axesVao != 0) glDeleteVertexArrays(axesVao)
    }
}
```

- [ ] **Step 3: 集成到 Renderer**

修改 `Renderer.kt`：

```kotlin
class Renderer(
    private val sceneGraph: SceneGraph,
) {
    // ... 现有 fields ...
    private val navGizmo = NavGizmo()

    fun init() {
        // ... 现有 init 代码 ...
        navGizmo.init()
    }

    fun render(viewMatrix: Matrix4f, projMatrix: Matrix4f, cameraPos: Vector3f,
               rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int) {
        // ... 现有渲染代码 ...

        // 导航 Gizmo
        navGizmo.render(rotationViewMatrix, viewportW, viewportH)

        // 恢复全视口
        glViewport(0, 0, viewportW, viewportH)
    }

    fun dispose() {
        navGizmo.dispose()
    }
}
```

- [ ] **Step 4: 更新 ViewportPanel 中的 render 调用**

修改 `ViewportPanel.kt` 的 `addOnRenderEvent`：

```kotlin
canvas.addOnRenderEvent {
    sceneManager.processPendingUploads()
    sceneManager.renderer.render(
        camera.getViewMatrix(),
        camera.getProjectionMatrix(),
        camera.getPosition(),
        camera.getRotationViewMatrix(),   // 新增
        canvas.width.toInt(),              // 新增
        canvas.height.toInt()              // 新增
    )
}
```

- [ ] **Step 5: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 6: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/NavGizmo.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: add fixed corner navigation gizmo (Blender-style)"
```

---

### Task 7: 旋转优化 — 惯性 + 灵敏度

**Files:** Modify `ArcballCamera.kt`, `Config.kt`

- [ ] **Step 1: 在 ArcballCamera 中添加惯性和灵敏度支持**

修改后的 `ArcballCamera.kt` 关键部分：

```kotlin
class ArcballCamera(
    initialWidth: Int = 800,
    initialHeight: Int = 600,
) {
    // ... 现有 fields 保持不变 ...

    var rotationSensitivity: Float = 1.0f
    private var angularVelocity = Vector3f()
    private var prevDragAngle = 0f
    private var prevDragAxis = Vector3f()
    private var isInertial = false
    private var lastDragTime = 0L

    // ... 现有 init / projectToSphere / setViewport / reset 保持不变 ...

    fun mousePressed(x: Double, y: Double, isPrimary: Boolean, isMiddle: Boolean) {
        lastMX = x
        lastMY = y
        isRotating = isPrimary
        isPanning = isMiddle
        isInertial = false // 任何按下取消惯性
        angularVelocity.set(0f, 0f, 0f)
    }

    fun mouseDragged(x: Double, y: Double) {
        val dx = x - lastMX
        val dy = y - lastMY
        if (isRotating && (dx != 0.0 || dy != 0.0)) {
            val p1 = projectToSphere(lastMX, lastMY)
            val p2 = projectToSphere(x, y)
            val axis = Vector3f(p1).cross(p2).normalize()
            val dot = p1.dot(p2).coerceIn(-1f, 1f)
            val angle = Math.acos(dot.toDouble()).toFloat() * rotationSensitivity

            if (axis.length() > 0.001f) {
                rotation.premul(Quaternionf().fromAxisAngleRad(axis, -angle * 2f))
                prevDragAxis = axis.normalize(Vector3f())
                prevDragAngle = angle * 2f
                lastDragTime = System.nanoTime()
            }
        }
        if (isPanning) {
            // ... 现有 panning 逻辑保持不变 ...
        }
        lastMX = x
        lastMY = y
        updatePosition()
    }

    fun mouseReleased() {
        if (isRotating && prevDragAngle > 0.001f) {
            // 启动惯性：存储当前角速度
            angularVelocity = prevDragAxis.mul(prevDragAngle * 0.5f, Vector3f())
            isInertial = true
        }
        isRotating = false
        isPanning = false
    }

    /** 每帧调用，应用惯性衰减 */
    fun updateInertia() {
        if (!isInertial) return
        val len = angularVelocity.length()
        if (len < 1e-5f) {
            isInertial = false
            angularVelocity.set(0f, 0f, 0f)
            return
        }
        rotation.premul(Quaternionf().fromAxisAngleRad(
            angularVelocity.normalize(Vector3f()), -len))
        angularVelocity.mul(0.92f) // damping
        updatePosition()
    }

    // mouseScrolled / setTarget / get* 方法保持不变 ...
    // ... 其余不变 ...
}
```

需要添加 import：
```kotlin
import org.joml.Vector3f
```

- [ ] **Step 2: 在 Config 中添加灵敏度配置**

修改 `Config.kt` 的 `RenderConfig`：

```kotlin
data class RenderConfig(
    // ... 现有字段 ...
    var rotationSensitivity: Float = 1.0f,
)
```

- [ ] **Step 3: 在 ViewportPanel 渲染循环中调用 updateInertia**

修改 `ViewportPanel.kt` 的 `addOnRenderEvent`：

```kotlin
canvas.addOnRenderEvent {
    sceneManager.processPendingUploads()
    camera.updateInertia()  // 新增
    sceneManager.renderer.render(/* ... */)
}
```

- [ ] **Step 4: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: add inertial rotation and rotation sensitivity to arcball camera"
```

---

### Task 8: 空格切换自动旋转

**Files:** Modify `Config.kt`, `ArcballCamera.kt`, `ViewportPanel.kt`

- [ ] **Step 1: Config 添加自动旋转配置**

修改 `Config.kt` 的 `RenderConfig`：

```kotlin
data class RenderConfig(
    // ... 现有字段 ...
    var autoRotate: Boolean = false,
    var autoRotateSpeed: Float = 0.005f,  // 弧度/帧，约 0.3°/帧
)
```

- [ ] **Step 2: ArcballCamera 添加绕 Y 轴旋转方法**

在 `ArcballCamera.kt` 中添加：

```kotlin
/** 绕世界 Y 轴（经过 target）旋转指定弧度 */
fun rotateAroundTargetY(angle: Float) {
    val yAxis = Vector3f(0f, 1f, 0f)
    rotation.premul(Quaternionf().fromAxisAngleRad(yAxis, angle))
    updatePosition()
}

/** 自动旋转时被任何鼠标操作打断 */
fun cancelAutoRotate() {
    isRotating = false
    isPanning = false
}
```

- [ ] **Step 3: 修改 mousePressed 打断自动旋转**

在 `ArcballCamera.kt` 的 `mousePressed` 中，检测到鼠标按下时自动关闭自动旋转：

注意：不使用 `Config.render.autoRotate = false`（那样 ViewportPanel 中的 toggle 会脱离），而是由 ViewportPanel 来控制。仅需确保手动操作不会与自动旋转冲突（旋转叠加即可）。

实际上，自动旋转是每帧对 rotation 叠加微小角度。手动操作也是叠加 rotation，两者可以共存。但更好的体验是：手动操作时暂时停止自动旋转。我把这个逻辑放 ViewportPanel：

在 `ViewportPanel.kt` 的 mousePressed 处理中：

```kotlin
canvas.setOnMousePressed { e ->
    if (Config.render.autoRotate) {
        Config.render.autoRotate = false  // 手动操作打断自动旋转
    }
    // ... 现有 mousePressed 逻辑 ...
}
```

- [ ] **Step 4: ViewportPanel 空格键 + 渲染循环**

修改 `ViewportPanel.kt`：

在 `addOnRenderEvent` 中添加自动旋转逻辑：

```kotlin
canvas.addOnRenderEvent {
    sceneManager.processPendingUploads()
    camera.updateInertia()
    if (Config.render.autoRotate) {
        camera.rotateAroundTargetY(Config.render.autoRotateSpeed)
    }
    sceneManager.renderer.render(/* ... */)
}
```

在键盘事件处理中添加空格键：

```kotlin
canvas.setOnKeyPressed { e ->
    when (e.code) {
        // ... 现有快捷键 ...
        KeyCode.SPACE -> {
            Config.render.autoRotate = !Config.render.autoRotate
        }
        else -> {}
    }
}
```

- [ ] **Step 5: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 6: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: add space key toggle for auto-rotation around Y axis"
```

---

### Task 9: 拾取系统 — 射线生成 + 三角形求交

**Files:** Create `RayPicker.kt`, modify `ArcballCamera.kt`

- [ ] **Step 1: ArcballCamera 添加 screenToWorldRay 方法**

在 `ArcballCamera.kt` 中添加：

```kotlin
import org.joml.Vector3f
import org.joml.Vector4f
import org.joml.Matrix4f

/** 屏幕坐标 → 世界空间射线 */
fun screenToWorldRay(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int): Pair<Vector3f, Vector3f> {
    val ndcX = (2.0f * screenX) / viewportW - 1.0f
    val ndcY = 1.0f - (2.0f * screenY) / viewportH

    val invProj = Matrix4f(getProjectionMatrix()).invert()
    val invView = Matrix4f(getViewMatrix()).invert()

    val nearPoint = Vector4f(ndcX, ndcY, -1f, 1f).mul(invProj)
    nearPoint.div(nearPoint.w)
    val farPoint = Vector4f(ndcX, ndcY, 1f, 1f).mul(invProj)
    farPoint.div(farPoint.w)

    nearPoint.mul(invView)
    farPoint.mul(invView)

    val origin = Vector3f(nearPoint.x, nearPoint.y, nearPoint.z)
    val direction = Vector3f(
        farPoint.x - nearPoint.x,
        farPoint.y - nearPoint.y,
        farPoint.z - nearPoint.z
    ).normalize()

    return origin to direction
}
```

需要添加 import：
```kotlin
import org.joml.Vector4f
```

- [ ] **Step 2: 创建 RayPicker.kt**

创建 `src/main/kotlin/com/bingbaihanji/fxgl3d/util/RayPicker.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.util

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex
import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.min

object RayPicker {

    data class HitResult(
        val sceneObject: SceneObject,
        val meshIndex: Int,
        val distance: Float,
        val point: Vector3f,
    )

    /** 射线与所有 SceneObject 求交，返回最近命中 */
    fun pick(
        rayOrigin: Vector3f,
        rayDir: Vector3f,
        objects: List<SceneObject>,
    ): HitResult? {
        var best: HitResult? = null

        for (obj in objects) {
            if (!obj.visible) continue

            // 粗筛：AABB
            val (bbMin, bbMax) = obj.model.boundingBox
            val transformed = obj.transform.getMatrix()
            val worldMin = Vector3f(bbMin).mulPosition(transformed)
            val worldMax = Vector3f(bbMax).mulPosition(transformed)

            // 需要重新计算变换后 AABB 的实际 min/max
            val corners = arrayOf(
                Vector3f(bbMin.x, bbMin.y, bbMin.z),
                Vector3f(bbMin.x, bbMin.y, bbMax.z),
                Vector3f(bbMin.x, bbMax.y, bbMin.z),
                Vector3f(bbMin.x, bbMax.y, bbMax.z),
                Vector3f(bbMax.x, bbMin.y, bbMin.z),
                Vector3f(bbMax.x, bbMin.y, bbMax.z),
                Vector3f(bbMax.x, bbMax.y, bbMin.z),
                Vector3f(bbMax.x, bbMax.y, bbMax.z),
            )
            val tMin = Vector3f(Float.MAX_VALUE)
            val tMax = Vector3f(-Float.MAX_VALUE)
            for (c in corners) {
                val wc = c.mulPosition(transformed, Vector3f())
                tMin.min(wc)
                tMax.max(wc)
            }

            if (!rayIntersectsAABB(rayOrigin, rayDir, tMin, tMax)) continue

            // 精筛：对每个 mesh 的三角形做 Möller–Trumbore
            for ((mi, mesh) in obj.model.meshes.withIndex()) {
                val verts = mesh.vertices
                val indices = mesh.indices
                if (indices.isEmpty()) continue

                for (ti in indices.indices step 3) {
                    val i0 = indices[ti]
                    val i1 = indices[ti + 1]
                    val i2 = indices[ti + 2]
                    val v0 = transformVertex(verts[i0], transformed)
                    val v1 = transformVertex(verts[i1], transformed)
                    val v2 = transformVertex(verts[i2], transformed)

                    val dist = rayTriangleIntersect(rayOrigin, rayDir, v0, v1, v2)
                    if (dist != null && dist > 0.001f) {
                        if (best == null || dist < best.distance) {
                            best = HitResult(obj, mi, dist, Vector3f(rayOrigin).add(rayDir.mul(dist, Vector3f())))
                        }
                    }
                }
            }
        }
        return best
    }

    private fun transformVertex(v: Vertex, mat: org.joml.Matrix4f): Vector3f =
        v.position.mulPosition(mat, Vector3f())

    /** Möller–Trumbore 算法，返回交点距离或 null */
    fun rayTriangleIntersect(
        orig: Vector3f, dir: Vector3f,
        v0: Vector3f, v1: Vector3f, v2: Vector3f,
    ): Float? {
        val eps = 1e-6f
        val edge1 = Vector3f(v1).sub(v0)
        val edge2 = Vector3f(v2).sub(v0)
        val h = Vector3f(dir).cross(edge2)
        val a = edge1.dot(h)
        if (a > -eps && a < eps) return null

        val f = 1f / a
        val s = Vector3f(orig).sub(v0)
        val u = f * s.dot(h)
        if (u < 0f || u > 1f) return null

        val q = Vector3f(s).cross(edge1)
        val v = f * dir.dot(q)
        if (v < 0f || u + v > 1f) return null

        val t = f * edge2.dot(q)
        return if (t > eps) t else null
    }

    /** 简单 AABB 射线求交 (slab 方法) */
    fun rayIntersectsAABB(
        origin: Vector3f, dir: Vector3f,
        bbMin: Vector3f, bbMax: Vector3f,
    ): Boolean {
        var tMin = Float.NEGATIVE_INFINITY
        var tMax = Float.POSITIVE_INFINITY

        for (i in 0..2) {
            val o = origin.get(i)
            val d = dir.get(i)
            val bMin = bbMin.get(i)
            val bMax = bbMax.get(i)
            if (kotlin.math.abs(d) < 1e-6f) {
                if (o < bMin || o > bMax) return false
            } else {
                var t1 = (bMin - o) / d
                var t2 = (bMax - o) / d
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tMin = max(tMin, t1)
                tMax = min(tMax, t2)
                if (tMin > tMax) return false
            }
        }
        return tMax >= 0f
    }
}
```

需要使用 Vector3f 的 component getter。`MathUtils.kt` 中已定义 `component1()/component2()/component3()` 操作符，但 `get(i)` 方法需要加：

在 `MathUtils.kt` 末尾添加：

```kotlin
operator fun Vector3f.get(index: Int): Float = when (index) {
    0 -> x; 1 -> y; 2 -> z
    else -> throw IndexOutOfBoundsException()
}

operator fun Vector3f.set(index: Int, value: Float) {
    when (index) { 0 -> x = value; 1 -> y = value; 2 -> z = value }
}
```

- [ ] **Step 3: SceneManager 添加 pick 方法**

在 `SceneManager.kt` 中添加：

```kotlin
import com.bingbaihanji.fxgl3d.util.RayPicker

fun pick(screenX: Float, screenY: Float, viewportW: Int, viewportH: Int): SceneObject? {
    val (origin, dir) = camera.screenToWorldRay(screenX, screenY, viewportW, viewportH)
    return RayPicker.pick(origin, dir, sceneGraph.allObjects)?.sceneObject
}
```

- [ ] **Step 4: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/RayPicker.kt src/main/kotlin/com/bingbaihanji/fxgl3d/util/MathUtils.kt src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt
git commit -m "feat: add ray-picking system with AABB pre-filter and Möller-Trumbore triangle intersection"
```

---

### Task 10: 选中轮廓高亮

**Files:** Create `OutlinePass.kt`, modify `Renderer.kt`, create outline shader

- [ ] **Step 1: 创建轮廓着色器**

创建 `src/main/resources/shaders/outline.vert`：

```glsl
#version 330 core
layout (location = 0) in vec3 aPosition;
layout (location = 1) in vec3 aNormal;

uniform mat4 model;
uniform mat4 view;
uniform mat4 projection;

void main() {
    vec4 worldPos = model * vec4(aPosition + aNormal * 0.02, 1.0);
    gl_Position = projection * view * worldPos;
}
```

创建 `src/main/resources/shaders/outline.frag`：

```glsl
#version 330 core
out vec4 FragColor;
uniform vec3 outlineColor = vec3(1.0, 0.8, 0.0);
void main() {
    FragColor = vec4(outlineColor, 1.0);
}
```

- [ ] **Step 2: 创建 OutlinePass.kt**

创建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/OutlinePass.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.renderer.pass

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.lwjgl.opengl.GL30.*

class OutlinePass {
    private val shader by lazy { ShaderManager.get("outline") }

    fun render(
        selectedObject: SceneObject?,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val obj = selectedObject ?: return
        if (!obj.visible) return

        glEnable(GL_STENCIL_TEST)
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE)
        glStencilFunc(GL_ALWAYS, 1, 0xFF)
        glStencilMask(0xFF)
        glDepthMask(true)

        // 不在这里渲染模型本身（GeometryPass 已做），只写 stencil
        // 这里只画轮廓

        // 第二遍：放大模型，在 stencil ≠ 1 处画轮廓色
        glStencilFunc(GL_NOTEQUAL, 1, 0xFF)
        glStencilMask(0x00)
        glDisable(GL_DEPTH_TEST)

        shader.use()
        val modelMat = obj.transform.getMatrix()
        shader.setMat4("model", modelMat.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        for ((gpuBuf, _) in obj.entries) {
            gpuBuf.draw()
        }

        glEnable(GL_DEPTH_TEST)
        glDisable(GL_STENCIL_TEST)
    }
}
```

- [ ] **Step 3: 集成到 Renderer 和 SceneManager**

修改 `Renderer.kt`：

```kotlin
// 新增 field
private val outlinePass = OutlinePass()

// 在 render() 中，GeometryPass 之后、WireframePass 之前：
// 第一遍：渲染选中对象并写入 stencil（这里复用 geometryPass 对选中对象的渲染结果）
// 而 outline pass 在几何之后绘制轮廓

fun render(/* ... */, selectedObject: SceneObject?) {
    // ... clear + existing passes ...

    // Outline (after geometry, before wireframe)
    if (selectedObject != null) {
        outlinePass.render(selectedObject, viewMatrix, projMatrix)
    }

    // ... remaining passes ...
}
```

修改 `ViewportPanel.kt` 的 `addOnRenderEvent`，传递 selectedObject：

```kotlin
canvas.addOnRenderEvent {
    sceneManager.processPendingUploads()
    camera.updateInertia()
    if (Config.render.autoRotate) {
        camera.rotateAroundTargetY(Config.render.autoRotateSpeed)
    }
    sceneManager.renderer.render(
        camera.getViewMatrix(),
        camera.getProjectionMatrix(),
        camera.getPosition(),
        camera.getRotationViewMatrix(),
        canvas.width.toInt(),
        canvas.height.toInt(),
        sceneManager.selectedObject,  // 新增
    )
}
```

同时需要在 `SceneManager` 中将 `selectedObject` 暴露为 internal/public：

```kotlin
internal var selectedObject: SceneObject? = null
    private set
```

- [ ] **Step 4: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 5: 提交**

```bash
git add src/main/resources/shaders/outline.vert src/main/resources/shaders/outline.frag src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/OutlinePass.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: add stencil-based outline highlight for selected model"
```

---

### Task 11: Ctrl+左键拾取交互绑定

**Files:** Modify `ViewportPanel.kt`

- [ ] **Step 1: 绑定 Ctrl+左键拾取**

修改 `ViewportPanel.kt` 的 `setOnMousePressed`：

```kotlin
canvas.setOnMousePressed { e ->
    val ctrlHeld = e.isControlDown
    val primary = e.button == MouseButton.PRIMARY

    if (ctrlHeld && primary) {
        // Ctrl+Click: 拾取
        val picked = sceneManager.pick(e.x.toFloat(), e.y.toFloat(), canvas.width.toInt(), canvas.height.toInt())
        sceneManager.selectObject(picked)
        return@setOnMousePressed
    }

    // ... 原有鼠标逻辑 ...
    val middle = e.button == MouseButton.MIDDLE
    val shiftPrimary = e.button == MouseButton.PRIMARY && e.isShiftDown
    camera.mousePressed(e.x, e.y, primary && !e.isShiftDown, middle || shiftPrimary)
}
```

- [ ] **Step 2: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 3: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: bind Ctrl+click to ray-picking model selection"
```

---

### Task 12: 3D 平移 Gizmo

**Files:** Create `TranslationGizmo.kt`, modify `Renderer.kt`, `ViewportPanel.kt`, `SceneManager.kt`

- [ ] **Step 1: 创建 TranslationGizmo.kt**

创建 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/TranslationGizmo.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.toFloatArray
import org.joml.Matrix4f
import org.joml.Vector3f
import org.lwjgl.opengl.GL30.*

class TranslationGizmo : Disposable {
    private val shader by lazy { ShaderManager.get("overlay_simple") }
    private var vao = 0
    private var indexCount = 0

    // 屏幕空间轴方向缓存，用于点击检测
    var axisXDirs = Pair(Vector3f(), Vector3f())  // (world origin, world direction)
    var axisYDirs = Pair(Vector3f(), Vector3f())
    var axisZDirs = Pair(Vector3f(), Vector3f())

    fun init() {
        // 三条轴线 + 末端小方块的线条
        val length = 1.5f
        val verts = floatArrayOf(
            // X axis — red bar
            0f, 0f, 0f, 1f, 0f, 0f,
            length, 0f, 0f, 1f, 0f, 0f,
            // Y axis — green bar
            0f, 0f, 0f, 0f, 1f, 0f,
            0f, length, 0f, 0f, 1f, 0f,
            // Z axis — blue bar
            0f, 0f, 0f, 0f, 0f, 1f,
            0f, 0f, length, 0f, 0f, 1f,
        )
        indexCount = 6

        vao = glGenVertexArrays()
        val vbo = glGenBuffers()
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, 0)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 6 * Float.SIZE_BYTES, (3 * Float.SIZE_BYTES).toLong())
        glEnableVertexAttribArray(1)
        glBindVertexArray(0)
    }

    fun render(obj: SceneObject, viewMatrix: Matrix4f, projMatrix: Matrix4f) {
        shader.use()
        val modelMatrix = Matrix4f()
            .translate(obj.transform.position)
            .translate(obj.model.boundingBox.first.add(obj.model.boundingBox.second, Vector3f()).mul(0.5f))
        shader.setMat4("model", modelMatrix.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glLineWidth(3f)
        glBindVertexArray(vao)
        glDrawArrays(GL_LINES, 0, indexCount)
        glLineWidth(1f)
        glBindVertexArray(0)

        // 缓存轴投影方向用于点击检测
        val origin = Vector3f(0f, 0f, 0f).mulPosition(modelMatrix)
        val xEnd = Vector3f(1.5f, 0f, 0f).mulPosition(modelMatrix)
        val yEnd = Vector3f(0f, 1.5f, 0f).mulPosition(modelMatrix)
        val zEnd = Vector3f(0f, 0f, 1.5f).mulPosition(modelMatrix)
        axisXDirs = origin to Vector3f(xEnd).sub(origin).normalize()
        axisYDirs = origin to Vector3f(yEnd).sub(origin).normalize()
        axisZDirs = origin to Vector3f(zEnd).sub(origin).normalize()
    }

    override fun dispose() {
        if (vao != 0) glDeleteVertexArrays(vao)
    }
}
```

- [ ] **Step 2: 集成到 Renderer 和 拖拽交互**

修改 `Renderer.kt`，添加 gizmo field 并在 render 中渲染：

```kotlin
val translationGizmo = TranslationGizmo()

fun init() {
    // ... existing init ...
    translationGizmo.init()
}

// 在 render 末尾（OverlayPass 之后）：
if (selectedObject != null) {
    translationGizmo.render(selectedObject!!, viewMatrix, projMatrix)
}

fun dispose() {
    translationGizmo.dispose()
    // ...
}
```

- [ ] **Step 3: ViewportPanel Gizmo 拖拽**

在 `ViewportPanel.kt` 中，修改 `setOnMousePressed` 增加 Gizmo 优先检测：

```kotlin
canvas.setOnMousePressed { e ->
    val ctrlHeld = e.isControlDown
    val primary = e.button == MouseButton.PRIMARY

    // Gizmo 拖拽优先 (当有选中对象时)
    if (primary && !ctrlHeld) {
        val sel = sceneManager.selectedObject
        if (sel != null) {
            val (origin, dir) = camera.screenToWorldRay(e.x.toFloat(), e.y.toFloat(), canvas.width.toInt(), canvas.height.toInt())
            val gizmo = sceneManager.renderer.translationGizmo
            val hitAxis = hitTestGizmoAxis(origin, dir, gizmo)
            if (hitAxis != -1) {
                sceneManager.startGizmoDrag(hitAxis, sel)
                return@setOnMousePressed
            }
        }
    }

    // ... 原有逻辑: Ctrl+点击拾取, 普通旋转平移 ...
}

canvas.setOnMouseDragged { e ->
    if (sceneManager.gizmoDragging) {
        sceneManager.updateGizmoDrag(e.x.toFloat(), e.y.toFloat(), camera)
    } else {
        camera.mouseDragged(e.x, e.y)
    }
}

canvas.setOnMouseReleased {
    if (sceneManager.gizmoDragging) {
        sceneManager.endGizmoDrag()
    }
    camera.mouseReleased()
}

// helper: 射线 vs Gizmo 轴的近似 hit test (点到线的距离)
fun hitTestGizmoAxis(rayOrigin: Vector3f, rayDir: Vector3f, gizmo: TranslationGizmo): Int {
    val axes = listOf(gizmo.axisXDirs, gizmo.axisYDirs, gizmo.axisZDirs)
    for ((i, axis) in axes.withIndex()) {
        val (axisOrigin, axisDir) = axis
        // 计算射线到轴线段的最短距离
        val cross = Vector3f(rayDir).cross(axisDir)
        val crossLen = cross.length()
        if (crossLen < 1e-4f) continue // 平行
        val diff = Vector3f(rayOrigin).sub(axisOrigin)
        val det = diff.dot(cross)
        if (kotlin.math.abs(det / crossLen) < 0.15f) { // 距离阈值
            return i
        }
    }
    return -1
}
```

需要增加 import：
```kotlin
import com.bingbaihanji.fxgl3d.renderer.TranslationGizmo
```

- [ ] **Step 4: SceneManager Gizmo 拖拽状态**

在 `SceneManager.kt` 中添加：

```kotlin
var gizmoDragging = false
    private set
private var gizmoAxis = -1
private var dragStartPos = Vector3f()
private var dragObj: SceneObject? = null

fun startGizmoDrag(axis: Int, obj: SceneObject) {
    gizmoDragging = true
    gizmoAxis = axis
    dragStartPos = Vector3f(obj.transform.position)
    dragObj = obj
}

fun updateGizmoDrag(screenX: Float, screenY: Float, camera: ArcballCamera) {
    val obj = dragObj ?: return
    val (origin, dir) = camera.screenToWorldRay(screenX, screenY, 800, 600)
    // 简化：沿世界轴移动
    val axis = when (gizmoAxis) {
        0 -> Vector3f(1f, 0f, 0f)
        1 -> Vector3f(0f, 1f, 0f)
        else -> Vector3f(0f, 0f, 1f)
    }
    val t = 10f // 移动灵敏度
    val delta = dir.dot(axis) * t
    obj.transform.position.set(dragStartPos).add(axis.mul(delta, Vector3f()))
}

fun endGizmoDrag() {
    gizmoDragging = false
    gizmoAxis = -1
    dragObj = null
}
```

需要添加 import：
```kotlin
import com.bingbaihanji.fxgl3d.camera.ArcballCamera
```

- [ ] **Step 5: 验证编译**

```bash
mvn compile -q
```

- [ ] **Step 6: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/TranslationGizmo.kt src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneManager.kt
git commit -m "feat: add 3D translation gizmo with axis drag interaction"
```

---

### Task 13: 集成验证

**Files:** 无新文件 — 端到端验证

- [ ] **Step 1: 运行编译确保无错误**

```bash
mvn compile -q
```
Expected: BUILD SUCCESS

- [ ] **Step 2: 运行现有测试**

```bash
mvn test
```
Expected: 所有测试通过

- [ ] **Step 3: 手动验证清单**

以下功能需要在运行应用后手动验证：

| 功能 | 验证方法 |
|------|----------|
| OBJ 纹理不翻转 | 加载带纹理的 OBJ 文件 |
| 法线长度合适 | 开启法线显示，法线线段不遮挡模型 |
| 属性面板同步 | 加载任意模型，右侧立即显示信息 |
| 可见性复选框 | 加载多个模型，取消勾选隐藏模型 |
| 清空场景 | 点击清空按钮，确认后所有模型消失 |
| 导航 Gizmo | 旋转视角，右下角 XYZ 轴固定不动 |
| 惯性旋转 | 拖拽旋转后释放，模型带惯性继续转 |
| 空格自动旋转 | 按空格，模型自动旋转；再按停止 |
| Ctrl+点击拾取 | Ctrl+点击模型部件，选中高亮 |
| Gizmo 拖拽 | 选中模型，拖拽 Gizmo 轴线平移模型 |

- [ ] **Step 4: 提交**

```bash
git add -A
git commit -m "chore: integration verification complete, all features confirmed"
```
