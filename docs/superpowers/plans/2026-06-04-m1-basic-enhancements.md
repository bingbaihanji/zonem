# M1 基础增强 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在现有 3D 查看器上增加 Gamma 校正、MSAA 抗锯齿、透明排序、点云大小控制、拖放加载、截图导出和完整 Transform 面板。

**Architecture:** 遵循现有分层架构（UI → Scene → Renderer → Model → Loader）。渲染改动集中在着色器和 Renderer/GeometryPass，工具改动在 UI 层和新增工具类。所有 GPU 资源遵循 Disposable 接口。

**Tech Stack:** Kotlin 2.3.0, JavaFX 21, LWJGL 3.3.6, OpenGL 3.3 Core, JOML 1.10.5, Maven

**源文件根目录:** `src/main/kotlin/com/bingbaihanji/fxgl3d/`
**着色器目录:** `src/main/resources/shaders/`

---

## 文件结构

| 文件 | 操作 | 职责 |
|---|---|---|
| `resources/shaders/phong_multi_light.frag` | 修改 | 添加 Gamma 校正输出 |
| `graphics/Texture.kt` | 修改 | sRGB 纹理加载支持 |
| `ui/viewport/ViewportPanel.kt` | 修改 | MSAA 参数、截图快捷键、拖放 |
| `scene/SceneObject.kt` | 修改 | 添加 isTransparent 标记 |
| `renderer/Renderer.kt` | 修改 | 透明物体排序渲染 |
| `util/Config.kt` | 修改 | 添加 pointSize 配置 |
| `renderer/pass/GeometryPass.kt` | 修改 | 点云 glPointSize 调用 |
| `ui/menu/MainMenuBar.kt` | 修改 | 点云大小菜单、截图菜单 |
| `ui/MainWindow.kt` | 修改 | 拖放加载注册 |
| `util/Screenshot.kt` | 新建 | glReadPixels + stb 写 PNG |
| `ui/panels/TransformPanel.kt` | 新建 | 位置/旋转/缩放三合一面板 |
| `ui/panels/MovePanel.kt` | 删除 | 被 TransformPanel 替代 |
| `model/Transform.kt` | 修改 | 添加欧拉角转换方法 |

---

### Task 1: Gamma 校正 — 片元着色器

**Files:**
- Modify: `src/main/resources/shaders/phong_multi_light.frag`

- [ ] **Step 1: 在片元着色器末尾添加 Gamma 校正**

将文件替换为：

```glsl
#version 330 core
in vec3 Normal;
in vec2 TexCoord;
in vec4 VertColor;

out vec4 FragColor;

uniform sampler2D diffuseTexture;
uniform int useTexture;
uniform vec3 baseColor;
uniform float ambientStrength;
uniform float emissiveIntensity;

void main() {
    // Get base color from texture or uniform
    vec3 color;
    float alpha;
    if (useTexture == 1) {
        vec4 texColor = texture(diffuseTexture, TexCoord);
        color = texColor.rgb;
        alpha = texColor.a;
    } else {
        color = baseColor;
        alpha = 1.0;
    }

    // Ambient lighting
    vec3 ambient = ambientStrength * color;

    // Emissive: texture color itself glows (multiplied by intensity)
    vec3 emissive = color * emissiveIntensity;

    // Final: ambient + emissive
    vec3 result = ambient + emissive;

    // Gamma correction: linear → sRGB
    result = pow(result, vec3(1.0 / 2.2));

    FragColor = vec4(result, alpha);
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 3: 提交**

```bash
git add src/main/resources/shaders/phong_multi_light.frag
git commit -m "feat: add gamma correction to phong fragment shader"
```

---

### Task 2: Gamma 校正 — sRGB 纹理加载

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt`

- [ ] **Step 1: 修改 createTexture 使用 sRGB 内部格式**

将 `createTexture` 方法中的 `glTexImage2D` 内部格式从 `GL_RGBA` 改为 `GL_SRGB8_ALPHA8`：

