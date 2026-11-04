# Spec 2：TaskRunner 与 SceneManager 拆分 —— 长任务进度与取消

日期：2026-10-19（设计评审通过）；定稿 2026-11-04
状态：已评审通过，待实现
分工：Claude 设计 → 实现落地。实现时**不需要回头提问**——所有决策已定死；遇到文档未覆盖的边角，按「保持现有行为优先、选择更简单实现」处理。

---

## 1. 背景与目标

Spec 1 修完了 `method/` 的复杂度热点，但长任务体验依旧：`ProcessingContext` 只有 `ensureActive()`，无进度回调；`StatusBar` 无进度显示；算法内部零取消点（取消要等整个算法返回）；`scheduleLodGeneration` 完全在调度体系外不可取消；`SceneManager.kt`（约 1308 行）混了 12 类职责，其中约 700 行是同构的算法编排模板。

**目标（验收口径）：**

1. 长任务在 StatusBar 显示**确定性进度条**（0..1）+ 阶段文案，可**手动取消**（秒级停止）。
2. 预计 >1s 的算法循环内有取消检查点（`ensureActive`）与进度上报。
3. `SceneManager` 拆出 `TaskRunner`（任务调度基础设施）与 `AlgorithmController`（算法编排），SceneManager 只留场景状态。
4. LOD 后台生成进入独立低优先级队列：可取消、可报进度，但与用户任务互不阻塞。
5. 全量测试绿（含新增用例）；UI 部分手测清单通过。

## 2. 范围

**In scope：**

| 文件 | 动作 |
|---|---|
| `src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/TaskSignal.kt` | **新增**：进度/取消接口 + `NONE` |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/controller/TaskRunner.kt` | **新增**：双槽调度器 + 信号实现 + 进度事件 |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/controller/AlgorithmController.kt` | **新增**：迁入 25 个算法入口 + 4 个随迁工具 |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/controller/SceneManager.kt` | 移出算法编排（约 700 行）；删 `runProcessing`/`ProcessingContext`/`cancelCurrentProcessing`/`taskVersion`/`processingExecutor`；`addMeshResult`/`addPointCloudResult` 改 `internal`；LOD 调度改走 `submitBackground` |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/StatusBar.kt` | 进度条 + 取消按钮 + 后台任务指示 |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/menu/MainMenuBar.kt` | ~26 个算法调用点改调 `AlgorithmController`；取消项改调 `TaskRunner.cancelCurrent()` |
| 15 处算法文件（见 §4.6 清单）+ `common/SparseMatrix.kt` | 公开入口追加 `signal: TaskSignal = TaskSignal.NONE` 尾参 + 循环内检查点 |
| `src/test/kotlin/.../method/common/TaskSignalTest.kt` | **新增** |
| `src/test/kotlin/.../controller/TaskRunnerTest.kt` | **新增** |
| `src/test/kotlin/.../method/AlgorithmCancelTest.kt` | **新增**（跨算法取消/进度语义） |

**Out of scope（明确不做）：**

- ProjectIO / SelectionController / GpuResourceScheduler 等其余 SceneManager 职责拆分（留待以后）。
- kotlinx.coroutines / Flow 引入（方案 B 已否决：双并发原语不划算）。
- 算法数值行为变化（接线后结果必须与接线前逐位一致，见 §8 回归用例）。
- UI 重设计（只加进度条/按钮/指示，不动布局体系）。
- 撤销覆盖补齐（Gizmo/配准 TransformCommand，之前分析过的缺口，不在本次）。

**分层纪律：** `TaskSignal` 位于 `method/common/`，**不得**出现 JavaFX/OpenGL 类型；`runOnFx`（`Platform.runLater`）因此**不进接口**，留在 `controller/TaskRunner`。事件类（`Processing*Event`）随现有惯例定义在 `controller/`（与 `StatusMessageEvent` 同域）。

---

## 3. 问题清单（实现依据）

### 3.1 无进度、取消粒度粗

- `SceneManager.kt:988-1004` `runProcessing`：任务开始发一条状态文案，运行中无任何进度。
- `SceneManager.kt:1006-1018` `ProcessingContext`：仅 `isActive/ensureActive/runOnFx` 三个成员，无 onProgress。
- `ensureActive` 全部命中在 SceneManager（`method/` 下 0 处）——`cancel(true)` 的中断被算法忽略，只能等算法返回后在下一个检查点生效。无法中途取消的长任务：`BallPivoting.reconstruct`、`PoissonReconstruction.reconstruct`（400 次 CG）、`MeshSimplification` 折叠循环、`RansacPlane`、`CloudClustering.dbscan`、`IcpPlane.align`、`FastGlobalRegistration`、`LaplacianDeformation.deform`、`PointCloudNormals`、`QuickHull`、`LoopSubdivision`、`MeshSmoothing`、`MLSProjection`、`HausdorffDistance` 等。
- `StatusBar`（`view/ui/panels/StatusBar.kt`）只有 `StatusMessageEvent` 文本订阅，无进度控件、无取消按钮；现有取消入口仅 `MainMenuBar.kt:401` 菜单项。

### 3.2 LOD 生成逃逸调度

- `SceneManager.kt:191-239` `scheduleLodGeneration` 直接 `processingExecutor.submit { ... }`（:194），不在 `runProcessing`/`ProcessingContext` 内，**无取消、无进度**；点云八叉树采样同样裸跑。删除模型/清空场景也无法停掉进行中的生成。

### 3.3 SceneManager 职责混杂（1308 行）

算法编排 25 个公开入口（:373–:1235）全是同构模板：取几何 → `runProcessing` → 调 `method/` → `runOnFx` 回写。加上随迁私有工具（`extractPointCloud`:650、`findTargetObject`:1022、`applyTransform`:1237、`setTransformFromMatrix`:1242、`suggestBallRadius`:1266、`hasValidNormals`:1290），共约 700 行可整体搬出。

---

## 4. 方案设计（含代码骨架）

### 4.0 总体结构

```
MainMenuBar ──→ AlgorithmController ──→ TaskRunner.submit(label){ signal -> … } ──→ method/（+ TaskSignal 检查点）
                     │                        │
                     │                        ├── ProcessingStarted/Progress/FinishedEvent ──→ StatusBar
                     ↓                        │
              SceneManager（场景状态）          └── runOnFx(signal) { scene.addMeshResult / applyTransform … }
                     │
                     └── TaskRunner.submitBackground（LOD，独立取消）
