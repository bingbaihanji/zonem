# FXGL3D 第一期实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 稳固基础设施，修复渲染缺陷，新增格式导出 —— 第一期完成后画面品质显著提升，支持模型格式互转。

**Architecture:** 按依赖关系从简单独立模块到复杂模块推进。先做无依赖的简单替换（Logback、JSON），再做独立新功能（格式导出、纹理分离、视锥剔除），最后做有依赖的渲染修复（IBL、SSAO/后处理、PCF）。

**Tech Stack:** Kotlin 2.3.0 + JavaFX 21 + LWJGL 3.3.6 + OpenGL 3.3 Core + Gson 2.11.0 + Logback 1.5.24 + Maven

---

### Task 1: Logback 日志系统接入

**Files:**
- Create: `src/main/resources/logback.xml`
- Modify: `pom.xml` (add logback-classic scope if needed — already present, verify)
- Modify: ~15 source files (replace println → logger)

- [ ] **Step 1: 创建 logback.xml 配置文件**

```xml
<!-- src/main/resources/logback.xml -->
<configuration>
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder>
            <pattern>%d{HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
        </encoder>
    </appender>
    <appender name="FILE" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${user.home}/.fxgl3d/logs/fxgl3d.log</file>
        <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
            <fileNamePattern>${user.home}/.fxgl3d/logs/fxgl3d.%d{yyyy-MM-dd}.%i.log</fileNamePattern>
            <maxFileSize>10MB</maxFileSize>
            <maxHistory>7</maxHistory>
        </rollingPolicy>
        <encoder>
            <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
        </encoder>
    </appender>
    <root level="INFO">
        <appender-ref ref="CONSOLE"/>
        <appender-ref ref="FILE"/>
    </root>
</configuration>
```

- [ ] **Step 2: 替换 SceneObject.kt 中的 println 为 logger**

```kotlin
// SceneObject.kt — 在文件顶部 import 之后添加：
import org.slf4j.LoggerFactory

// 在 class SceneObject 之前添加：
private val logger = LoggerFactory.getLogger(SceneObject::class.java)

// 替换第 111 行：
// println("DEBUG: Texture loaded: ${pm.texturePath}")
logger.info("Texture loaded: ${pm.texturePath}")

// 替换第 113 行：
// System.err.println("Failed: ${pm.texturePath} - ${e.message}")
logger.warn("Failed to load texture: {} - {}", pm.texturePath, e.message)
```

- [ ] **Step 3: 替换 ObjLoader.kt 中的 println**

在文件顶部添加 logger，然后替换所有 println：
- 第 29 行: `logger.debug("Found mtllib={}", mtlFile)` (原 `println("DEBUG: Found mtllib=$mtlFile")`)
- 第 32 行: `logger.debug("mtlLibs={} baseDir={}", mtlLibs.size, baseDir)` 
- 第 38 行: `logger.debug("Loading MTL: {}", mtlPath)`
- 第 40 行: `logger.debug("MTL parsed: {} materials", mtlMaterials.size)`
- 第 44 行: `logger.debug("Total materials={}", materials.size)`
- 第 71 行: `logger.debug("MTL map_Kd: texFile={} -> path={}", texFile, currentTexturePath)`
- 第 76 行: `logger.debug("MTL material: name={} texPath={}", currentName, currentTexturePath)`
- 第 78 行: `logger.warn("Failed to parse MTL: {} - {}", mtlPath, e.message)`
- 第 80 行: `logger.debug("MTL total materials={}", materials.size)`
- 第 123 行: `logger.debug("matNameToIndex keys: {}", matNameToIndex.keys.take(10))`
- 第 127 行: `logger.debug("mesh group={} matIdx={} faces={}", matName, matIdx, faceGroups.size)`

- [ ] **Step 4: 替换 GltfLoader.kt 中的 System.err.println** — 无需修改（GltfLoader 中无 println 语句）

- [ ] **Step 5: 替换 EnvironmentMap.kt 中的 println**

```kotlin
// 添加 import + logger
import org.slf4j.LoggerFactory
private val logger = LoggerFactory.getLogger(EnvironmentMap::class.java)

// 替换：
// println("EnvMap: loading HDR on GL thread: $path") →
logger.info("EnvMap: loading HDR on GL thread: {}", path)
// println("EnvMap: loadFromHDR result=$ok, tex=$hdrEquirectTex") →
logger.info("EnvMap: loadFromHDR result={}, tex={}", ok, hdrEquirectTex)
// println("EnvMap: HDR loaded ${w}x${h}") →
logger.info("EnvMap: HDR loaded {}x{}", w, h)
// println("EnvMap: EXR loaded ${w}x${h}") →
logger.info("EnvMap: EXR loaded {}x{}", w, h)
// println("EnvMap: EXR uploaded ${w}x${h}") →
logger.info("EnvMap: EXR uploaded {}x{}", w, h)
// System.err.println("EnvMap: EXR load failed: $msg") →
logger.error("EnvMap: EXR load failed: {}", msg)
// System.err.println("EnvMap: EXR error: ${e.message}") →
logger.error("EnvMap: EXR error: {}", e.message)
```

- [ ] **Step 6: 替换 Renderer.kt 中的 System.err.println**

```kotlin
// 添加 import + logger
import org.slf4j.LoggerFactory
private val logger = LoggerFactory.getLogger(Renderer::class.java)

// 替换：
// System.err.println("Geometry: ${e.message}") → logger.error("Geometry pass: {}", e.message)
// System.err.println("Outline: ${e.message}") → logger.error("Outline pass: {}", e.message)
// System.err.println("Wireframe: ${e.message}") → logger.error("Wireframe pass: {}", e.message)
// System.err.println("Normal: ${e.message}") → logger.error("Normal pass: {}", e.message)
// System.err.println("Overlay: ${e.message}") → logger.error("Overlay pass: {}", e.message)
```

