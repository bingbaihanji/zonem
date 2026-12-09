# 模型树与部件拾取 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 加载模型后左侧树展示“实体 → 部件”，并支持 `Ctrl + 左键` 拾取部件、`Ctrl + Shift + 左键` 拾取整个实体。

**Architecture:** 模型仍是一个 `SceneObject`；`Mesh` 携带 OBJ `o/g` 部件名，`Model` 派生出部件列表。`SceneGraph` 为实体和每个部件分配唯一 GPU 拾取 ID；`RenderSubMesh` 携带部件 ID，选择状态扩展为“实体 + 可选部件”。左侧树显示实体与部件节点，视口拾取与树选择双向同步。

**Tech Stack:** Kotlin、Java 17、JavaFX 17、LWJGL 3.3.6 / OpenGL 3.3 Core、JOML。

**测试规则:** 本计划不新增测试。每个任务完成后只做编译与规范自检，UI 行为由用户按业务流程人工验证。

---

### Task 1: foundation 增加部件数据

**Files:**
- Modify: `fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model/Mesh.kt`
- Modify: `fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model/Model.kt`

- [ ] **Step 1: 给 Mesh 增加 partName**

把 `Mesh.kt` 改为：

```kotlin
package com.bingbaihanji.fxgl3d.model

/** 网格数据，包含顶点列表、索引列表和渲染模式 */
data class Mesh(
    val vertices: List<Vertex>,
    val indices: List<Int>,
    val renderMode: RenderMode = RenderMode.TRIANGLES,
    val materialIndex: Int = 0,
    /** OBJ 的 o/g 分组名；空表示该网格独立成部件。 */
    val partName: String = "",
) {
    val triangleCount: Int get() = indices.size / 3
    val vertexCount: Int get() = vertices.size
    val hasNormals: Boolean get() = vertices.any { it.normal != org.joml.Vector3f(0f, 1f, 0f) }
    val hasTexCoords: Boolean get() = vertices.any { !it.texCoords.contentEquals(floatArrayOf(0f, 0f)) }
    val hasColors: Boolean get() = vertices.any { it.color != null }

    /** 翻转所有法线方向，返回新的网格副本 */
    fun flipNormals(): Mesh = copy(
        vertices = vertices.map {
            it.copy(normal = it.normal.mul(-1f, org.joml.Vector3f()))
        }
    )
}
```

- [ ] **Step 2: 给 Model 增加派生部件列表**

把 `Model.kt` 改为：

```kotlin
package com.bingbaihanji.fxgl3d.model

import com.bingbaihanji.fxgl3d.util.AABB
import org.joml.Vector3f

/** 模型部件：同一 o/g 分组下的一个或多个网格（按材质拆分）。 */
data class ModelPart(
    val name: String,
    val meshIndices: List<Int>,
)

/** 模型数据，包含名称、网格列表、材质列表和包围盒 */
data class Model(
    val name: String,
    val meshes: List<Mesh>,
    val materials: List<Material> = listOf(Material()),
    val boundingBox: AABB = computeAABB(meshes),
) {
    val totalVertices: Int get() = meshes.sumOf { it.vertexCount }
    val totalTriangles: Int get() = meshes.sumOf { it.triangleCount }

    /** 由网格的 partName 派生；空名称的网格各自成部件。 */
    val parts: List<ModelPart> = buildParts(meshes)

    private val partIndexByMesh: IntArray = IntArray(meshes.size) { -1 }.also { map ->
        parts.forEachIndexed { partIndex, part ->
            part.meshIndices.forEach { meshIndex -> map[meshIndex] = partIndex }
        }
    }

    /** 返回网格所属部件下标；非法下标返回 -1。 */
    fun partIndexForMesh(meshIndex: Int): Int = partIndexByMesh.getOrElse(meshIndex) { -1 }

    companion object {
        /** 根据网格顶点计算轴对齐包围盒 */
        fun computeAABB(meshes: List<Mesh>): AABB {
            val allVerts = meshes.flatMap { it.vertices }
            if (allVerts.isEmpty()) return AABB(Vector3f(0f), Vector3f(0f))
            val min = Vector3f(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
            val max = Vector3f(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
            allVerts.forEach { v ->
                min.x = minOf(min.x, v.position.x)
                min.y = minOf(min.y, v.position.y)
                min.z = minOf(min.z, v.position.z)
                max.x = maxOf(max.x, v.position.x)
                max.y = maxOf(max.y, v.position.y)
                max.z = maxOf(max.z, v.position.z)
            }
            return AABB(min, max)
        }

        private fun buildParts(meshes: List<Mesh>): List<ModelPart> {
            val grouped = linkedMapOf<String, MutableList<Int>>()
            meshes.forEachIndexed { index, mesh ->
                val key = mesh.partName.trim().ifEmpty { "部件 ${index + 1}" }
                grouped.getOrPut(key) { mutableListOf() }.add(index)
            }
            return grouped.map { (name, indices) -> ModelPart(name, indices) }
        }
    }
}
```