```

### 4.1 `TaskSignal`（method/common/）

```kotlin
package com.bingbaihanji.fxgl3d.method.common

/**
 * 长任务协作信号：进度上报 + 取消检查。
 * 算法层唯一依赖的进度/取消抽象——本接口及其所在包不得引入 JavaFX/OpenGL 类型。
 */
interface TaskSignal {

    /**
     * 上报进度。[fraction] ∈ [0,1]，应单调不减（实现方会再做单调化保护）；
     * [message] 为当前阶段文案（空串表示不变）。预计 >1s 的循环建议每 10~100 次迭代调用一次。
     */
    fun onProgress(fraction: Float, message: String = "")

    /** 取消检查：任务失效时抛 [InterruptedException]。任何预计 >1s 的循环内须定期调用。 */
    fun ensureActive()

    companion object {
        /** 空实现：不报进度、永不取消。供独立调用（工具入口/测试/无需取消的短任务）使用。 */
        val NONE: TaskSignal = object : TaskSignal {
            override fun onProgress(fraction: Float, message: String) {}
            override fun ensureActive() {}
        }
    }
}
```

**算法签名统一规则（定死）：** 公开入口函数追加尾参 `signal: TaskSignal = TaskSignal.NONE`；内部私有函数按需传递。追加后现有调用点**零改动即可编译**。

### 4.2 `TaskRunner`（controller/）

事件定义（与 `StatusMessageEvent` 同域，写在 `TaskRunner.kt` 顶部）：

```kotlin
/** 任务进度（0..1 单调不减），限频 ≤10Hz。 */
data class ProcessingProgressEvent(val fraction: Float, val message: String)
data class ProcessingStartedEvent(val label: String, val background: Boolean = false)
data class ProcessingFinishedEvent(
    val label: String,
    val outcome: Outcome,
    val error: String? = null,
    val background: Boolean = false,
) {
    enum class Outcome { SUCCESS, CANCELLED, ERROR }
}
```

`background = true` 表示后台槽（LOD）任务，StatusBar 据此只驱动后台指示（见 §4.5）；`submitBackground` 发 `ProcessingStartedEvent(label, background = true)`，`runGuarded` 对后台信号结束时发 `ProcessingFinishedEvent(..., background = true)`。

调度器骨架：

```kotlin
package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.util.EventBus
import javafx.application.Platform
import org.slf4j.LoggerFactory
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong

/**
 * 长任务调度器。
 *  - 用户槽 [submit]：互斥，新提交自动取消上一个用户任务（沿用 taskVersion 语义）。
 *  - 后台槽 [submitBackground]：FIFO 独立队列（LOD 用），不被用户任务取消，可按句柄单独取消。
 *  进度经 EventBus 发 [ProcessingProgressEvent]；取消为协作式（signal.ensureActive 抛 InterruptedException）。
 */
object TaskRunner {

