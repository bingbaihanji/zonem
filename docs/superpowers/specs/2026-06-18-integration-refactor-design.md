# 项目整体整合重构设计

## 目标

将三批新迁移的 16 个算法与现有 UI 完整整合，消除代码风格不一致、修复集成 bug、重组菜单结构、补全遗漏的交互路径。

## 一、SceneManager 代码规范整合

### 1.1 FQN → import 短名

清理 38 处完全限定名引用，统一使用 import 短名。新增缺失的 import：

```
com.bingbaihanji.fxgl3d.model.RenderMode
com.bingbaihanji.fxgl3d.model.Transform
com.bingbaihanji.fxgl3d.util.Config
com.bingbaihanji.fxgl3d.measure.MeasureManager
com.bingbaihanji.fxgl3d.processing.CloudCleaning
com.bingbaihanji.fxgl3d.processing.CloudSampling
com.bingbaihanji.fxgl3d.processing.MeshSmoothing
com.bingbaihanji.fxgl3d.processing.CurvatureEstimation
com.bingbaihanji.fxgl3d.processing.GeometricMeasures
com.bingbaihanji.fxgl3d.processing.TopologicalMeasures
com.bingbaihanji.fxgl3d.processing.PrincipalAxes
com.bingbaihanji.fxgl3d.processing.HausdorffDistance
```

移除未使用的 import：`LaplacianDeformation`（变形通过 InputHandler 交互触发，不直接在 SceneManager 方法中调用）。

### 1.2 统一 try-catch 策略

- 从 `runProcessing` 中移除外层 try-catch
- 每个 processing 方法内部自行 catch 并提供具体错误消息（如已有 5 个方法做的）
- 为 12 个缺少内部 try-catch 的方法补上

### 1.3 复用 addMeshResult / addPointCloudResult

- `reconstructSurface` → 改用 `addMeshResult`
- `reconstructSurfacePoisson` → 改用 `addMeshResult`
- `detectKeypoints` → 改用 `addPointCloudResult`

### 影响文件

`SceneManager.kt`

---

## 二、菜单结构重组

### 目标结构

```
文件              视图            工具              渲染
│                 │               │                 │
打开...           重置视角        GPU 性能分析      线框
加载 HDR...       正交投影        距离测量           法线
导出截图...       透视投影        角度测量           包围盒
保存项目...       背景颜色...     关闭测量           参考网格
打开项目...                       清除所有测量       背面剔除
导出 ─┐                           ────────          点大小
  OBJ...                         取消当前处理        ────────
  STL...                         ────────          PBR
───────                          点云处理 ─┐        后处理 ─┐
清空场景                          网格处理 ─┤          SSAO
───────                          配准     ─┤          Bloom
退出                              分析     ─┘          FXAA
                                                     色调映射
纹理              光照                               ────────
│                 │                                 天空盒
显示纹理          光源设置...                         ────────
(所有现有纹理      纹理发光强度...                    MSAA
 相关的 Config
 toggles)
```

### 变更

- 「渲染」吸收原「设置」中所有渲染相关项（PBR、后处理开关、天空盒、MSAA）
- 「清空场景」移至分隔线下方，与「退出」同组
- 「取消当前处理」新增于工具菜单，可中断长任务
- 「Laplacian 变形模式」新增于网格处理子菜单
- 移除「设置」顶级菜单（内容已分配到渲染+光照）
- 移除「模型光照」顶级菜单（唯一条目并入光照）

### 影响文件

`MainMenuBar.kt`

---

## 三、后台处理线程池

### 3.1 线程池升级

```kotlin
// 1 → 2
private val processingExecutor = Executors.newFixedThreadPool(2) { r ->
    Thread(r, "FXGL3D-Processing").apply { isDaemon = true }
}
```

### 3.2 任务取消

```kotlin
@Volatile private var currentTask: Future<*>? = null

private fun runProcessing(status: String, work: () -> Unit) {
    publishStatus(status)
    // Cancel any running task
    currentTask?.cancel(true)
    currentTask = processingExecutor.submit {
        try { work() }
        catch (e: InterruptedException) { publishStatus("已取消") }
        catch (e: Exception) { publishStatus("处理失败: ${e.message}") }
    }
}

fun cancelCurrentProcessing() {
    if (currentTask?.cancel(true) == true) publishStatus("已取消当前处理")
}
```

### 影响文件

`SceneManager.kt`，`MainMenuBar.kt`（新增菜单项）

---

## 四、StatusBar 修复

### 问题

`StatusBar.updateFps(fps, frameTime, objects, triangles)` 定义了但从未调用。

### 修复

在 `ViewportPanel` 的渲染回调中每帧调用：

```kotlin
// 在 render 回调末尾
val stats = sceneManager.sceneGraph.getStats()
statusBar.updateFps(
    fps = currentFps,
    frameTime = lastFrameTimeMs,
    objects = stats.objects,
    triangles = stats.triangles,
)
```

需要在 `SceneGraph` 新增 `getStats()` 方法，或在调用处直接查询。

### 影响文件

`ViewportPanel.kt`，`StatusBar.kt`（可能需要调整方法签名）

---

## 五、LaplacianDeformation 交互接入

### 交互流程

1. 用户选中三角网格模型
2. 菜单「网格处理 → Laplacian 变形模式」激活
3. 按住 Ctrl + 点击网格表面 → 设置手柄点（绿色标记）
4. 释放 Ctrl 并拖拽手柄 → 实时预览变形
5. 点击「应用变形」或再次 Ctrl+点击新位置 → 确认变形

### 实现

- `SceneManager` 新增 `deformationHandles` 列表和 `deformationMode: Boolean`
- `InputHandler` 在变形模式下：Ctrl+点击 = 添加手柄；拖拽 = 移动手柄触发实时变形
- `MeasureRenderer` 或新的 `DeformationRenderer` 负责渲染手柄球
- 实时变形在后台线程用 `LaplacianDeformation.deform()` 计算，结果上传到 GPU

### 影响文件

`SceneManager.kt`，`InputHandler.kt`，`MainMenuBar.kt`

---

## 文件变更总览

| 文件 | 改动 |
|------|------|
| `scene/SceneManager.kt` | FQN→import、try-catch 统一、复用 helper、线程池升级、任务取消、变形模式状态 |
| `ui/menu/MainMenuBar.kt` | 菜单重组、新增取消处理/变形模式项 |
| `ui/viewport/ViewportPanel.kt` | StatusBar 每帧更新注入 |
| `ui/viewport/InputHandler.kt` | Ctrl+点击手柄拾取、拖拽变形 |
| `ui/panels/StatusBar.kt` | 可能需要调整方法签名 |

---

## 不纳入的范围

- 菜单 CSS 样式调整
- 国际化
- 快捷键系统
- 操作历史 / Undo-Redo
- MarchingCubes / HarmonicField / MLSProjection 的 UI 接入（这些算法缺乏明确的用户交互入口，暂不接入）