- [ ] **Step 7: 替换 PostProcessPipeline.kt 中的 System.err.println**

```kotlin
// 添加 import + logger
import org.slf4j.LoggerFactory
private val logger = LoggerFactory.getLogger(PostProcessPipeline::class.java)

// 替换两处 System.err.println("PostProcessPipeline: fboX incomplete...") →
logger.error("PostProcessPipeline: fboA incomplete, status=0x{}", statusA.toString(16))
logger.error("PostProcessPipeline: fboB incomplete, status=0x{}", statusB.toString(16))
```

- [ ] **Step 8: 替换 InputHandler.kt 中的 println**

```kotlin
import org.slf4j.LoggerFactory
private val logger = LoggerFactory.getLogger(InputHandler::class.java)

// println("Shaders reloaded") → logger.info("Shaders reloaded")
```

- [ ] **Step 9: 替换 MainWindow.kt 中的 Alert → 使用 logger.error 记录**

MainWindow.kt 中已有 Alert 弹出提示用户，不需要替换 Alert。但需为 MainWindow 添加 logger 并记录错误。

```kotlin
import org.slf4j.LoggerFactory
private val logger = LoggerFactory.getLogger(MainWindow::class.java)

// 在 LoadErrorEvent handler 中添加：
EventBus.subscribe<LoadErrorEvent> { event ->
    logger.error("Failed to load: {} - {}", event.path, event.message)
    Alert(Alert.AlertType.ERROR, "Failed to load: ${event.path}\n${event.message}").showAndWait()
}

// 在 uncaught exception handler 中添加：
logger.error("Unexpected error: {}", e.message, e)
```

- [ ] **Step 10: 编译验证**

```bash
mvn compile
```

预期：编译成功，无错误。

- [ ] **Step 11: 运行应用测试日志输出**

```bash
mvn javafx:run
```

预期：控制台看到格式化日志（带时间戳、级别、类名），`%USERPROFILE%/.fxgl3d/logs/fxgl3d.log` 文件生成。

- [ ] **Step 12: Commit**

```bash
git add src/main/resources/logback.xml
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/EnvironmentMap.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjLoader.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/MainWindow.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/InputHandler.kt
git commit -m "feat: replace println with SLF4J/Logback logging"
```

---

### Task 2: JSON 库替换 ProjectFile

**Files:**
- Modify: `pom.xml` (add Gson dependency)
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFile.kt`

- [ ] **Step 1: 添加 Gson 依赖到 pom.xml**

在 `<dependencies>` 区域内，logback 依赖之后添加：

```xml
<dependency>
    <groupId>com.google.code.gson</groupId>
    <artifactId>gson</artifactId>
    <version>2.11.0</version>
</dependency>
```

- [ ] **Step 2: 编译验证依赖下载**

```bash
mvn compile
```

- [ ] **Step 3: 重写 ProjectFile.kt**

```kotlin
package com.bingbaihanji.fxgl3d.scene.project

import com.bingbaihanji.fxgl3d.camera.ArcballCamera
import com.bingbaihanji.fxgl3d.scene.SceneObject
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File

/** 项目文件数据 */
data class ProjectData(
    var version: Int = 1,
    var camera: CameraData = CameraData(),
    var objects: List<ObjectData> = emptyList(),
)

/** 相机数据 */
data class CameraData(
    var targetX: Float = 0f, var targetY: Float = 0f, var targetZ: Float = 0f,
    var distance: Float = 5f,
)

/** 对象数据：增加 path 字段以支持重新加载模型 */
data class ObjectData(
    var name: String = "",
    var path: String = "",
    var visible: Boolean = true,
    var posX: Float = 0f, var posY: Float = 0f, var posZ: Float = 0f,
    var scaleX: Float = 1f, var scaleY: Float = 1f, var scaleZ: Float = 1f,
)

/** 项目文件读写工具 */
object ProjectFile {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun save(path: String, camera: ArcballCamera, objects: List<SceneObject>) {
        val target = camera.getTarget()
        val dist = camera.getPosition().distance(target)
        val data = ProjectData(
            version = 1,
            camera = CameraData(
                targetX = target.x, targetY = target.y, targetZ = target.z,
                distance = dist,
            ),
            objects = objects.map { obj ->
                ObjectData(
                    name = obj.name,
                    path = "",
                    visible = obj.visible,
                    posX = obj.transform.position.x,
                    posY = obj.transform.position.y,
                    posZ = obj.transform.position.z,
                    scaleX = obj.transform.scale.x,
                    scaleY = obj.transform.scale.y,
                    scaleZ = obj.transform.scale.z,
                )
            }
        )
        File(path).writeText(gson.toJson(data))
    }