    private val logger = LoggerFactory.getLogger(TaskRunner::class.java)
    private val executor: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "FXGL3D-Processing").apply { isDaemon = true }
    }
    private val userVersion = AtomicLong(0)
    @Volatile private var userTask: Future<*>? = null
    private val backgroundTasks = ConcurrentHashMap<RunnerSignal, Future<*>>()

    /** 任务句柄：用于（后台）任务的定点取消。 */
    class TaskHandle internal constructor(private val cancelAction: () -> Unit) {
        fun cancel() = cancelAction()
    }

    /** 用户槽：提交前自动取消上一个用户任务。[block] 在后台线程执行。 */
    fun submit(label: String, block: (TaskSignal) -> Unit): TaskHandle {
        val token = userVersion.incrementAndGet()
        userTask?.cancel(true)
        val signal = RunnerSignal(alive = { token == userVersion.get() })
        EventBus.publish(ProcessingStartedEvent(label))
        EventBus.publish(StatusMessageEvent(label))
        val future = executor.submit { runGuarded(label, signal, block) }
        userTask = future
        return TaskHandle { signal.invalidate(); future.cancel(true) }
    }

    /** 后台槽：FIFO，互不影响，也不影响用户槽。[block] 在后台线程执行。 */
    fun submitBackground(label: String, block: (TaskSignal) -> Unit): TaskHandle {
        val signal = RunnerSignal(alive = { true })
        EventBus.publish(StatusMessageEvent(label))
        val future = executor.submit { runGuarded(label, signal, block) }
        backgroundTasks[signal] = future
        return TaskHandle { signal.invalidate(); future.cancel(true) }
    }

    /** 取消当前用户任务。 */
    fun cancelCurrent() {
        userVersion.incrementAndGet()
        userTask?.cancel(true)
        userTask = null
        EventBus.publish(StatusMessageEvent("已取消当前处理"))
    }

    /** 取消全部后台任务（clearAll 时调用）。 */
    fun cancelBackground() {
        backgroundTasks.keys.forEach { it.invalidate() }
        backgroundTasks.values.forEach { it.cancel(true) }
        backgroundTasks.clear()
    }

    /**
     * FX 线程回投：执行前（提交时与实际执行时）各查一次信号活性，取消的任务不改场景。
     * 注意不能放进 TaskSignal 接口——method/ 禁止依赖 JavaFX（Platform）。
     */
    fun runOnFx(signal: TaskSignal, action: () -> Unit) {
        try { signal.ensureActive() } catch (_: InterruptedException) { return }
        Platform.runLater {
            try { signal.ensureActive() } catch (_: InterruptedException) { return@runLater }
            action()
        }
    }

    private fun runGuarded(label: String, signal: RunnerSignal, block: (TaskSignal) -> Unit) {
        try {
            block(signal)
            signal.flushRemaining()
            if (signal.isInvalidated) {
                EventBus.publish(ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.CANCELLED))
            } else {
                EventBus.publish(ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.SUCCESS))
            }
        } catch (_: InterruptedException) {
            signal.flushRemaining()
            EventBus.publish(ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.CANCELLED))
            EventBus.publish(StatusMessageEvent("处理已取消"))
        } catch (e: Exception) {
            logger.error("Task '{}' failed: {}", label, e.message)
            EventBus.publish(ProcessingFinishedEvent(label, ProcessingFinishedEvent.Outcome.ERROR, e.message))
            EventBus.publish(StatusMessageEvent("处理失败: ${e.message}"))
        } finally {
            backgroundTasks.remove(signal)
        }
    }
}
```

`RunnerSignal`（`TaskRunner.kt` 内私有类）——限频 10Hz + 单调化：

```kotlin
private class RunnerSignal(private val alive: () -> Boolean) : TaskSignal {

    @Volatile var isInvalidated = false; private set
    private val lock = Any()
    private var lastSentFraction = 0f
    private var lastEmitNs = 0L
    private var pending: Pair<Float, String>? = null

    fun invalidate() { synchronized(lock) { isInvalidated = true } }