- [ ] **Step 3: 编译 foundation**

Run:

```bash
mvn -q -pl fxgl3d-foundation -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model/Mesh.kt \
        fxgl3d-foundation/src/main/kotlin/com/bingbaihanji/fxgl3d/model/Model.kt
git commit -m "模型网格增加部件信息"
```

---

### Task 2: api 增加部件拾取字段

**Files:**
- Modify: `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/structure/RenderSubMesh.java`
- Modify: `fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/structure/RenderFrame.java`

- [ ] **Step 1: RenderSubMesh 增加 pickId**

在字段区追加：

```java
private int pickId;
```

在方法区追加：

```java
public int getPickId() { return pickId; }
public void setPickId(int pickId) { this.pickId = pickId; }
```

- [ ] **Step 2: RenderFrame 增加 selectedPartPickId**

在 `selectedPickId` 字段旁追加：

```java
private int selectedPartPickId = -1;
```

在 `getSelectedPickId` / `setSelectedPickId` 旁追加：

```java
public int getSelectedPartPickId() { return selectedPartPickId; }
public void setSelectedPartPickId(int id) { this.selectedPartPickId = id; }
```

在 `resetFrame()` 中追加：

```java
selectedPartPickId = -1;
```

- [ ] **Step 3: 编译 api**

Run:

```bash
mvn -q -pl fxgl3d-api -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/structure/RenderSubMesh.java \
        fxgl3d-api/src/main/java/com/bingbaihanji/fxgl3d/api/structure/RenderFrame.java
git commit -m "渲染帧增加部件拾取字段"
```

---

### Task 3: analysis 按 o/g 部件组装 OBJ

**Files:**
- Modify: `fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/ObjParserCore.kt`
- Modify: `fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt:403`

- [ ] **Step 1: 把 ObjParserCore 改为部件 → 材质两级分组**

将 `ObjParserCore.kt` 中字段、面片分组与 `assemble` 部分替换为：

```kotlin
    // 部件 -> 材质 -> 面顶点引用（均按出现顺序）
    private val partGroups = linkedMapOf<String, PartGroup>()
    private var currentPartName = ""
    private var currentMaterial = "default"

    private class PartGroup {
        val materialFaces = linkedMapOf<String, FaceGroup>()
    }

    private class FaceGroup {
        val posIdx = ArrayList<Int>()
        val texIdx = ArrayList<Int>()  // -1 表示无
        val normIdx = ArrayList<Int>() // -1 表示无
    }
```

`parse()` 末尾的 `ensureGroupExists(currentMaterial)` 改为：

```kotlin
        ensurePartExists(currentPartName)
```

`handleLine` 的 `usemtl` 与 `o/g` 分支改为：