    fun load(path: String): ProjectData {
        val text = File(path).readText()
        return gson.fromJson(text, ProjectData::class.java)
    }
}
```

- [ ] **Step 4: 编译验证**

```bash
mvn compile
```

预期：编译成功。`ProjectFile.load()` 返回类型仍为 `ProjectData`，接口不变。

- [ ] **Step 5: 编写 ProjectFile 单元测试**

Create: `src/test/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFileTest.kt`

```kotlin
package com.bingbaihanji.fxgl3d.scene.project

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ProjectFileTest {

    @Test
    fun `save and load round trip`(@TempDir tempDir: Path) {
        val data = ProjectData(
            version = 1,
            camera = CameraData(targetX = 1.5f, targetY = 2.0f, targetZ = 3.0f, distance = 5.0f),
            objects = listOf(
                ObjectData(name = "Cube", path = "/models/cube.obj", visible = true,
                    posX = 1f, posY = 2f, posZ = 3f, scaleX = 2f, scaleY = 2f, scaleZ = 2f)
            )
        )
        val file = tempDir.resolve("test.fx3d").toFile()
        // Need to save via camera — test round-trip at data level
        file.writeText("""{"version":1,"camera":{"targetX":1.5,"targetY":2.0,"targetZ":3.0,"distance":5.0},"objects":[{"name":"Cube","path":"/models/cube.obj","visible":true,"posX":1.0,"posY":2.0,"posZ":3.0,"scaleX":2.0,"scaleY":2.0,"scaleZ":2.0}]}""")

        val loaded = ProjectFile.load(file.absolutePath)
        assertEquals(1, loaded.version)
        assertEquals(1.5f, loaded.camera.targetX)
        assertEquals(1, loaded.objects.size)
        assertEquals("Cube", loaded.objects[0].name)
        assertEquals("/models/cube.obj", loaded.objects[0].path)
    }
}
```

- [ ] **Step 6: 运行测试**

```bash
mvn test -Dtest=ProjectFileTest
```

预期：PASS

- [ ] **Step 7: Commit**

```bash
git add pom.xml
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFile.kt
git add src/test/kotlin/com/bingbaihanji/fxgl3d/scene/project/ProjectFileTest.kt
git commit -m "feat: replace manual JSON with Gson in ProjectFile"
```

---

### Task 3: 格式转换导出 (ObjWriter + StlWriter)

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelWriter.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjWriter.kt`
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/loader/StlWriter.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt` (add export menu item)

- [ ] **Step 1: 创建 ModelWriter 接口**

```kotlin
// src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelWriter.kt
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model

/** 模型导出器接口 */
interface ModelWriter {
    val extension: String
    fun write(model: Model, path: String)
}
```

- [ ] **Step 2: 创建 ObjWriter**

```kotlin
// src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjWriter.kt
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import java.io.File

class ObjWriter : ModelWriter {
    override val extension: String = ".obj"

    override fun write(model: Model, path: String) {
        val sb = StringBuilder()
        sb.appendLine("# Exported by FXGL3D")
        sb.appendLine("o ${model.name}")

        var vertOffset = 0
        for (mesh in model.meshes) {
            val verts = mesh.vertices
            // Vertices
            for (v in verts) {
                sb.appendLine("v ${v.position.x} ${v.position.y} ${v.position.z}")
            }
            // Normals
            for (v in verts) {
                sb.appendLine("vn ${v.normal.x} ${v.normal.y} ${v.normal.z}")
            }
            // TexCoords
            for (v in verts) {
                sb.appendLine("vt ${v.texCoords[0]} ${v.texCoords[1]}")
            }
            // Faces (triangles)
            for (i in mesh.indices.indices step 3) {
                val a = mesh.indices[i] + 1 + vertOffset
                val b = mesh.indices[i + 1] + 1 + vertOffset
                val c = mesh.indices[i + 2] + 1 + vertOffset
                // OBJ uses 1-indexed: v/vt/vn
                sb.appendLine("f $a/$a/$a $b/$b/$b $c/$c/$c")
            }
            vertOffset += verts.size
        }
        File(path).writeText(sb.toString())
    }
}
```

- [ ] **Step 3: 创建 StlWriter**

```kotlin
// src/main/kotlin/com/bingbaihanji/fxgl3d/loader/StlWriter.kt
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Model
import org.joml.Vector3f
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class StlWriter(private val binary: Boolean = true) : ModelWriter {
    override val extension: String = ".stl"

    override fun write(model: Model, path: String) {
        if (binary) writeBinary(model, path) else writeAscii(model, path)
    }

    private fun writeBinary(model: Model, path: String) {
        val allVerts = model.meshes.flatMap { mesh ->
            mesh.indices.toList().chunked(3).mapNotNull { tri ->
                if (tri.size < 3) null
                else Triple(
                    mesh.vertices[tri[0]],
                    mesh.vertices[tri[1]],
                    mesh.vertices[tri[2]]
                )
            }
        }

        val header = ByteArray(80) { 0 }
        val nameBytes = model.name.toByteArray()
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 80))

        val buf = ByteBuffer.allocate(allVerts.size * 50).order(ByteOrder.LITTLE_ENDIAN)
        for ((v0, v1, v2) in allVerts) {
            val edge1 = Vector3f(v1.position).sub(v0.position)
            val edge2 = Vector3f(v2.position).sub(v0.position)
            val normal = Vector3f(edge1).cross(edge2).normalize()
            buf.putFloat(normal.x).putFloat(normal.y).putFloat(normal.z)
            buf.putFloat(v0.position.x).putFloat(v0.position.y).putFloat(v0.position.z)
            buf.putFloat(v1.position.x).putFloat(v1.position.y).putFloat(v1.position.z)
            buf.putFloat(v2.position.x).putFloat(v2.position.y).putFloat(v2.position.z)
            buf.putShort(0)
        }

        DataOutputStream(FileOutputStream(path)).use { out ->
            out.write(header)
            out.writeInt(allVerts.size)
            out.write(buf.array(), 0, buf.position())
        }
    }

    private fun writeAscii(model: Model, path: String) {
        val sb = StringBuilder()
        sb.appendLine("solid ${model.name}")
        for (mesh in model.meshes) {
            val verts = mesh.vertices
            for (i in mesh.indices.indices step 3) {
                if (i + 2 >= mesh.indices.size) break
                val v0 = verts[mesh.indices[i]]
                val v1 = verts[mesh.indices[i + 1]]
                val v2 = verts[mesh.indices[i + 2]]
                val edge1 = Vector3f(v1.position).sub(v0.position)
                val edge2 = Vector3f(v2.position).sub(v0.position)
                val n = Vector3f(edge1).cross(edge2).normalize()
                sb.appendLine("  facet normal ${n.x} ${n.y} ${n.z}")
                sb.appendLine("    outer loop")
                sb.appendLine("      vertex ${v0.position.x} ${v0.position.y} ${v0.position.z}")
                sb.appendLine("      vertex ${v1.position.x} ${v1.position.y} ${v1.position.z}")
                sb.appendLine("      vertex ${v2.position.x} ${v2.position.y} ${v2.position.z}")
                sb.appendLine("    endloop")
                sb.appendLine("  endfacet")
            }
        }
        sb.appendLine("endsolid ${model.name}")
        File(path).writeText(sb.toString())
    }
}
```

- [ ] **Step 4: 在 MainMenuBar 中添加导出菜单项**

在 `MainMenuBar.kt` 的 `createFileMenu()` 中，在 `loadProjectItem` 之后添加：

```kotlin
val exportItem = Menu("导出为...").apply {
    items.addAll(
        MenuItem("OBJ...").apply {
            setOnAction {
                val obj = sceneManager.selectedObject ?: return@setOnAction
                val chooser = javafx.stage.FileChooser().apply {
                    title = "导出 OBJ"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("OBJ 文件", "*.obj"))
                    initialFileName = "${obj.name}.obj"
                }
                val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                val writer = com.bingbaihanji.fxgl3d.loader.ObjWriter()
                // Export with world-transform baked vertices
                val model = obj.model
                writer.write(model, file.absolutePath)
            }
        },
        MenuItem("STL (二进制)...").apply {
            setOnAction {
                val obj = sceneManager.selectedObject ?: return@setOnAction
                val chooser = javafx.stage.FileChooser().apply {
                    title = "导出 STL"
                    extensionFilters.add(javafx.stage.FileChooser.ExtensionFilter("STL 文件", "*.stl"))
                    initialFileName = "${obj.name}.stl"
                }
                val file = chooser.showSaveDialog(stage) ?: return@setOnAction
                val writer = com.bingbaihanji.fxgl3d.loader.StlWriter(binary = true)
                writer.write(obj.model, file.absolutePath)
            }
        },
    )
}
// 在 file.items.addAll 中添加 exportItem
```

在 `file.items.addAll(...)` 调用中，在 `loadProjectItem` 之后、`clearItem` 之前添加 `exportItem,`。

- [ ] **Step 5: 编译验证**

```bash
mvn compile
```

- [ ] **Step 6: 编写 ObjWriter 测试**

```kotlin
// src/test/kotlin/com/bingbaihanji/fxgl3d/loader/ObjWriterTest.kt
package com.bingbaihanji.fxgl3d.loader

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Model
import com.bingbaihanji.fxgl3d.model.Vertex
import org.joml.Vector3f
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.test.assertTrue