    override fun ensureActive() {
        if (isInvalidated || !alive() || Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    override fun onProgress(fraction: Float, message: String) {
        synchronized(lock) {
            // 单调化：只增不减；限频：间隔内只保留最新值
            val f = maxOf(fraction.coerceIn(0f, 1f), lastSentFraction)
            pending = f to message
            flush(force = f >= 1f)
        }
    }

    /** 任务结束时强制补发最后的进度值。 */
    fun flushRemaining() { synchronized(lock) { flush(force = true) } }

    private fun flush(force: Boolean) {
        val now = System.nanoTime()
        if (!force && now - lastEmitNs < 100_000_000L) return
        val (f, m) = pending ?: return
        pending = null
        lastEmitNs = now
        lastSentFraction = f
        EventBus.publish(ProcessingProgressEvent(f, m))
    }
}
```

**语义要点（定死）：**

1. 用户槽互斥沿用 taskVersion：`submit` 使旧 token 失效 → 旧任务下一次 `ensureActive` 抛 `InterruptedException`，`runOnFx` 拒绝回投，**不会出现半成品场景对象**。
2. `block` 内抛 `InterruptedException` → `ProcessingFinishedEvent(CANCELLED)`；其他异常 → `ERROR` + `StatusMessageEvent("处理失败: …")`（与现 `runProcessing` 文案一致）。
3. 进度事件单调化 + 10Hz 限频在 `RunnerSignal` 内做，算法作者不必关心频率。
4. 旧 `SceneManager.runProcessing`/`ProcessingContext`/`cancelCurrentProcessing`/`taskVersion`/`processingExecutor`（:92-:93、:983-:1018）在 M4 完成后**整体删除**（`processingExecutor.shutdownNow()` 现位于 :1304 的 `dispose`，同步移除）。

### 4.3 `AlgorithmController`（controller/）

**搬迁清单（25 个公开入口，源行号为当前 `SceneManager.kt`）：**

| 迁出方法 | 行 | 迁出方法 | 行 |
|---|---|---|---|
| `processSelectedCloudNormals` | :373 | `processSelectedPCA` | :786 |
| `processSelectedCloudSmoothNormals` | :383 | `processSelectedHausdorff` | :795 |
| `processSelectedCloudClean` | :393 | `compareSelectedWithTarget` | :821 |
| `processSelectedCloudSample` | :405 | `deformSelectedMesh` | :931 |
| `reconstructSurface`（Ball-Pivoting） | :416 | `registerSelectedICPPlane` | :1027 |
| `reconstructSurfacePoisson` | :449 | `registerFastGlobal` | :1047 |
| `simplifySelectedMesh` | :499 | `optimizePoseGraph` | :1078 |
| `splitSelectedByComponents` | :543 | `subdivideSelectedMesh` | :1110 |
| `clusterSelectedCloud` | :597 | `computeConvexHull` | :1144 |
| `processSelectedMeshSmooth` | :694 | `detectKeypoints`（ISS） | :1172 |
| `processSelectedMeshRecalcNormals` | :720 | `detectPlanes`（RANSAC） | :1205 |
| `processSelectedMeshCurvature` | :739 | | |
| `processSelectedMeshGeomMeasures` | :764 | | |
| `processSelectedMeshTopoMeasures` | :776 | | |

**随迁私有工具**（只被上述方法使用，随迁后仍为 `private`）：`extractPointCloud`（:650）、`collectWorldIndices`（:921，简化/分离/测量/变形/细分等 6 处共用）、`findTargetObject`（:1022）、`applyTransform`（:1237）、`setTransformFromMatrix`（:1242）、`suggestBallRadius`（:1266）、`hasValidNormals`（:1290）。

**留在 SceneManager：** `addMeshResult`（:1257）与 `addPointCloudResult`（:662）——场景变更 + 撤销记录（`CommandHistory`），改 `internal` 供 AlgorithmController 调用。`publishStatus`（:1249）**删除**，直接 `EventBus.publish(StatusMessageEvent(...))`。

**统一模板（每个方法照此改写，逻辑不变）：**

```kotlin
package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.method.common.TaskSignal
import com.bingbaihanji.fxgl3d.method.feature.PointCloudNormals
import com.bingbaihanji.fxgl3d.util.EventBus
import org.joml.Vector3f

/**
 * 算法编排层（自 SceneManager 拆出）。
 * 模板：FX 线程取场景状态 → TaskRunner.submit 后台执行 method/ → runOnFx 回写场景（回投前复查活性）。
 */
object AlgorithmController {

    // ---- 点云处理 ----
    fun processSelectedCloudNormals() {
        val obj = SceneManager.selectedObject ?: return
        val (positions, _) = extractPointCloud(obj)
        TaskRunner.submit("估算法线中...") { signal ->
            val result = PointCloudNormals.estimateNormals(positions, signal = signal)
            TaskRunner.runOnFx(signal) {
                SceneManager.addPointCloudResult(obj, positions, result, "normals")
            }
        }
    }

    fun simplifySelectedMesh(targetRatio: Float = 0.5f) {
        val obj = SceneManager.selectedObject ?: return
        val positions = obj.model.meshes.flatMap { m -> m.vertices.map { Vector3f(it.position) } }
        val indices = collectWorldIndices(obj)          // 随迁的私有工具
        if (indices.size < 6) return
        val srcTriCount = indices.size / 3
        val vertArr = FloatArray(positions.size * 3).also { a ->
            positions.forEachIndexed { i, p -> a[i * 3] = p.x; a[i * 3 + 1] = p.y; a[i * 3 + 2] = p.z }
        }
        TaskRunner.submit("QEM 简化中...") { signal ->
            val (newVerts, newIdx) = MeshSimplification.simplify(vertArr, indices.toIntArray(), targetRatio, signal)
            signal.ensureActive()
            val triCount = newIdx.size / 3
            if (triCount < 1) {
                EventBus.publish(StatusMessageEvent("QEM: 0 triangles")); return@submit
            }
            TaskRunner.runOnFx(signal) {
                val vertList = (0 until newVerts.size / 3).map { i ->
                    Vertex(position = Vector3f(newVerts[i * 3], newVerts[i * 3 + 1], newVerts[i * 3 + 2]))
                }
                val recalcNorms = MeshSmoothing.recomputeNormals(vertList.map { it.position }, newIdx.toList())
                val finalVerts = vertList.mapIndexed { i, v -> Vertex(position = v.position, normal = recalcNorms[i]) }
                val mesh = Mesh(vertices = finalVerts, indices = newIdx.toList())
                SceneManager.addMeshResult(obj, mesh, "simplified_%.0f".format(targetRatio * 100))
                EventBus.publish(StatusMessageEvent("QEM: $srcTriCount → $triCount triangles (${"%.0f".format(targetRatio * 100)}%)"))
            }
        }
    }

    // …其余 23 个方法按同一模板迁移：runProcessing("文案"){…} → TaskRunner.submit("文案"){ signal -> … }
    //    旧 ctx.ensureActive() → signal.ensureActive()；旧 ctx.runOnFx{…} → TaskRunner.runOnFx(signal){…}
    //    旧 publishStatus("…") → EventBus.publish(StatusMessageEvent("…"))
}
```

以上即完整模板实例（结果组装段与原 :520-533 逐字一致）。各方法自带的 `try/catch` 与失败文案（如 `"QEM failed: …"`、`"Poisson failed: …"`）**原样保留在 block 内**，不并入 `runGuarded` 的统一文案。

**迁移改写规则（机械替换，逻辑零改动）：**

| 旧写法（SceneManager） | 新写法（AlgorithmController） |
|---|---|
| `runProcessing("文案") { … }` | `TaskRunner.submit("文案") { signal -> … }` |
| `ensureActive()` | `signal.ensureActive()` |
| `runOnFx { … }` | `TaskRunner.runOnFx(signal) { … }` |
| `publishStatus("…")` | `EventBus.publish(StatusMessageEvent("…"))` |
| `addMeshResult(...)` / `addPointCloudResult(...)` | `SceneManager.addMeshResult(...)`（internal） |

**调用点改写（机械替换）：** `MainMenuBar.kt` :329–:395 全部 `sceneManager.xxx()` → `AlgorithmController.xxx()`（共 26 处，含 :401 取消项 → `TaskRunner.cancelCurrent()`）。已核实算法入口**只被 MainMenuBar 调用**，无其他调用面。

### 4.4 SceneManager 瘦身与 LOD 后台队列

M4 之后 SceneManager 保留：初始化/生命周期（`init`/`initGL`/`dispose`/`processPendingUploads`/`pendingDisposals`）、模型加载/卸载（`loadModel`/`removeModel`/`clearAll`——`loadModel` 本就不走 `runProcessing`，不受影响）、选择/拾取、相机、项目存取、`scheduleLodGeneration`（改造如下）、`addMeshResult`/`addPointCloudResult`（internal）。

**LOD 调度改造（`scheduleLodGeneration`，现 :191-239）：**

```kotlin
private val lodTasks = ConcurrentHashMap<SceneObject, TaskRunner.TaskHandle>()

fun scheduleLodGeneration(obj: SceneObject) {
    if (!Config.render.lodEnabled) return
    if (!lodScheduled.add(obj)) return
    val handle = TaskRunner.submitBackground("LOD: ${obj.name}") { signal ->
        val data = mutableMapOf<Int, MutableList<SceneObject.LodLevelData>>()
        for ((meshIndex, mesh) in obj.model.meshes.withIndex()) {
            signal.ensureActive()
            when (mesh.renderMode) {
                RenderMode.TRIANGLES -> {
                    if (mesh.indices.size / 3 < 5000) continue
                    val lods = LODGenerator.generateLODs(mesh, floatArrayOf(0.5f, 0.25f), signal)
                    // …挂载逻辑与现状一致…
                }
                RenderMode.POINTS -> {
                    if (mesh.vertices.size < 100_000) continue
                    val octree = PointCloudOctree(mesh.vertices.map { it.position })
                    // …采样 + signal 检查点…
                }
                else -> {}
            }
        }
        if (data.isNotEmpty()) {
            signal.ensureActive()
            GlTaskQueue.submit(Runnable { obj.attachLodBuffers(data) })  // GPU 挂载路径保持不变（现 :233 写法）
        }
    }
    lodTasks[obj] = handle
}
```

- `removeModel(obj)`：`lodTasks.remove(obj)?.cancel()`（加到现有移除逻辑前）。
- `clearAll()`：`TaskRunner.cancelBackground()` + `lodTasks.clear()`。
- LOD 的 GPU 挂载仍走 `GlTaskQueue.submit(Runnable { obj.attachLodBuffers(data) })`（渲染线程执行），**保持不变**；`signal.ensureActive()` 加在其前，取消的任务不再提交挂载。

### 4.5 StatusBar

现有 `StatusBar`（`HBox(16)`，订阅 `StatusMessageEvent`）追加三件控件（构造函数不变——TaskRunner 是 object，直接静态引用）：

```kotlin
class StatusBar(private val sceneManager: SceneManager) : HBox(16.0), Disposable {

    private val progressBar = ProgressBar(0.0).apply {
        prefWidth = 160.0; isVisible = false; isManaged = false
    }
    private val cancelButton = Button("取消").apply {
        isVisible = false; isManaged = false
        setOnAction { TaskRunner.cancelCurrent() }
    }
    private val bgIndicator = Label("").apply { isVisible = false; isManaged = false }

    // 订阅（subscribeUI 派发到 FX 线程，与现有 StatusMessageEvent 订阅并列）：
    // ProcessingStartedEvent   → progressBar visible(用户任务)、cancelButton visible
    // ProcessingProgressEvent  → progressBar.progress = fraction；文案更新
    // ProcessingFinishedEvent  → 全部复位（隐藏进度条/按钮）
    // 后台任务：ProcessingStartedEvent 暂无区分 —— 见下「后台指示」
}
```

**后台指示（定死）：** `ProcessingStartedEvent` 增加字段 `val background: Boolean = false`；`submitBackground` 发 `ProcessingStartedEvent(label, background = true)`，对应 `ProcessingFinishedEvent` 同样加 `background: Boolean = false`。StatusBar 对 `background = true` 的开始/结束只驱动 `bgIndicator`（文案 `"LOD 生成中…"` + 取消按钮复用一个 `bgCancelButton`，`setOnAction { TaskRunner.cancelBackground() }`），不碰主进度条。文案带 fraction：`bgIndicator.text = "%s %d%%".format(label, (fraction*100).toInt())`（订阅 `ProcessingProgressEvent` 时若后台运行中则更新）。

**布局（定死）：** `HBox` 内顺序 `[进度条][状态文案(现有 Label, HBox.hgrow=ALWAYS)][取消按钮] [bgIndicator][bgCancelButton]`。

### 4.6 算法接线清单（15 处，入口追加 `signal` 尾参 + 循环检查点）

| # | 文件 / 入口 | 检查点位置 | 进度语义 |
|---|---|---|---|
| 1 | `geometry/PoissonReconstruction.reconstruct` | 体素网格三层循环每层边界 + `SparseMatrix.solveCG` 迭代内 | 0-0.1 建网格 / 0.1-0.9 CG（`iter/maxIter`）/ 0.9-1.0 提取 |
| 2 | `common/SparseMatrix.solveCG`（追加尾参） | 每次迭代 | `iter/maxIter`，message 空串 |
| 3 | `geometry/MeshSimplification.doSimplify`/`simplifyMesh`（尾参穿透） | 折叠循环每次 pop | `1 - aliveTris/tCount`，message `"QEM 折叠"` |
| 4 | `geometry/BallPivoting.reconstruct` | `while (safety …)` 外层 + 6 个 pass 之间 | pass 进度 + safety 计数 |
| 5 | `cloud/RansacPlane.detectPlanes` | `for (iter in 0 until maxIter)` 每 32 次 | `iter/maxIter` |
| 6 | `cloud/CloudClustering.dbscan` | 主循环每 1024 点 | 已处理点/总点数 |
| 7 | `registration/IcpPlane.align` | 迭代循环每次 | `iter/maxIter` |
| 8 | `registration/ICPAlign`（点对点入口） | 同上 | 同上 |
| 9 | `registration/FastGlobalRegistration.register` | `findMutualMatches` 双循环每 1024 点 + `optimizeTransform` 每 k 档 | 0-0.6 匹配 / 0.6-1.0 优化 |
| 10 | `geometry/LaplacianDeformation.deform` | 3 次 `solveCG`（经 #2 自动获得）+ 外层阶段间 | 阶段 + CG 细分 |
| 11 | `feature/PointCloudNormals`（`estimateNormals`/平滑入口） | 并行流内用 `AtomicInteger` 计数报进度；`ensureActive` 在**流前后 + 分块边界**（每 4096 点） | 已处理点/总点数。**注明**：parallel stream 内部逐点取消不可行，取消在块边界生效（≤1s 延迟） |
| 12 | `geometry/QuickHull.convexHull` | 增量插入循环每 1024 点 | 插入进度 |
| 13 | `geometry/LoopSubdivision.subdivide` | 每次迭代 | `i/iterations` |
| 14 | `geometry/MeshSmoothing.smooth`（Laplacian/Taubin） | 每次迭代 | `i/iterations` |
| 15 | `geometry/MLSProjection.project` + `geometry/HausdorffDistance`（两个入口并列） | 每 1024 点 | 点进度 |

**检查点纪律（写给实现者）：** 每个检查点 = `signal.ensureActive()` + `signal.onProgress(f, msg)`；回调间隔控制在 10~100 次迭代/点之间（限频已兜底，但不要每点都调以免同步开销）。短任务（几何测量、PCA、拓扑测量等秒内完成的）只在阶段间调一次 `ensureActive()`，不强求进度细分。

**数值回归红线：** 接线只插入 `ensureActive`/`onProgress` 调用，**不得**改变任何计算语义；§8 的「结果与 NONE 一致」用例强制此点。

---

## 5. 文件变更清单（汇总）

**新增 6：** `method/common/TaskSignal.kt`、`controller/TaskRunner.kt`、`controller/AlgorithmController.kt`、`src/test/.../method/common/TaskSignalTest.kt`、`src/test/.../controller/TaskRunnerTest.kt`、`src/test/.../method/AlgorithmCancelTest.kt`。

**修改 20：** `controller/SceneManager.kt`、`view/ui/panels/StatusBar.kt`、`view/ui/menu/MainMenuBar.kt`、`common/SparseMatrix.kt`、`geometry/{PoissonReconstruction,MeshSimplification,LODGenerator,BallPivoting,LaplacianDeformation,QuickHull,LoopSubdivision,MeshSmoothing,MLSProjection,HausdorffDistance}.kt`、`cloud/{RansacPlane,CloudClustering}.kt`、`registration/{IcpPlane,ICPAlign,FastGlobalRegistration}.kt`、`feature/PointCloudNormals.kt`。

## 6. 命名与约定

- 事件类缀 `Event`，进度事件字段固定 `(fraction, message)`；任务 label 用中文动词短语（与现状态文案一致，如 `"QEM 简化中..."`）。
- 新接口/类注释中文；标识符英文；`TaskSignal.NONE` 全大写（伴生常量）。
- `TaskHandle`/`TaskSignal` 不加 UI 依赖；`Processing*Event` 留在 `controller/`。
- 所有改动注释中文、commit message 英文。

## 7. 实现里程碑（严格依赖序，每步跑全量 `mvn test`）

| 里程碑 | 内容 | 完成判据 |
|---|---|---|
| **M1** | `TaskSignal` + `NONE`；先写 `AlgorithmCancelTest`（曲率/QEM/solveCG 的取消与进度语义，**先红**），再给 `CurvatureEstimation`、`MeshSimplification`、`SparseMatrix.solveCG` 接线 | 新用例绿；「结果与 NONE 一致」回归用例绿 |
| **M2** | `TaskRunner`（双槽/信号/事件/限频/runOnFx）+ `TaskRunnerTest`（异步用例用 `CountDownLatch` 收 EventBus 事件） | TaskRunnerTest 全绿 |
| **M3** | `StatusBar` 进度条 + 取消按钮 + 后台指示；`ProcessingStarted/FinishedEvent` 加 `background` 字段 | 编译绿 + 手测项 1-3 通过（§9） |
| **M4** | `AlgorithmController` 搬迁 25 方法 + 6 工具；`MainMenuBar` 26 处改调；删 SceneManager 的 `runProcessing`/`ProcessingContext`/`cancelCurrentProcessing`/`taskVersion`/`processingExecutor` | 全量测试绿；`SceneManager.kt` 行数 < 700 |
| **M5** | 其余 12 处算法接线（§4.6 清单 4-15）+ `AlgorithmCancelTest` 扩到 ICP/FGR/RANSAC/DBSCAN | 全量绿；取消响应 ≤1s（手测 4） |
| **M6** | `scheduleLodGeneration` → `submitBackground` + `lodTasks` 句柄 + `removeModel`/`clearAll` 取消；手测清单 §9 全过 | 全量绿 + 手测 5-8 通过 |

## 8. 测试用例骨架

### 8.1 `method/common/TaskSignalTest.kt`

```kotlin
class TaskSignalTest {
    @Test fun `NONE 不抛出且可重复调用`() {
        TaskSignal.NONE.ensureActive()
        TaskSignal.NONE.onProgress(0.5f, "x")
        TaskSignal.NONE.ensureActive()   // 永不取消
    }

    @Test fun `自定义信号透传 fraction 与 message`() {
        val received = mutableListOf<Pair<Float, String>>()
        val sig = object : TaskSignal {
            override fun onProgress(fraction: Float, message: String) { received.add(fraction to message) }
            override fun ensureActive() {}
        }
        sig.onProgress(0.25f, "阶段A"); sig.onProgress(0.5f, "阶段B")
        assertEquals(listOf(0.25f to "阶段A", 0.5f to "阶段B"), received)
    }
}
```

### 8.2 `controller/TaskRunnerTest.kt`

```kotlin
class TaskRunnerTest {
    // 辅助：订阅 ProcessingFinishedEvent 并 CountDownLatch 等待
    private fun awaitFinished(timeoutSec: Long = 5): ProcessingFinishedEvent { … }

    @Test fun `cancelCurrent 使运行中任务抛 InterruptedException 并发 CANCELLED`() {
        val started = CountDownLatch(1)
        val finished = …订阅…
        TaskRunner.submit("t") { signal ->
            started.countDown()
            while (true) { signal.ensureActive(); Thread.sleep(10) }
        }
        assertTrue(started.await(2, TimeUnit.SECONDS))
        TaskRunner.cancelCurrent()
        assertEquals(CANCELLED, finished.await().outcome)
    }

    @Test fun `新 submit 自动取消旧用户任务`() {
        // 第一个任务循环等待；第二个 submit 后第一个收到 CANCELLED，第二个 SUCCESS
    }

    @Test fun `后台任务不被用户任务取消`() {
        // submitBackground 慢任务 + submit 用户任务完成 → 后台任务仍在跑（未收到 Finished）；
        // 最后 cancelBackground 清场
    }

    @Test fun `cancelBackground 取消全部后台任务`() { … }

    @Test fun `progress 事件单调且限频`() {
        // 循环 1000 次 onProgress(i/1000f) 用真实时钟；
        // 断言收到的 fraction 单调不减、事件数 ≤ 经过毫秒/100 + 2、最终事件 fraction == 1f
    }

    @Test fun `block 异常发 ERROR 且附 message`() {
        TaskRunner.submit("boom") { throw IllegalStateException("kaboom") }
        assertEquals(ERROR, awaitFinished().outcome)
    }

    @Test fun `runOnFx 在取消后不执行 action`() {
        val signal 取消后 → TaskRunner.runOnFx(signal) { fail("不应执行") }（用 CountDownLatch 等一拍确认未执行）
    }
}
```

### 8.3 `method/AlgorithmCancelTest.kt`（放 `method/` 下或各算法包，跨算法语义）

```kotlin
class AlgorithmCancelTest {

    /** 第 N 次回调后开始取消的测试信号。 */
    private class CancelAfter(val n: Int) : TaskSignal {
        var calls = 0
        override fun onProgress(fraction: Float, message: String) { calls++ }
        override fun ensureActive() { if (calls >= n) throw InterruptedException() }
    }

    @Test fun `QEM 简化中途取消抛 InterruptedException`() {
        // 50×50 网格 + CancelAfter(5) → simplifyMesh 签名带 signal → assertThrows<InterruptedException>
    }

    @Test fun `曲率计算中途取消抛 InterruptedException`() { … }

    @Test fun `solveCG 中途取消抛 InterruptedException`() {
        // 小型对称正定系统 + CancelAfter(3) → solveCG(..., signal) 抛出
    }

    @Test fun `接线不改变数值结果`() {
        // 同一输入：signal = NONE 与 = 全程 onProgress 的 RecordingSignal
        // 两次 computeCurvature / simplifyMesh 结果逐位一致（assertEquals 容差 0）
    }
}
```

### 8.4 既有测试增例

- `LODGeneratorTest`：`generateLODs(..., signal = CancelAfter(2))` 抛 `InterruptedException`；`RecordingSignal` 下 fraction 递增。
- 全量既有 97 用例必须保持绿（M4 搬迁的主要回归防线）。

## 9. 手测清单（M3/M6 验收，UI 无法单测）

1. 跑 Poisson 重建（大点云）→ 进度条从 0 推进到 1，文案随阶段更新。
2. 任务运行中点「取消」→ **1 秒内**停止，StatusBar 复位，场景**不出现**新对象。
3. 快速连续触发两个任务 → 前者变 CANCELLED，后者正常跑完。
4. 跑 ICP/FGR 大点云 → 取消响应 ≤1s（算法内检查点生效）。
5. 打开 LOD（`lodEnabled`）载入 ≥5000 面模型 → bgIndicator 出现「LOD 生成中…」及百分比。
6. LOD 进行中启动用户任务 → 两者并行互不阻塞；用户任务完成不影响 LOD。
7. LOD 进行中删除该模型 → bgIndicator 消失（任务已取消）。
8. 「清空场景」→ 后台指示消失（`cancelBackground`）。

## 10. 风险表

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | M4 搬迁 25 个方法引入回归 | 算法行为破坏 | 纯搬不改逻辑（机械替换表 §4.3）；每步全量测试；既有 97 用例是回归防线 |
| R2 | 进度回调过密拖慢算法 | 大点云变慢 | RunnerSignal 10Hz 限频 + 算法侧每 10~100 次迭代才调 |
| R3 | 取消后残留半成品场景对象 | 场景出现鬼影 | `runOnFx` 提交时/执行时双查 `ensureActive`；CANCELLED 任务不回投 |
| R4 | 并行流（法线估计）内取消不及时 | 取消延迟 | 块边界检查（≤1s）+ AtomicInteger 进度；已在 §4.6 #11 注明语义 |
| R5 | EventBus 进度事件洪泛卡 FX 线程 | UI 卡顿 | 限频 10Hz；`subscribeUI` 只做控件赋值（无布局重建） |
| R6 | M4 后 `SceneManager.kt` 行数不达标 | 拆分无效 | 验收判据写死 <700 行；工具函数随迁不留桥接 |
| R7 | TaskRunnerTest 时序 flaky | CI/本地假失败 | latch 等待带 2-5s 超时；不断言精确毫秒；限频用例给 +2 容差 |
| R8 | 旧 `GlTaskQueue` LOD 挂载路径被误改 | LOD 不显示 | §4.4 明确 GlTaskQueue 保持不变，仅包 CPU 组装段 |

## 11. 验收清单（Definition of Done）

- [x] `mvn test` 全绿（117 用例：既有 97 + 新增 20）。
- [x] `AlgorithmCancelTest`：QEM/曲率/solveCG/ICP/FGR/RANSAC/DBSCAN 取消抛 `InterruptedException`；「结果与 NONE 一致」逐位回归绿。
- [ ] 手测清单 §9 八项全过（待用户在应用中验证）。
- [x] `SceneManager.kt` < 700 行（实测 424）；`runProcessing`/`ProcessingContext`/`taskVersion`/`processingExecutor` 已删除。
- [x] `git diff` 中 `method/` 只出现 `signal` 尾参与检查点插入（无数值语义变化，已审计）。
- [x] 分层纪律：`method/common/TaskSignal.kt` 无 JavaFX/OpenGL import。
- [x] `MainMenuBar` 26 处调用点改毕；取消项走 `TaskRunner.cancelCurrent()`。

## 12. 实施修订记录（M1–M6 相对本文档的偏差）

实现中的实测反馈修订（红绿循环暴露，决策已定死在代码/测试里）：

1. **`ProcessingProgressEvent` 补 `background: Boolean` 字段**（§4.2 原漏）：用户任务与 LOD 后台任务并行时，进度事件无从路由到主进度条还是后台指示。`RunnerSignal` 相应携带 background 标志。
2. **机械替换表补一行**：方法内层 `catch (e: Exception)` 之前插入 `catch (e: InterruptedException) { throw e }`——否则 `ensureActive` 抛出的取消会被吞成「处理失败」，破坏 §4.2 的 CANCELLED 语义。搬迁后的4 处内层 catch 已全部处理。
3. **M6 的 LOD 入队提前到 M4 落地**：删除 `processingExecutor` 后 `scheduleLodGeneration` 必须同步改为 `TaskRunner.submitBackground` 才能编译，故 lodTasks 句柄 / `removeModel` 定点取消 / `clearAll` 全量取消一并提前完成（本就是 M6 的代码部分）。`LODGenerator.generateLODs` 同步获得 `signal` 尾参，各级进度映射到全局子区间保证单调。
4. **ICP 取消测试的数据约束**：point-to-plane 的 6×6 系统在共面点 + 平行法线下奇异（`solveCholesky6x6 ?: break` 提前退出），平面网格测试数据跑不满检查点。改为波浪面（`z=0.2·sin3x·cos3y` + 解析法线）且 `toler=0f` 防提前收敛。
5. **PointCloudNormals 分块粒度**：`estimateNormals`/`smoothNormals` 的 parallel forEach 按 §4.6 #11 改为 4096 点分块，取消在块边界生效；`orientConsistently` 在种子循环每 4096 点检查。