```kotlin
            line.startsWith("usemtl ") -> {
                currentMaterial = line.substring(7).trim().ifBlank { "default" }
                _referencedMaterials.add(currentMaterial)
                ensurePartExists(currentPartName)
            }

            line.length >= 7 && line.regionMatches(0, "mtllib ", 0, 7, true) -> {
                line.substring(7).trim().split(' ', '\t').forEach {
                    if (it.isNotBlank()) _mtllibFiles.add(it)
                }
            }

            line.startsWith("o ") || line.startsWith("g ") -> {
                val name = line.substring(2).trim()
                if (name.isNotEmpty()) currentPartName = name
                ensurePartExists(currentPartName)
            }
```

`parseFace()` 开头的分组获取改为：

```kotlin
        val group = currentFaceGroup()
```

新增方法：

```kotlin
    private fun currentFaceGroup(): FaceGroup {
        val part = partGroups.getOrPut(currentPartName) { PartGroup() }
        return part.materialFaces.getOrPut(currentMaterial) { FaceGroup() }
    }

    private fun ensurePartExists(name: String) {
        partGroups.getOrPut(name) { PartGroup() }
    }
```

`assemble()` 改为按部件、再按材质组装：

```kotlin
    /**
     * 用给定材质列表组装 Mesh。
     * 每个 (部件, 材质) 项 → 一个 Mesh，去重共享顶点。
     */
    fun assemble(materials: List<Material>): List<Mesh> {
        val matNameToIndex = materials.withIndex().associate { it.value.name to it.index }
        val result = mutableListOf<Mesh>()

        for ((partName, part) in partGroups) {
            for ((matName, group) in part.materialFaces) {
                if (group.posIdx.isEmpty()) continue
                val materialIndex = matNameToIndex[matName] ?: 0

                // 用 (pos, tex, norm) 三元组去重（data class 做 key，无位数上限与碰撞问题）
                val keyToVertexIndex = HashMap<VKey, Int>(group.posIdx.size / 2 + 1)
                val outVerts = ArrayList<Vertex>(group.posIdx.size / 2)
                val outIdx = ArrayList<Int>(group.posIdx.size)

                for (i in group.posIdx.indices) {
                    val pi = group.posIdx[i]
                    val ti = group.texIdx[i]
                    val ni = group.normIdx[i]
                    val key = VKey(pi, ti, ni)
                    val existing = keyToVertexIndex[key]
                    if (existing != null) {
                        outIdx.add(existing)
                    } else {
                        val newIndex = outVerts.size
                        outVerts.add(makeVertex(pi, ti, ni))
                        keyToVertexIndex[key] = newIndex
                        outIdx.add(newIndex)
                    }
                }

                result.add(
                    Mesh(
                        vertices = outVerts,
                        indices = outIdx,
                        materialIndex = materialIndex,
                        partName = partName,
                    )
                )
            }
        }
        return result
    }
```

删除旧的 `ensureGroupExists(name: String)` 方法。

- [ ] **Step 2: glTF 使用网格名作为部件名**

在 `GltfLoader.kt` 的 `processMesh` 中，`return Mesh(...)` 前增加：

```kotlin
        val partName = aiMesh.mName().dataString().trim()
```

并把返回改为：

```kotlin
        return Mesh(
            vertices = vertices,
            indices = indices,
            materialIndex = materialIndex,
            partName = partName,
        )
```

- [ ] **Step 3: 编译 analysis**

Run:

```bash
mvn -q -pl fxgl3d-analysis -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/ObjParserCore.kt \
        fxgl3d-analysis/src/main/kotlin/com/bingbaihanji/fxgl3d/loader/GltfLoader.kt
git commit -m "OBJ 按 o/g 分组组装网格部件"
```

---

### Task 4: core 分配部件拾取 ID 并扩展选择状态

**Files:**
- Modify: `fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneObject.kt`
- Modify: `fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneGraph.kt`
- Modify: `fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneManager.kt`
- Modify: `fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/RenderFrameBuilder.kt`

- [ ] **Step 1: SceneObject 保存部件拾取 ID**