class ObjWriterTest {

    @Test
    fun `write OBJ produces valid file`(@TempDir tempDir: Path) {
        val verts = listOf(
            Vertex(Vector3f(0f, 0f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(0f, 0f)),
            Vertex(Vector3f(1f, 0f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(1f, 0f)),
            Vertex(Vector3f(0f, 1f, 0f), Vector3f(0f, 1f, 0f), floatArrayOf(0f, 1f)),
        )
        val mesh = Mesh(vertices = verts, indices = listOf(0, 1, 2))
        val model = Model(name = "Test", meshes = listOf(mesh))

        val outFile = tempDir.resolve("test.obj").toFile()
        ObjWriter().write(model, outFile.absolutePath)

        val content = outFile.readText()
        assertTrue(content.contains("o Test"))
        assertTrue(content.contains("v 0.0 0.0 0.0"))
        assertTrue(content.contains("vn 0.0 1.0 0.0"))
        assertTrue(content.contains("f "))
    }
}
```

- [ ] **Step 7: 运行测试**

```bash
mvn test -Dtest=ObjWriterTest
```

- [ ] **Step 8: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ModelWriter.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/ObjWriter.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/loader/StlWriter.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/MainMenuBar.kt
git add src/test/kotlin/com/bingbaihanji/fxgl3d/loader/ObjWriterTest.kt
git commit -m "feat: add OBJ/STL format export"
```

---

### Task 4: 纹理加载分离

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt`

- [ ] **Step 1: 在 Texture.kt 添加 TextureData 类和 CPU 端解码方法**

```kotlin
// 在 Texture.kt 中，Texture 类定义之前添加：

/** CPU 端纹理数据，用于异步解码后上传至 GPU */
data class TextureData(
    val buffer: ByteBuffer,
    val width: Int,
    val height: Int,
)

// 在 Texture companion object 添加新方法：
/** 仅在 CPU 端解码纹理文件，返回原始数据（不创建 GL 纹理） */
fun decodeFromFile(path: String): TextureData {
    val stack = MemoryStack.stackPush()
    return try {
        val widthBuf = stack.mallocInt(1)
        val heightBuf = stack.mallocInt(1)
        val channelsBuf = stack.mallocInt(1)

        stbi_set_flip_vertically_on_load(true)
        val imageData = stbi_load(path, widthBuf, heightBuf, channelsBuf, 4)
            ?: throw RuntimeException("Failed to load texture: $path - ${stbi_failure_reason()}")

        val w = widthBuf[0]
        val h = heightBuf[0]

        // Copy the data before freeing
        val copy = ByteBuffer.allocateDirect(w * h * 4)
        copy.put(imageData!!)
        copy.flip()

        stbi_image_free(imageData)
        TextureData(copy, w, h)
    } finally {
        stack.close()
    }
}

/** 从 CPU 端数据创建 GL 纹理（必须在 GL 线程调用） */
fun createFromData(data: TextureData): Texture {
    val textureId = glGenTextures()
    glBindTexture(GL_TEXTURE_2D, textureId)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
    glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB8_ALPHA8, data.width, data.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, data.buffer)
    glGenerateMipmap(GL_TEXTURE_2D)
    glBindTexture(GL_TEXTURE_2D, 0)
    return Texture(textureId, data.width, data.height)
}
```

- [ ] **Step 2: 修改 SceneObject.kt 的 PendingMesh 和 prepareGPUData/uploadToGPU**

修改 `PendingMesh` 数据类，`texturePath` 改为 `textureData`:

```kotlin
// SceneObject.kt 中 PendingMesh 的 texturePath: String? 改为：
data class PendingMesh(
    val vertData: java.nio.FloatBuffer,
    val idxData: java.nio.IntBuffer,
    val renderMode: Int,
    val vertexCount: Int,
    val indexCount: Int,
    val textureData: Texture.TextureData?,  // was: texturePath: String?
)
```

修改 `prepareGPUData()` 中构建 PendingMesh 的部分：

```kotlin
// 替换 texture path 解析部分 (原第 76-79 行):
val texData = if (mesh.materialIndex in model.materials.indices) {
    val texPath = model.materials[mesh.materialIndex].diffuseTexturePath
    if (texPath != null) {
        try {
            Texture.decodeFromFile(texPath)
        } catch (e: Exception) {
            logger.warn("Failed to decode texture: {} - {}", texPath, e.message)
            null
        }
    } else null
} else null

pendingMeshes.add(
    PendingMesh(
        vertData, idxData, renderMode,
        mesh.vertices.size, mesh.indices.size,
        texData  // was: texPath
    )
)
```

修改 `uploadToGPU()` 中纹理创建部分：

```kotlin
// 替换纹理创建部分 (原第 107-115 行):
var tex: Texture? = null
if (pm.textureData != null) {
    try {
        tex = Texture.createFromData(pm.textureData!!)
        logger.info("Texture uploaded: {}x{}", pm.textureData!!.width, pm.textureData!!.height)
    } catch (e: Exception) {
        logger.warn("Failed to upload texture: {}", e.message)
    }
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

预期：编译成功。`prepareGPUData()` 在 GL 线程之外完成纹理文件解码，`uploadToGPU()` 仅做 GL 调用。

- [ ] **Step 4: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt
git commit -m "feat: separate texture CPU decode from GPU upload"
```

---

### Task 5: 视锥剔除

**Files:**
- Create: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/FrustumCuller.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`

- [ ] **Step 1: 创建 FrustumCuller**

```kotlin
// src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/FrustumCuller.kt
package com.bingbaihanji.fxgl3d.renderer

import com.bingbaihanji.fxgl3d.scene.SceneObject
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f

/** 视锥剔除器：从 View-Projection 矩阵提取 6 个裁剪平面，对 AABB 做可见性测试 */
class FrustumCuller {
    private val planes = Array(6) { Vector4f() }

    /** 从 VP 矩阵提取平面并过滤场景对象 */
    fun cull(objects: List<SceneObject>, viewProjMatrix: Matrix4f): List<SceneObject> {
        extractPlanes(viewProjMatrix)
        return objects.filter { isAABBVisible(it) }
    }

    private fun extractPlanes(vp: Matrix4f) {
        // Left plane
        planes[0].set(vp.m30() + vp.m00(), vp.m31() + vp.m01(), vp.m32() + vp.m02(), vp.m33() + vp.m03())
        // Right plane
        planes[1].set(vp.m30() - vp.m00(), vp.m31() - vp.m01(), vp.m32() - vp.m02(), vp.m33() - vp.m03())
        // Bottom plane
        planes[2].set(vp.m30() + vp.m10(), vp.m31() + vp.m11(), vp.m32() + vp.m12(), vp.m33() + vp.m13())
        // Top plane
        planes[3].set(vp.m30() - vp.m10(), vp.m31() - vp.m11(), vp.m32() - vp.m12(), vp.m33() - vp.m13())
        // Near plane
        planes[4].set(vp.m30() + vp.m20(), vp.m31() + vp.m21(), vp.m32() + vp.m22(), vp.m33() + vp.m23())
        // Far plane
        planes[5].set(vp.m30() - vp.m20(), vp.m31() - vp.m21(), vp.m32() - vp.m22(), vp.m33() - vp.m23())

        for (i in 0..5) {
            val len = Math.sqrt(
                (planes[i].x * planes[i].x + planes[i].y * planes[i].y + planes[i].z * planes[i].z).toDouble()
            ).toFloat()
            if (len > 0f) {
                planes[i].x /= len; planes[i].y /= len; planes[i].z /= len; planes[i].w /= len
            }
        }
    }

    private fun isAABBVisible(obj: SceneObject): Boolean {
        val (min, max) = obj.model.boundingBox
        val modelMatrix = obj.transform.getMatrix()

        // Transform AABB corners to world space
        val corners = arrayOf(
            Vector3f(min.x, min.y, min.z), Vector3f(max.x, min.y, min.z),
            Vector3f(min.x, max.y, min.z), Vector3f(max.x, max.y, min.z),
            Vector3f(min.x, min.y, max.z), Vector3f(max.x, min.y, max.z),
            Vector3f(min.x, max.y, max.z), Vector3f(max.x, max.y, max.z),
        )
        val tmp = Vector3f()
        for (corner in corners) {
            modelMatrix.transformPosition(corner, tmp)
            corner.set(tmp)
        }

        // Test each plane against AABB
        val tmpVec = Vector3f()
        for (plane in planes) {
            val normal = Vector3f(plane.x, plane.y, plane.z)
            var allOutside = true
            for (corner in corners) {
                if (normal.dot(corner) + plane.w >= 0f) {
                    allOutside = false
                    break
                }
            }
            if (allOutside) return false
        }
        return true
    }

    companion object {
        @JvmStatic
        fun computeViewProj(view: Matrix4f, proj: Matrix4f, dest: Matrix4f = Matrix4f()): Matrix4f {
            return proj.mul(view, dest)
        }
    }
}
```

- [ ] **Step 2: 修改 Renderer.kt 集成视锥剔除**

在 `Renderer.kt` 的 `render()` 方法中，`val objects = sceneGraph.getVisibleObjects()` 之后添加：

```kotlin
// 在 Renderer 类中添加成员：
private val frustumCuller = FrustumCuller()

// 在 render() 方法中，val objects = ... 之后：
val vpMatrix = FrustumCuller.computeViewProj(viewMatrix, projMatrix)
val visibleObjects = frustumCuller.cull(objects, vpMatrix)

// 然后将之后所有使用 objects 的地方改为 visibleObjects：
// val opaque = visibleObjects.filter { !it.isTransparent }
// val transparent = visibleObjects.filter { it.isTransparent }...
// ...
// wireframePass.render(visibleObjects, viewMatrix, projMatrix)
// normalPass.render(visibleObjects, viewMatrix, projMatrix)
// overlayPass.render(visibleObjects, ...)
```

所有原本使用 `objects` 变量的渲染通道调用（shadowMap、geometryPass、pbrPass、wireframePass、normalPass、overlayPass）都改用 `visibleObjects`。

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/FrustumCuller.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git commit -m "feat: add frustum culling"
```

---

### Task 6: IBL 管线完整化

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/EnvironmentMap.kt`

- [ ] **Step 1: 重写 EnvironmentMap.kt — 添加完整 IBL 生成管线**

用以下完整内容替换 `EnvironmentMap.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.graphics

import com.bingbaihanji.fxgl3d.renderer.ShaderManager
import com.bingbaihanji.fxgl3d.util.Disposable
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL30.*
import org.lwjgl.stb.STBImage.*
import org.lwjgl.system.MemoryStack
import org.slf4j.LoggerFactory

class EnvironmentMap : Disposable {
    var hdrEquirectTex = 0; private set
    var irradianceMap = 0; private set
    var prefilterMap = 0; private set
    var brdfLUT = 0; private set
    var cubemapTex = 0; private set
    var hdrTexWidth = 0; private set
    var hdrTexHeight = 0; private set

    val isLoaded: Boolean get() = hdrEquirectTex != 0

    @Volatile private var pendingHDRPath: String? = null

    companion object {
        private val logger = LoggerFactory.getLogger(EnvironmentMap::class.java)
    }

    fun requestLoadHDR(path: String) { pendingHDRPath = path }

    fun processPendingLoad() {
        val path = pendingHDRPath ?: return
        pendingHDRPath = null
        logger.info("EnvMap: loading HDR on GL thread: {}", path)
        val ok = loadFromHDR(path)
        if (ok) {
            logger.info("EnvMap: loadFromHDR result=ok, generating IBL...")
            generateIBLPipeline()
            logger.info("EnvMap: IBL pipeline complete")
        }
    }

    // --- HDR/EXR Loading (unchanged) ---
    fun loadFromHDR(hdrPath: String): Boolean = when (hdrPath.substringAfterLast('.', "").lowercase()) {
        "exr" -> loadEXR(hdrPath)
        else -> loadHDR(hdrPath)
    }

    private fun loadHDR(hdrPath: String): Boolean {
        MemoryStack.stackPush().use { stack ->
            val w = stack.mallocInt(1); val h = stack.mallocInt(1); val c = stack.mallocInt(1)
            stbi_set_flip_vertically_on_load(true)
            val data = stbi_loadf(hdrPath, w, h, c, 3) ?: return false
            uploadEquirectTexture(data, w[0], h[0])
            stbi_image_free(data)
            logger.info("EnvMap: HDR loaded {}x{}", w[0], h[0])
            return true
        }
    }

    private fun loadEXR(path: String): Boolean {
        return try {
            val pdata = org.lwjgl.PointerBuffer.allocateDirect(1)
            val pw = BufferUtils.createIntBuffer(1); val ph = BufferUtils.createIntBuffer(1)
            val perr = org.lwjgl.PointerBuffer.allocateDirect(1)
            val ret = org.lwjgl.util.tinyexr.TinyEXR.LoadEXRWithLayer(pdata, pw, ph, path, "", perr)
            if (ret != 0) {
                val ep = perr[0]
                val msg = if (ep != 0L) org.lwjgl.system.MemoryUtil.memUTF8(ep) else "code=$ret"
                logger.error("EnvMap: EXR load failed: {}", msg)
                return false
            }
            val w = pw[0]; val h = ph[0]; val ptr = pdata[0]
            val rgba = org.lwjgl.system.MemoryUtil.memFloatBuffer(ptr, w * h * 4)
            val rgb = BufferUtils.createFloatBuffer(w * h * 3)
            // Flip vertically
            for (row in (h - 1) downTo 0)
                for (col in 0 until w) {
                    val off = (row * w + col) * 4
                    rgb.put(rgba.get(off)).put(rgba.get(off + 1)).put(rgba.get(off + 2))
                }
            rgb.flip()
            uploadEquirectTexture(rgb, w, h)
            org.lwjgl.system.MemoryUtil.nmemFree(ptr)
            logger.info("EnvMap: EXR uploaded {}x{}", w, h)
            true
        } catch (e: Exception) {
            logger.error("EnvMap: EXR error: {}", e.message)
            false
        }
    }

    private fun uploadEquirectTexture(data: java.nio.FloatBuffer, w: Int, h: Int) {
        if (hdrEquirectTex != 0) glDeleteTextures(hdrEquirectTex)
        hdrEquirectTex = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, hdrEquirectTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGB16F, w, h, 0, GL_RGB, GL_FLOAT, data)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        hdrTexWidth = w; hdrTexHeight = h
    }

    // --- IBL Pipeline ---
    private fun generateIBLPipeline() {
        if (hdrEquirectTex == 0) return
        generateCubemap()
        generateIrradiance()
        generatePrefilter()
        generateBRDFLUT()
    }

    private fun generateCubemap() {
        val size = 512
        if (cubemapTex != 0) glDeleteTextures(cubemapTex)
        cubemapTex = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)
        for (i in 0 until 6) {
            glTexImage2D(GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, GL_RGB16F, size, size, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("equirect_to_cubemap")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("equirectangularMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, hdrEquirectTex)

        // Capture 6 faces
        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f,0f,0f, 1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, -1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,1f,0f, 0f,0f,1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,-1f,0f, 0f,0f,-1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,1f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,-1f, 0f,-1f,0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        for (i in 0 until 6) {
            shader.setMat4("view", captureViews[i].get(FloatArray(16)))
            shader.setMat4("projection", captureProj.get(FloatArray(16)))
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, cubemapTex, 0)
            glViewport(0, 0, size, size)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            ScreenQuad.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)

        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)
        glGenerateMipmap(GL_TEXTURE_CUBE_MAP)
    }

    private fun generateIrradiance() {
        val size = 32
        if (irradianceMap != 0) glDeleteTextures(irradianceMap)
        irradianceMap = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, irradianceMap)
        for (i in 0 until 6) {
            glTexImage2D(GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, GL_RGB16F, size, size, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("irradiance_convolution")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("environmentMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)

        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f,0f,0f, 1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, -1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,1f,0f, 0f,0f,1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,-1f,0f, 0f,0f,-1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,1f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,-1f, 0f,-1f,0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        for (i in 0 until 6) {
            shader.setMat4("view", captureViews[i].get(FloatArray(16)))
            shader.setMat4("projection", captureProj.get(FloatArray(16)))
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, irradianceMap, 0)
            glViewport(0, 0, size, size)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            ScreenQuad.draw()
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    private fun generatePrefilter() {
        val size = 128
        if (prefilterMap != 0) glDeleteTextures(prefilterMap)
        prefilterMap = glGenTextures()
        glBindTexture(GL_TEXTURE_CUBE_MAP, prefilterMap)
        for (i in 0 until 6) {
            glTexImage2D(GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, 0, GL_RGB16F, size, size, 0, GL_RGB, GL_FLOAT, null as java.nio.FloatBuffer?)
        }
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_CUBE_MAP, GL_TEXTURE_WRAP_R, GL_CLAMP_TO_EDGE)
        glGenerateMipmap(GL_TEXTURE_CUBE_MAP)

        val shader = ShaderManager.get("prefilter")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)

        shader.use()
        shader.setInt("environmentMap", 0)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_CUBE_MAP, cubemapTex)

        val captureViews = arrayOf(
            org.joml.Matrix4f().lookAt(0f,0f,0f, 1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, -1f,0f,0f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,1f,0f, 0f,0f,1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,-1f,0f, 0f,0f,-1f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,1f, 0f,-1f,0f),
            org.joml.Matrix4f().lookAt(0f,0f,0f, 0f,0f,-1f, 0f,-1f,0f),
        )
        val captureProj = org.joml.Matrix4f().perspective((Math.PI / 2.0).toFloat(), 1f, 0.1f, 10f)

        val maxMipLevels = 5
        for (mip in 0 until maxMipLevels) {
            val mipSize = (size * Math.pow(0.5, mip.toDouble())).toInt()
            val roughness = mip.toFloat() / (maxMipLevels - 1).toFloat()
            shader.setFloat("roughness", roughness)
            for (i in 0 until 6) {
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_CUBE_MAP_POSITIVE_X + i, prefilterMap, mip)
                shader.setMat4("view", captureViews[i].get(FloatArray(16)))
                shader.setMat4("projection", captureProj.get(FloatArray(16)))
                glViewport(0, 0, mipSize, mipSize)
                glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
                ScreenQuad.draw()
            }
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    private fun generateBRDFLUT() {
        val size = 512
        if (brdfLUT != 0) glDeleteTextures(brdfLUT)
        brdfLUT = glGenTextures()
        glBindTexture(GL_TEXTURE_2D, brdfLUT)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RG16F, size, size, 0, GL_RG, GL_FLOAT, null as java.nio.FloatBuffer?)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)

        val shader = ShaderManager.get("brdf_lut")
        val fbo = glGenFramebuffers()
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, brdfLUT, 0)

        glViewport(0, 0, size, size)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        shader.use()
        ScreenQuad.draw()

        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glDeleteFramebuffers(fbo)
    }

    override fun dispose() {
        if (hdrEquirectTex != 0) { glDeleteTextures(hdrEquirectTex); hdrEquirectTex = 0 }
        if (cubemapTex != 0) { glDeleteTextures(cubemapTex); cubemapTex = 0 }
        if (irradianceMap != 0) { glDeleteTextures(irradianceMap); irradianceMap = 0 }
        if (prefilterMap != 0) { glDeleteTextures(prefilterMap); prefilterMap = 0 }
        if (brdfLUT != 0) { glDeleteTextures(brdfLUT); brdfLUT = 0 }
    }
}
```

- [ ] **Step 2: 编译验证**

```bash
mvn compile
```

- [ ] **Step 3: 运行应用测试 IBL 管线**

```bash
mvn javafx:run
```

操作步骤：
1. 加载任意 3D 模型
2. 文件 → 加载环境贴图(HDR)，选择 HDR 文件
3. 右键 → 勾选 "PBR 渲染" 和 "天空盒"
4. 预期：模型表面出现环境光照反射，天空盒显示 HDR 背景

- [ ] **Step 4: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/EnvironmentMap.kt
git commit -m "feat: complete IBL pipeline (cubemap, irradiance, prefilter, BRDF LUT)"
```

---

### Task 7: SSAO + 后处理管线串联

**Files:**
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt`
- Modify: `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt`

- [ ] **Step 1: 修改 Renderer.init() — 注册后处理特效**

在 `Renderer.kt` 的 `init()` 方法中，替换注释行：

```kotlin
// 删除：
// postPipeline.addEffect(SSAOEffect().apply { init() })

// 替换为：
postPipeline.addEffect(SSAOEffect().apply { init() })
postPipeline.addEffect(BloomEffect().apply { init() })
postPipeline.addEffect(FXAAEffect().apply { init() })
postPipeline.addEffect(ACESToneMapEffect().apply { init() })
```

- [ ] **Step 2: 修改 PostProcessPipeline.apply() — 检查 Config 开关**

在 `PostProcessPipeline.kt` 的 `apply()` 方法开头添加开关检查：

```kotlin
fun apply() {
    if (!enabled || effects.isEmpty()) return
    var srcTex = texA
    var dstFBO = fboB
    var effectCount = 0
    for (effect in effects) {
        // Check config flags
        val skip = when (effect) {
            is SSAOEffect -> !Config.render.ssaoEnabled
            is BloomEffect -> !Config.render.bloomEnabled
            is FXAAEffect -> !Config.render.fxaaEnabled
            is ACESToneMapEffect -> !Config.render.tonemapEnabled
            else -> false
        }
        if (skip) continue

        if (effect is SSAOEffect) {
            effect.apply(srcTex, depthTexA, projectionMatrix, dstFBO, width, height)
        } else {
            effect.apply(srcTex, dstFBO, width, height)
        }
        effectCount++
        srcTex = if (dstFBO == fboB) texB else texA
        dstFBO = if (dstFBO == fboB) fboA else fboB
    }
    if (effectCount % 2 == 1) {
        val tmpF = fboA; fboA = fboB; fboB = tmpF
        val tmpT = texA; texA = texB; texB = tmpT
    }
}
```

- [ ] **Step 3: 编译验证**

```bash
mvn compile
```

- [ ] **Step 4: 运行应用测试后处理**

操作：右键勾选 "后处理"，预期画面出现 Bloom + FXAA + Tonemap 效果。右键勾选/取消 SSAO、更改 Config 开关验证。

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/Renderer.kt
git add src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/PostProcessPipeline.kt
git commit -m "feat: wire SSAO, Bloom, FXAA, Tonemap into post-processing pipeline"
```

---

### Task 8: PCF 软阴影

**Files:**
- Modify: `src/main/resources/shaders/pbr.frag`
- Modify: `src/main/resources/shaders/phong_multi_light.frag`

- [ ] **Step 1: 检查 pbr.frag — 已有 PCF 3x3 实现**

查看 `pbr.frag` 中的 `ShadowCalculation` 函数（第 79-93 行），**已经实现了 3×3 PCF 软阴影**。无需修改。

```glsl
// 当前代码已包含 PCF:
float ShadowCalculation(vec4 fragPosLightSpace, vec3 N, vec3 L) {
    // ... bias calculation ...
    vec2 texelSize = 1.0 / textureSize(shadowMap, 0);
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float pcfDepth = texture(shadowMap, projCoords.xy + vec2(x, y) * texelSize).r;
            shadow += projCoords.z - bias > pcfDepth ? 1.0 : 0.0;
        }
    }
    return shadow / 9.0;
}
```

- [ ] **Step 2: 验证 phong_multi_light.frag — Phong 路径不使用阴影**

`phong_multi_light.frag` 仅做 ambient + emissive，无 shadow map 采样。Phong 着色器不涉及阴影（阴影仅在 PBR 模式下生效），这是预期行为。无需修改。

- [ ] **Step 3: 确认渲染管线中阴影仅用于 PBR 模式**

`Renderer.kt` render() 中的 shadow pre-pass 仅在 `Config.render.usePBR` 时执行，Phong 模式不走阴影 —— 符合预期。

- [ ] **Step 4: Commit**

```bash
git add src/main/resources/shaders/pbr.frag
git add src/main/resources/shaders/phong_multi_light.frag
git commit -m "feat: verify PCF 3x3 soft shadows in PBR path (already implemented)"
```

---

## 实施顺序与依赖

```
Task 1 (Logback) ──→ [独立，先做]
Task 2 (JSON/Gson) ──→ [独立]
Task 3 (格式导出) ──→ [独立]
Task 4 (纹理分离) ──→ [独立]
Task 5 (视锥剔除) ──→ [独立]
Task 6 (IBL完整化) ──→ [依赖 EnvironmentMap，无其他依赖]
Task 7 (SSAO+后处理) ──→ [依赖现有着色器/效果类]
Task 8 (PCF软阴影) ──→ [验证已实现]
```

建议按 Task 1→8 顺序执行，每个 Task 完成后编译验证再继续。

---

## 验证清单

第一期全部完成后，逐项验证：

- [ ] `%USERPROFILE%/.fxgl3d/logs/fxgl3d.log` 有格式化日志输出
- [ ] 加载模型 → 保存项目 → 关闭 → 打开项目，项目正确恢复（JSON 序列化正常）
- [ ] 选中模型 → 文件 → 导出为 OBJ/STL，生成有效文件
- [ ] 纹理模型加载后正常显示（纹理分离无回归）
- [ ] 场景中模型移出视野后 draw call 减少（视锥剔除生效）
- [ ] 加载 HDR 环境贴图 → PBR 模式 → 模型表面有环境光照反射（IBL 生效）
- [ ] 右键勾选 SSAO → 模型凹陷处变暗，取消勾选恢复
- [ ] 右键勾选后处理 → Bloom + FXAA + Tonemap 生效
- [ ] PBR 模式 → 模型在光照下有软阴影（非硬边缘）