```kotlin
private fun createTexture(imageData: ByteBuffer, width: Int, height: Int): Texture {
    val textureId = glGenTextures()
    glBindTexture(GL_TEXTURE_2D, textureId)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB8_ALPHA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, imageData)
    glGenerateMipmap(GL_TEXTURE_2D)
    glBindTexture(GL_TEXTURE_2D, 0)
    return Texture(textureId, width, height)
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 3: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt
git commit -m "feat: use sRGB internal format for texture loading"
```

---

### Task 3: MSAA 4x 多重采样

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`

- [ ] **Step 1: 将 GLCanvas msaa 参数从 -1 改为 4**

在 `ViewportPanel.kt` 的 `init` 块中，将 GLCanvas 构造的第 4 个参数（msaa）从 `-1` 改为 `4`：

找到：
```kotlin
canvas = GLCanvas(
    LWJGLExecutor.LWJGL_MODULE,
    false,              // flipY
    -1,                 // msaa
```

改为：
```kotlin
canvas = GLCanvas(
    LWJGLExecutor.LWJGL_MODULE,
    false,              // flipY
    4,                  // msaa (4x multisampling)
```

- [ ] **Step 2: 编译并运行验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

运行应用后检查画面边缘锯齿是否减少。

- [ ] **Step 3: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git commit -m "feat: enable 4x MSAA multisampling"
```

---

### Task 4: 透明物体排序

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 给 SceneObject 添加 isTransparent 属性**

在 `SceneObject.kt` 中，在 `var visible = true` 下方添加：

```kotlin
var isTransparent: Boolean = false
```

- [ ] **Step 2: 修改 Renderer.render() 实现透明排序**

将 `Renderer.kt` 中 `render()` 方法的渲染逻辑修改为：

```kotlin
fun render(
    viewMatrix: Matrix4f, projMatrix: Matrix4f, cameraPos: Vector3f, cameraTarget: Vector3f,
    rotationViewMatrix: Matrix4f, viewportW: Int, viewportH: Int,
    selectedObject: SceneObject?
) {
    val bg = Config.render.backgroundColor
    glClearColor(bg.red.toFloat(), bg.green.toFloat(), bg.blue.toFloat(), bg.opacity.toFloat())
    glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)

    if (Config.render.cullFace) {
        glEnable(GL_CULL_FACE)
    } else {
        glDisable(GL_CULL_FACE)
    }

    val objects = sceneGraph.getVisibleObjects()

    // Split into opaque and transparent groups
    val opaque = objects.filter { !it.isTransparent }
    val transparent = objects.filter { it.isTransparent }
        .sortedByDescending { obj ->
            val center = obj.model.boundingBox.let { (min, max) ->
                Vector3f((min.x + max.x) / 2f, (min.y + max.y) / 2f, (min.z + max.z) / 2f)
            }
            obj.transform.getMatrix().transformPosition(center).distanceSquared(cameraPos)
        }

    try {
        // Render opaque objects (depth write enabled)
        glDepthMask(true)
        geometryPass.render(opaque, viewMatrix, projMatrix)

        // Render transparent objects (depth write disabled)
        glDepthMask(false)
        geometryPass.render(transparent, viewMatrix, projMatrix)
        glDepthMask(true)
    } catch (e: Exception) {
        System.err.println("Geometry: ${e.message}")
    }

    // ... 其余渲染通道保持不变 ...
    // outlinePass, wireframePass, normalPass, overlayPass, navGizmo, translationGizmo
```

将原文件第 55-60 行的 geometryPass.render 调用替换为上述代码块。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git commit -m "feat: add transparent object sorting with depth write control"
```

---

### Task 5: 点云大小控制

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt`

- [ ] **Step 1: 在 RenderConfig 添加 pointSize 字段**

在 `Config.kt` 的 `RenderConfig` 数据类中添加：

```kotlin
data class RenderConfig(
    // ... existing fields ...
    var pointSize: Float = 1.0f,
)
```

在 `autoRotateSpeed: Float = 0.005f,` 之后添加 `var pointSize: Float = 1.0f,`。

- [ ] **Step 2: 在 GeometryPass 中使用 glPointSize**

修改 `GeometryPass.kt` 的 `render()` 方法，在 `gpuBuf.draw()` 之前根据 renderMode 设置点大小：

```kotlin
for ((gpuBuf, texture) in obj.entries) {
    if (cfg.showTexture && texture != null) {
        shader.setInt("useTexture", 1)
        texture.bind(0)
        shader.setInt("diffuseTexture", 0)
    } else {
        shader.setInt("useTexture", 0)
    }
    if (gpuBuf.renderMode == GL_POINTS) {
        glPointSize(cfg.pointSize)
    }
    gpuBuf.draw()
}
```

需要导入 `org.lwjgl.opengl.GL30.GL_POINTS`（当前文件已有 `org.lwjgl.opengl.GL30.*` 导入）。

- [ ] **Step 3: 在菜单栏添加点云大小滑块**

在 `MainMenuBar.kt` 的 `createRenderMenu()` 方法中，在 `render.items.addAll(...)` 之前添加一个菜单项：

```kotlin
val pointSizeItem = MenuItem("点云大小...").apply {
    setOnAction {
        val slider = Slider(0.5, 10.0, Config.render.pointSize.toDouble())
        slider.isShowTickLabels = true; slider.isShowTickMarks = true
        slider.valueProperty().addListener { _, _, v -> Config.render.pointSize = v.toFloat() }
        val dialog = Dialog<Unit>()
        dialog.dialogPane.content = slider
        dialog.dialogPane.buttonTypes.add(ButtonType.OK)
        dialog.showAndWait()
    }
}
```

然后将 `pointSizeItem` 添加到 render.items 中：

```kotlin
render.items.addAll(wireframeItem, normalsItem, axesItem, bboxItem, gridItem, cullItem, pointSizeItem)
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 5: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Config.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/GeometryPass.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt
git commit -m "feat: add point cloud size control"
```

---

### Task 6: 拖放加载

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt`

- [ ] **Step 1: 在 MainWindow.build() 中注册拖放事件处理**

在 `MainWindow.kt` 的 `build()` 方法中，在 `return root` 之前添加拖放处理：

```kotlin
// Drag-and-drop file loading
root.setOnDragOver { event ->
    if (event.dragboard.hasFiles()) {
        val hasSupported = event.dragboard.files.any { file ->
            val ext = file.name.substringAfterLast('.', "").lowercase()
            loaderRegistry.supportedExtensions.any { it == ".$ext" }
        }
        if (hasSupported) event.acceptTransferModes(TransferMode.COPY)
    }
    event.consume()
}

root.setOnDragDropped { event ->
    val files = event.dragboard.files
    var success = false
    for (file in files) {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        if (loaderRegistry.supportedExtensions.any { it == ".$ext" }) {
            sceneManager.loadModel(file.absolutePath)
            success = true
        }
    }
    event.isDropCompleted = success
    event.consume()
}
```

需要在文件顶部添加导入：
```kotlin
import javafx.scene.input.TransferMode
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 3: 运行验证拖放功能**

启动应用，从文件管理器拖一个 .obj/.glb 等模型文件到窗口中央区域，确认模型加载成功。

- [ ] **Step 4: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt
git commit -m "feat: add drag-and-drop model loading"
```

---

### Task 7: 截图导出

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Screenshot.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt`

- [ ] **Step 1: 创建 Screenshot 工具类**

新建文件 `src/main/kotlin/com/bingbaihanji/fxgl3d/util/Screenshot.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.util

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.lwjgl.stb.STBImageWrite.*
import java.nio.file.Files
import java.nio.file.Paths

object Screenshot {
    fun capture(width: Int, height: Int, outputPath: String) {
        val pixels = BufferUtils.createByteBuffer(width * height * 4)
        glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels)

        // Flip vertically (OpenGL origin is bottom-left)
        val flipped = BufferUtils.createByteBuffer(width * height * 4)
        val rowSize = width * 4
        val row = ByteArray(rowSize)
        for (y in height - 1 downTo 0) {
            pixels.position(y * rowSize)
            pixels.get(row, 0, rowSize)
            flipped.put(row)
        }
        flipped.flip()

        val path = Paths.get(outputPath)
        Files.createDirectories(path.parent)
        stbi_write_png(outputPath, width, height, 4, flipped, width * 4)
    }
}
```

- [ ] **Step 2: 在 ViewportPanel 添加 F2 快捷键**

在 `ViewportPanel.kt` 的 `canvas.setOnKeyPressed` 处理中，在 `KeyCode.ESCAPE` 分支之前添加：

```kotlin
KeyCode.F2 -> {
    val chooser = javafx.stage.FileChooser().apply {
        title = "导出截图"
        extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("PNG 图片", "*.png"))
        initialFileName = "screenshot.png"
    }
    val scene = canvas.scene ?: return@setOnKeyPressed
    val stage = scene.window as? javafx.stage.Stage ?: return@setOnKeyPressed
    val file = chooser.showSaveDialog(stage) ?: return@setOnKeyPressed
    Screenshot.capture(
        canvas.width.toInt(),
        canvas.height.toInt(),
        file.absolutePath
    )
}
```

- [ ] **Step 3: 在菜单栏添加截图项**

在 `MainMenuBar.kt` 的 `createFileMenu()` 方法中，在 openItem 后面添加：

```kotlin
val screenshotItem = MenuItem("导出截图...").apply {
    setOnAction {
        val chooser = javafx.stage.FileChooser().apply {
            title = "导出截图"
            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("PNG 图片", "*.png"))
            initialFileName = "screenshot.png"
        }
        val file = chooser.showSaveDialog(stage) ?: return@setOnAction
        Screenshot.capture(
            sceneManager.renderer.hashCode(), // placeholder — see note below
            0, 0, file.absolutePath
        )
    }
}
```

**注意：** 截图需要当前视口的宽高，这些信息在 `ViewportPanel` 中才有。菜单栏中无法直接获取 GLCanvas 尺寸。因此菜单项应通过 EventBus 触发截图事件。

改为：菜单项发布 `ScreenshotRequestEvent`，ViewportPanel 订阅并执行截图。

在 `MainMenuBar.kt` 中：

```kotlin
import com.bingbaihanji.fxgl3d.util.ScreenshotRequestEvent

// 在 createFileMenu() 中：
val screenshotItem = MenuItem("导出截图...").apply {
    setOnAction {
        val chooser = javafx.stage.FileChooser().apply {
            title = "导出截图"
            extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("PNG 图片", "*.png"))
            initialFileName = "screenshot.png"
        }
        val file = chooser.showSaveDialog(stage) ?: return@setOnAction
        EventBus.publish(ScreenshotRequestEvent(file.absolutePath))
    }
}
```

在 `ViewportPanel.kt` 的 init 块末尾订阅：

```kotlin
EventBus.subscribe<ScreenshotRequestEvent> { event ->
    Screenshot.capture(
        canvas.width.toInt(),
        canvas.height.toInt(),
        event.path
    )
}
```

在 `util/Screenshot.kt` 同级新建事件类（或者直接放在 Screenshot.kt 文件中）：

```kotlin
data class ScreenshotRequestEvent(val path: String)
```

同时更新 F2 快捷键处理为：
```kotlin
KeyCode.F2 -> {
    val chooser = javafx.stage.FileChooser().apply {
        title = "导出截图"
        extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("PNG 图片", "*.png"))
        initialFileName = "screenshot.png"
    }
    val scene = canvas.scene ?: return@setOnKeyPressed
    val stage = scene.window as? javafx.stage.Stage ?: return@setOnKeyPressed
    val file = chooser.showSaveDialog(stage) ?: return@setOnKeyPressed
    Screenshot.capture(
        canvas.width.toInt(),
        canvas.height.toInt(),
        file.absolutePath
    )
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 5: 运行验证截图功能**

启动应用，加载一个模型，按 F2 或菜单 → 导出截图，保存 PNG 文件，打开验证。

- [ ] **Step 6: 提交**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/util/Screenshot.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/ViewportPanel.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt
git commit -m "feat: add screenshot export (F2 / menu)"
```

---

### Task 8: Transform 面板增强（位置/旋转/缩放）

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/TransformPanel.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/model/Transform.kt`
- Delete: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/MovePanel.kt`

- [ ] **Step 1: 给 Transform 添加欧拉角转换方法**

在 `Transform.kt` 的 `Transform` 类中添加欧拉角（度数）与四元数的转换：

```kotlin
class Transform {
    val position: Vector3f = Vector3f(0f, 0f, 0f)
    val rotation: Quaternionf = Quaternionf()
    val scale: Vector3f = Vector3f(1f, 1f, 1f)

    fun getMatrix(dest: Matrix4f = Matrix4f()): Matrix4f =
        dest.translationRotateScale(position, rotation, scale)

    fun reset() {
        position.set(0f, 0f, 0f)
        rotation.identity()
        scale.set(1f, 1f, 1f)
    }

    /** 获取欧拉角（度数，XYZ 顺序） */
    fun getEulerDegrees(): Vector3f {
        val euler = Vector3f()
        // JOML Quaternionf.getEulerAnglesXYZ returns radians
        rotation.getEulerAnglesXYZ(euler)
        euler.mul(180f / Math.PI.toFloat())
        return euler
    }

    /** 从欧拉角设置旋转（度数，XYZ 顺序） */
    fun setEulerDegrees(x: Float, y: Float, z: Float) {
        rotation.rotationXYZ(
            x * Math.PI.toFloat() / 180f,
            y * Math.PI.toFloat() / 180f,
            z * Math.PI.toFloat() / 180f
        )
    }
}
```

- [ ] **Step 2: 创建 TransformPanel 替换 MovePanel**

新建 `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/TransformPanel.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.ui.panels

import com.bingbaihanji.fxgl3d.scene.SceneManager
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.bingbaihanji.fxgl3d.scene.SelectionChangedEvent
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.geometry.Pos
import javafx.scene.control.*
import javafx.scene.layout.GridPane
import javafx.scene.layout.VBox
import org.joml.Vector3f

class TransformPanel(private val sceneManager: SceneManager) : VBox(6.0) {
    private var currentObj: SceneObject? = null
    private var step = 0.5f

    // Position fields
    private val pxField = createNumberField()
    private val pyField = createNumberField()
    private val pzField = createNumberField()

    // Rotation fields (degrees)
    private val rxField = createNumberField()
    private val ryField = createNumberField()
    private val rzField = createNumberField()

    // Scale fields
    private val sxField = createNumberField()
    private val syField = createNumberField()
    private val szField = createNumberField()

    private val title = Label("变换").apply { style = "-fx-font-weight: bold; -fx-font-size: 12px;" }

    init {
        prefWidth = 200.0
        style = "-fx-padding: 8; -fx-background-color: #e8e8e8; -fx-border-color: #ccc; -fx-border-width: 1 0 0 0;"

        val tabPane = TabPane().apply {
            tabClosingPolicy = TabPane.TabClosingPolicy.UNAVAILABLE
            tabs.addAll(
                createTab("位置", pxField, pyField, pzField) { x, y, z -> setPosition(x, y, z) },
                createTab("旋转", rxField, ryField, rzField) { x, y, z -> setRotation(x, y, z) },
                createTab("缩放", sxField, syField, szField) { x, y, z -> setScale(x, y, z) },
            )
        }

        val stepBox = HBox(4.0).apply {
            alignment = Pos.CENTER
            children.addAll(
                Label("步长:"),
                TextField("%.1f".format(step)).apply {
                    prefWidth = 50.0
                    textProperty().addListener { _, _, v -> step = v.toFloatOrNull() ?: 0.5f }
                }
            )
        }

        children.addAll(title, tabPane, stepBox)
        isVisible = false
        isManaged = false

        EventBus.subscribe<SelectionChangedEvent> { event ->
            currentObj = event.sceneObject
            val visible = currentObj != null
            isVisible = visible
            isManaged = visible
            if (currentObj != null) refreshFields()
        }
    }

    private fun createTab(
        label: String,
        xField: TextField, yField: TextField, zField: TextField,
        apply: (Float, Float, Float) -> Unit
    ): Tab {
        val grid = GridPane().apply {
            hgap = 4.0; vgap = 4.0; alignment = Pos.CENTER
            add(Label("X"), 0, 0); add(xField, 1, 0)
            add(Label("Y"), 0, 1); add(yField, 1, 1)
            add(Label("Z"), 0, 2); add(zField, 2, 2)
        }

        val applyBtn = Button("应用").apply {
            setOnAction {
                val x = xField.text.toFloatOrNull() ?: return@setOnAction
                val y = yField.text.toFloatOrNull() ?: return@setOnAction
                val z = zField.text.toFloatOrNull() ?: return@setOnAction
                apply(x, y, z)
            }
        }
        grid.add(applyBtn, 1, 3)

        return Tab(label, VBox(4.0).apply {
            alignment = Pos.CENTER; children.add(grid)
        })
    }

    private fun createNumberField(): TextField = TextField().apply {
        prefWidth = 70.0; style = "-fx-font-size: 11px;"
    }

    private fun setPosition(x: Float, y: Float, z: Float) {
        currentObj?.transform?.position?.set(x, y, z)
        refreshFields()
    }

    private fun setRotation(x: Float, y: Float, z: Float) {
        currentObj?.transform?.setEulerDegrees(x, y, z)
        refreshFields()
    }

    private fun setScale(x: Float, y: Float, z: Float) {
        currentObj?.transform?.scale?.set(x, y, z)
        refreshFields()
    }

    private fun refreshFields() {
        val t = currentObj?.transform ?: return
        pxField.text = "%.3f".format(t.position.x)
        pyField.text = "%.3f".format(t.position.y)
        pzField.text = "%.3f".format(t.position.z)

        val euler = t.getEulerDegrees()
        rxField.text = "%.2f".format(euler.x)
        ryField.text = "%.2f".format(euler.y)
        rzField.text = "%.2f".format(euler.z)

        sxField.text = "%.3f".format(t.scale.x)
        syField.text = "%.3f".format(t.scale.y)
        szField.text = "%.3f".format(t.scale.z)
    }
}
```

- [ ] **Step 3: 更新 MainWindow 引用 TransformPanel**

在 `MainWindow.kt` 中：
1. 将 `import com.bingbaihanji.fxgl3d.ui.panels.MovePanel` 改为 `import com.bingbaihanji.fxgl3d.ui.panels.TransformPanel`
2. 将 `MovePanel(sceneManager)` 改为 `TransformPanel(sceneManager)`

找到：
```kotlin
root.right = VBox(
    PropertyPanel(),
    MovePanel(sceneManager),
)
```

改为：
```kotlin
root.right = VBox(
    PropertyPanel(),
    TransformPanel(sceneManager),
)
```

- [ ] **Step 4: 删除旧 MovePanel**

```bash
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/MovePanel.kt
```

- [ ] **Step 5: 编译验证**

```bash
mvn compile
```

Expected: BUILD SUCCESS

- [ ] **Step 6: 运行验证**

启动应用，加载模型，选中后右侧应显示 TransformPanel，包含位置/旋转/缩放三个 Tab。修改值并点击"应用"按钮验证模型变换。

- [ ] **Step 7: 提交**

```bash
git rm src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/MovePanel.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/TransformPanel.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/model/Transform.kt
git commit -m "feat: replace MovePanel with full TransformPanel (position/rotation/scale)"
```

---

## 自检清单

- [x] M1.1 Gamma 校正 → Task 1 (shader) + Task 2 (sRGB texture)
- [x] M1.2 MSAA 4x → Task 3
- [x] M1.3 透明排序 → Task 4
- [x] M1.4 点云大小 → Task 5
- [x] M1.5 拖放加载 → Task 6
- [x] M1.6 截图导出 → Task 7
- [x] M1.7 Transform 面板 → Task 8
- [x] 无 TBD/TODO 占位符
- [x] 类型签名一致：Task 7 中 ScreenshotRequestEvent 定义与使用一致
- [x] 所有文件路径使用实际项目结构