在 `SceneObject` 的 `var pickId: Int = 0` 旁增加：

```kotlin
    /** 每个部件的 GPU 拾取 ID，由 SceneGraph 入场景时分配。 */
    var partPickIds: IntArray = IntArray(model.parts.size)
```

- [ ] **Step 2: SceneGraph 分配并解析部件 ID**

在 `SceneGraph.kt` 顶部增加：

```kotlin
/** GPU 拾取命中结果：partIndex 为 null 表示命中整个实体。 */
data class PickTarget(val sceneObject: SceneObject, val partIndex: Int?)
```

把 `ensurePickId` 替换为：

```kotlin
    /** 入场景时分配实体与各部件唯一 pickId（>0，供 GPU 拾取/选中匹配）。 */
    private fun ensurePickIds(obj: SceneObject) {
        if (obj.pickId <= 0) obj.pickId = nextPickId.getAndIncrement()
        val partCount = obj.model.parts.size
        if (obj.partPickIds.size != partCount) obj.partPickIds = IntArray(partCount)
        for (i in 0 until partCount) {
            if (obj.partPickIds[i] <= 0) obj.partPickIds[i] = nextPickId.getAndIncrement()
        }
    }
```

把 `add` 与 `addChild` 中的 `ensurePickId(obj)` / `ensurePickId(child)` 改为 `ensurePickIds(obj)` / `ensurePickIds(child)`。

新增解析方法：

```kotlin
    /** 按 GPU 拾取 ID 查找实体或部件；找不到返回 null。 */
    fun resolvePick(id: Int): PickTarget? {
        if (id <= 0) return null
        lock.readLock().lock()
        try {
            for (obj in objects) {
                if (obj.pickId == id) return PickTarget(obj, null)
                val partIndex = obj.partPickIds.indexOfFirst { it == id }
                if (partIndex >= 0) return PickTarget(obj, partIndex)
            }
            return null
        } finally {
            lock.readLock().unlock()
        }
    }
```

- [ ] **Step 3: SceneManager 扩展选择状态与拾取模式**

`SelectionChangedEvent` 改为：

```kotlin
data class SelectionChangedEvent(val sceneObject: SceneObject?, val partIndex: Int? = null)
```

在 `selectedObjectRef` 旁增加：

```kotlin
    private val selectedPartRef = AtomicReference<Int?>(null)
    val selectedPartIndex: Int?
        get() = selectedPartRef.get()

    @Volatile
    private var pendingPickSelectPart = true
```

`selectObject` 替换为：

```kotlin
    /** 选中或取消选中场景对象（整个实体），触发选中变更事件 */
    fun selectObject(obj: SceneObject?) {
        val previous = selectedObjectRef.getAndSet(obj)
        val previousPart = selectedPartRef.getAndSet(null)
        if (previous === obj && previousPart == null) return
        EventBus.publish(SelectionChangedEvent(obj, null))
    }

    /** 选中场景对象中的某个部件；部件下标非法时退化为选中实体 */
    fun selectPart(obj: SceneObject, partIndex: Int) {
        if (partIndex !in obj.model.parts.indices) {
            selectObject(obj)
            return
        }
        val previous = selectedObjectRef.getAndSet(obj)
        val previousPart = selectedPartRef.getAndSet(partIndex)
        if (previous === obj && previousPart == partIndex) return
        EventBus.publish(SelectionChangedEvent(obj, partIndex))
    }
```

`requestPick` 替换为：

```kotlin
    /** 请求 GPU 拾取（可从 UI 线程调用，结果在下一帧处理）；selectPart=false 时拾取整个实体。 */
    fun requestPick(
        screenX: Float,
        screenY: Float,
        viewportW: Int,
        viewportH: Int,
        selectPart: Boolean = true,
    ) {
        pendingPickSelectPart = selectPart
        renderer.requestPick(screenX.toInt(), screenY.toInt())
    }
```

`processPendingPick` 与 `applyPick` 替换为：

```kotlin
    /** 执行待处理的 GPU 拾取请求（必须在 GL 线程调用）。 */
    fun processPendingPick() {
        val id = renderer.pollPickId()
        if (id < 0) return
        val selectPart = pendingPickSelectPart
        val target = sceneGraph.resolvePick(id) ?: return
        if (uiDispatcher.isUiThread()) {
            applyPick(target, selectPart)
        } else {
            uiDispatcher.post { applyPick(target, selectPart) }
        }
    }

    private fun applyPick(target: PickTarget, selectPart: Boolean) {
        val obj = target.sceneObject
        val partIndex = if (selectPart) target.partIndex else null
        val same = obj === selectedObject && partIndex == selectedPartIndex
        if (same) {
            selectObject(null)
        } else if (partIndex != null) {
            selectPart(obj, partIndex)
        } else {
            selectObject(obj)
        }
    }
```

`renderFrame` 中的 `renderFrameBuilder.build(...)` 调用改为传入 `selectedPartIndex`：

```kotlin
        val frame: RenderFrame = renderFrameBuilder.build(
            width, height, camera, sceneGraph, selected, selectedPartIndex,
            settings.current(), lighting, measureManager, grid, suppressOutline,
        )
```

- [ ] **Step 4: RenderFrameBuilder 填充部件 ID 与选中部件**

`build` 签名改为：

```kotlin
    fun build(
        width: Int,
        height: Int,
        camera: ArcballCamera,
        sceneGraph: SceneGraph,
        selected: SceneObject?,
        selectedPartIndex: Int?,
        settings: RenderSettings,
        lighting: LightingState,
        measure: MeasureManager,
        grid: GridState,
        suppressOutline: Boolean,
    ): RenderFrame {
```

在子网格循环中 `sub.meshIndex = entry.meshIndex` 后增加：

```kotlin
                val partIndex = obj.model.partIndexForMesh(entry.meshIndex)
                sub.pickId = if (partIndex >= 0) obj.partPickIds.getOrElse(partIndex) { 0 } else 0
```

选中高亮部分改为：

```kotlin
            frame.setSelectedPickId(selected.pickId)
            val partPickId = selectedPartIndex
                ?.let { selected.partPickIds.getOrElse(it) { -1 } }
                ?: -1
            frame.setSelectedPartPickId(partPickId)
        } else {
            overlay.trackballCenter.set(0f, 0f, 0f)
            overlay.trackballRadius = 1f
            frame.setSelectedPickId(-1)
            frame.setSelectedPartPickId(-1)
        }
```

- [ ] **Step 5: 编译 core**

Run:

```bash
mvn -q -pl fxgl3d-core -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 6: Commit**

```bash
git add fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneObject.kt \
        fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneGraph.kt \
        fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/SceneManager.kt \
        fxgl3d-core/src/main/kotlin/com/bingbaihanji/fxgl3d/core/RenderFrameBuilder.kt
git commit -m "场景图支持部件拾取与选择状态"
```

---

### Task 5: draw-opengl 支持部件拾取与部件高亮

**Files:**
- Modify: `fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/GpuPicker.kt`
- Modify: `fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/pass/OutlinePass.kt`
- Modify: `fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/OpenGlRenderer.kt:200-206`

- [ ] **Step 1: GpuPicker 按子网格写部件 ID**

把绘制循环改为：

```kotlin
        for (item in frame.items) {
            if (!item.isVisible) continue
            shader.setMat4("model", item.modelMatrix.get(FloatArray(16)))
            for (i in 0 until item.subMeshCount) {
                val sub = item.getSubMesh(i)
                val mesh = sub.baseMesh as? GPUBuffer ?: continue
                shader.setInt("pickId", if (sub.pickId > 0) sub.pickId else item.pickId)
                mesh.draw()
            }
        }
```

删除循环外的 `shader.setInt("pickId", item.pickId)`。

- [ ] **Step 2: OutlinePass 支持部件范围**

`render` 方法改为：

```kotlin
    fun render(
        items: List<RenderItem>,
        selectedPickId: Int,
        selectedPartPickId: Int,
        viewMatrix: Matrix4f,
        projMatrix: Matrix4f,
    ) {
        val partScoped = selectedPartPickId >= 0
        val item = if (partScoped) {
            items.firstOrNull { candidate ->
                candidate.isVisible &&
                    (0 until candidate.subMeshCount).any {
                        candidate.getSubMesh(it).pickId == selectedPartPickId
                    }
            }
        } else {
            items.firstOrNull { it.pickId == selectedPickId && it.isVisible }
        } ?: return

        glDisable(GL_DEPTH_TEST)
        shader.use()
        shader.setMat4("model", item.modelMatrix.toFloatArray())
        shader.setMat4("view", viewMatrix.toFloatArray())
        shader.setMat4("projection", projMatrix.toFloatArray())

        glLineWidth(2.5f)
        glPolygonMode(GL_FRONT_AND_BACK, GL_LINE)

        for (index in 0 until item.subMeshCount) {
            val sub = item.getSubMesh(index)
            if (partScoped && sub.pickId != selectedPartPickId) continue
            val mesh = sub.baseMesh as? GPUBuffer ?: continue
            mesh.draw()
        }

        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL)
        glLineWidth(1f)
        glEnable(GL_DEPTH_TEST)
    }
```

- [ ] **Step 3: OpenGlRenderer 传入部件 ID**

把 outline 调用与条件改为：

```kotlin
        if ((frame.selectedPickId >= 0 || frame.selectedPartPickId >= 0) && !frame.isSuppressOutline) {
            try {
                outlinePass.render(
                    frame.items,
                    frame.selectedPickId,
                    frame.selectedPartPickId,
                    frame.viewMatrix,
                    frame.projectionMatrix,
                )
            } catch (e: Exception) {
                logger.error("Outline pass error: {}", e.message)
            }
        }
```

- [ ] **Step 4: 编译 draw-opengl**

Run:

```bash
mvn -q -pl fxgl3d-draw-opengl -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 5: Commit**

```bash
git add fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/GpuPicker.kt \
        fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/pass/OutlinePass.kt \
        fxgl3d-draw-opengl/src/main/kotlin/com/bingbaihanji/fxgl3d/draw/opengl/OpenGlRenderer.kt
git commit -m "OpenGL 拾取与轮廓支持模型部件"
```

---

### Task 6: gui 增加模型树部件节点与修饰键拾取

**Files:**
- Modify: `fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/viewport/InputHandler.kt:60-68`
- Modify: `fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/panels/SceneTreePanel.kt`

- [ ] **Step 1: InputHandler 区分 Ctrl 与 Ctrl+Shift**

把 Ctrl+左键分支的注释与调用改为：

```kotlin
        // Ctrl+左键：拾取最小部件；Ctrl+Shift+左键：拾取整个实体
        if (e.isControlDown && e.button == MouseButton.PRIMARY) {
            val vw = camera.getViewportW()
            val vh = camera.getViewportH()
            val sx = (e.x * vw / canvas.width).toFloat()
            val sy = (e.y * vh / canvas.height).toFloat()
            sceneManager.requestPick(sx, sy, vw, vh, selectPart = !e.isShiftDown)
            return
        }
```

- [ ] **Step 2: SceneTreePanel 显示实体与部件层级**

用以下完整内容替换 `SceneTreePanel.kt`：

```kotlin
package com.bingbaihanji.fxgl3d.gui.panels

import com.bingbaihanji.fxgl3d.core.*
import com.bingbaihanji.fxgl3d.gui.platform.EventBusUiAdapter
import com.bingbaihanji.fxgl3d.model.ModelPart
import com.bingbaihanji.fxgl3d.util.Disposable
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.scene.control.CheckBox
import javafx.scene.control.CheckBoxTreeItem
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TreeCell
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import javafx.scene.layout.VBox

/** 场景树面板：场景 → 模型实体 → 部件。 */
class SceneTreePanel(private val sceneManager: SceneManager) : VBox(), Disposable {
    private data class RowTarget(val sceneObject: SceneObject, val partIndex: Int?)

    private val rootItem = CheckBoxTreeItem<String>("场景")
    private val treeView = TreeView(rootItem)
    private val itemTargets = mutableMapOf<TreeItem<String>, RowTarget>()
    private val subscriptions = mutableListOf<EventBus.Subscription>()
    private var updatingSelection = false

    init {
        rootItem.isIndependent = true
        treeView.isShowRoot = true
        treeView.cellFactory = { _ ->
            object : TreeCell<String>() {
                private val checkBox = CheckBox()
                private val cachedMenu = ContextMenu()
                private var boundCheckItem: CheckBoxTreeItem<String>? = null

                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    boundCheckItem?.let {
                        checkBox.selectedProperty().unbindBidirectional(it.selectedProperty())
                    }
                    boundCheckItem = null

                    if (empty || item == null) {
                        text = null
                        graphic = null
                        contextMenu = null
                        return
                    }

                    text = item
                    val target = treeItem?.let { itemTargets[it] }
                    val obj = target?.sceneObject
                    if (obj == null || target.partIndex != null) {
                        graphic = null
                        contextMenu = null
                        return
                    }

                    val checkItem = treeItem as? CheckBoxTreeItem<String>
                    if (checkItem != null) {
                        checkBox.selectedProperty().bindBidirectional(checkItem.selectedProperty())
                        boundCheckItem = checkItem
                        graphic = checkBox
                    } else {
                        graphic = null
                    }
                    cachedMenu.items.setAll(
                        MenuItem("居中观察").apply {
                            setOnAction {
                                val (min, max) = obj.model.boundingBox
                                val cx = (min.x + max.x) / 2f
                                val cy = (min.y + max.y) / 2f
                                val cz = (min.z + max.z) / 2f
                                sceneManager.camera.setTarget(cx, cy, cz)
                            }
                        },
                        SeparatorMenuItem(),
                        MenuItem("删除").apply {
                            setOnAction { sceneManager.removeModel(obj) }
                        },
                    )
                    contextMenu = cachedMenu
                }
            }
        }
        children.add(treeView)
        maxWidth = 200.0

        treeView.selectionModel.selectedItemProperty().addListener { _, _, newVal ->
            if (updatingSelection) return@addListener
            val item = newVal?.value ?: return@addListener
            if (item == "场景") {
                sceneManager.selectObject(null)
                return@addListener
            }
            val target = itemTargets[newVal] ?: return@addListener
            if (target.partIndex != null) {
                sceneManager.selectPart(target.sceneObject, target.partIndex)
            } else {
                sceneManager.selectObject(target.sceneObject)
            }
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelLoadedEvent> { event ->
            val item = CheckBoxTreeItem<String>(displayName(event.sceneObject.name, event.sceneObject.gpuReady))
            itemTargets[item] = RowTarget(event.sceneObject, null)
            item.isIndependent = true
            item.isSelected = true
            item.selectedProperty().addListener { _, _, selected ->
                event.sceneObject.visible = selected
            }
            addPartItems(item, event.sceneObject)

            val parentObj = event.sceneObject.parent
            val parentItem = if (parentObj != null) findTreeItem(parentObj, null) else null
            if (parentItem != null) {
                parentItem.children.add(item)
            } else {
                rootItem.children.add(item)
            }
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelRemovedEvent> { event ->
            removeTreeItem(event.sceneObject)
        }

        subscriptions += EventBusUiAdapter.subscribeUI<ModelGpuReadyEvent> { event ->
            findTreeItem(event.sceneObject, null)?.value = displayName(event.sceneObject.name, true)
        }

        subscriptions += EventBusUiAdapter.subscribeUI<SelectionChangedEvent> { event ->
            updatingSelection = true
            try {
                val obj = event.sceneObject
                if (obj == null) {
                    treeView.selectionModel.clearSelection()
                } else {
                    val item = findTreeItem(obj, event.partIndex)
                    if (item != null) {
                        treeView.selectionModel.select(item)
                    }
                }
            } finally {
                updatingSelection = false
            }
        }
    }

    private fun addPartItems(parent: TreeItem<String>, obj: SceneObject) {
        obj.model.parts.forEachIndexed { index, part ->
            val item = TreeItem(partDisplayName(obj, index, part))
            itemTargets[item] = RowTarget(obj, index)
            parent.children.add(item)
        }
    }

    private fun partDisplayName(obj: SceneObject, index: Int, part: ModelPart): String {
        val base = part.name.ifBlank { "部件 ${index + 1}" }
        val materialNames = part.meshIndices.mapNotNull { meshIndex ->
            obj.model.meshes.getOrNull(meshIndex)?.let { mesh ->
                obj.model.materials.getOrNull(mesh.materialIndex)?.name
            }
        }.filter { it.isNotBlank() && it != "default" }.distinct()
        return if (materialNames.size > 1) "$base [${materialNames.joinToString(", ")}]" else base
    }

    private fun findTreeItem(obj: SceneObject, partIndex: Int?): TreeItem<String>? {
        fun search(item: TreeItem<String>): TreeItem<String>? {
            val target = itemTargets[item]
            if (target != null && target.sceneObject === obj && target.partIndex == partIndex) return item
            for (child in item.children) {
                val found = search(child)
                if (found != null) return found
            }
            return null
        }
        return search(rootItem)
    }

    private fun removeTreeItem(obj: SceneObject) {
        val item = findTreeItem(obj, null) ?: return
        removeMappings(item)
        item.parent?.children?.remove(item)
    }

    private fun removeMappings(item: TreeItem<String>) {
        itemTargets.remove(item)
        item.children.forEach { removeMappings(it) }
    }

    private fun displayName(name: String, ready: Boolean): String =
        if (ready) name else "$name (上传中)"

    override fun dispose() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        itemTargets.clear()
    }
}
```

- [ ] **Step 3: 编译 gui**

Run:

```bash
mvn -q -pl fxgl3d-gui -am -DskipTests compile
```

Expected: BUILD SUCCESS。

- [ ] **Step 4: Commit**

```bash
git add fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/viewport/InputHandler.kt \
        fxgl3d-gui/src/main/kotlin/com/bingbaihanji/fxgl3d/gui/panels/SceneTreePanel.kt
git commit -m "模型树展示部件并区分部件与实体拾取"
```

---

### Task 7: 整体验证与收尾

**Files:** 无代码改动。

- [ ] **Step 1: 全量编译**

Run:

```bash
mvn -q -DskipTests compile
```

Expected: BUILD SUCCESS，无编译错误。

- [ ] **Step 2: 架构边界检查**

Run:

```bash
bash scripts/check-architecture.sh
```

Expected: 输出 `Architecture check OK`。

- [ ] **Step 3: 人工验证清单**

按以下步骤启动应用（`java -jar bin/fxgl3d-1.0-SNAPSHOT.jar`，如未重新打包则用 IDE 或 `mvn -pl fxgl3d-boot -am package`）：

1. 加载 `D:\3D模型\女娲\女娲.obj`，左侧树出现模型实体及按 `o` 分组的部件。
2. `Ctrl + 左键` 点击模型，只有对应部件出现轮廓，树选中对应部件。
3. `Ctrl + Shift + 左键` 点击任意部件，整个模型实体出现轮廓，树选中实体节点。
4. 点击树中的部件节点，视口仅该部件高亮；点击实体节点，整个实体高亮。
5. 加载单网格 STL/PLY 模型，树显示一个部件，两种拾取方式结果一致。
6. 加载其他已有模型，确认原有旋转、平移、缩放、材质面板与删除功能无回归。
