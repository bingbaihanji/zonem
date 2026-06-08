# 架构重构设计：职责拆分 + 工具提取 + 线程安全

## 概述

对 FXGL3D 项目进行渐进式架构优化，按优先级依次：架构重构（大文件拆分）→ 工具类提取 → 整体优化 → 中文注释。目标：降低耦合、提升线程安全、消除重复代码、增强可维护性。

## 重构范围

### 1. 架构重构：大文件拆分

#### 1.1 ViewportPanel 拆分 (ui/viewport/)

**现状**：ViewportPanel.kt 200行，init 块混合渲染回调、鼠标/键盘事件、右键菜单构建、截图逻辑。

| 文件 | 职责 | 行数 |
|------|------|------|
| `ViewportPanel.kt` | GLCanvas 组装 + 渲染回调编排 | ~70 |
| `InputHandler.kt` | 鼠标/键盘事件处理（新建） | ~90 |
| `ViewportContextMenu.kt` | 右键菜单构建，object 静态工厂（新建） | ~45 |

**InputHandler** 从 ViewportPanel 接收 camera 和 sceneManager 引用，通过 `attachTo(canvas, parent)` 挂载所有事件。handlePress / handleKey 为内部私有方法。

**ViewportContextMenu** 为 object，提供 `show(anchor, screenX, screenY, sceneManager)` 静态方法。

#### 1.2 Renderer 拆分 (renderer/)

**现状**：Renderer.kt 219行，render() 方法内含 trackball 绘制、后处理惰性初始化。

| 文件 | 职责 | 行数 |
|------|------|------|
| `Renderer.kt` | 渲染流程调度，后处理初始化提前到 init() | ~130 |
| `TrackballRenderer.kt` | trackball 球体绘制（新建） | ~40 |

- TrackballRenderer 接收 TrackballSphere 实例，提供 `render(selectedObject, modelCenter, trackballRadius, viewMatrix, projMatrix)` 方法
- 移除 `effectsInitialized` 标志位，后处理效果在 init() 中提前创建
- BloomEffect.init() 的初始尺寸从 800x600 改为由首次 resize 提供

#### 1.3 SceneManager 拆分 (scene/)

**现状**：SceneManager.kt 228行，混合了模型加载、相机适配、Gizmo 拖拽、项目存取。

| 文件 | 职责 | 行数 |
|------|------|------|
| `SceneManager.kt` | 核心编排：生命周期、选择、项目存取 | ~150 |
| `ModelImporter.kt` | 模型加载 + 相机/网格/距离自动适配（新建） | ~70 |
| `GizmoController.kt` | Gizmo 拖拽状态机（新建） | ~50 |

**ModelImporter**：将 loadModel 中的包围盒计算、相机 target/size/planes 设置、trackball 半径计算封装为 `import(path): ModelImportResult?`。

**GizmoController**：将 6 个 gizmo 私有字段（gizmoDragging、gizmoAxis、dragStartPos、dragObj）+ 3 个方法（startGizmoDrag、updateGizmoDrag、endGizmoDrag）提取为独立类。SceneManager 通过委托 `val gizmo = GizmoController()` 暴露。

### 2. 工具类提取

#### 2.1 ScreenQuad (graphics/)

**现状**：quadVAO 在 4 个类中各自创建（EnvironmentMap、PostProcessPipeline、FXAAEffect、ACESToneMapEffect），代码完全相同。

```kotlin
object ScreenQuad {
    fun init()    // 创建全屏四边形 VAO (位置在 [-1,1] NDC)
    fun draw()    // glBindVertexArray + glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
}
```

**影响范围**：4 个使用方删除私有 quadVAO，改为 `ScreenQuad.init()` + `ScreenQuad.draw()`。

#### 2.2 VAOBuilder (util/) — 后续阶段

统一的 GPU 几何体构建器，消除 TrackballSphere、NavGizmo、AxisHelper、GridHelper、SceneObject 中的重复 VAO/VBO 创建模式。在整体优化阶段实施。

#### 2.3 ArcballMath (util/) — 后续阶段

将 ArcballCamera.hitSphere() 的 MeshLab 双曲面投影算法提取为独立工具函数。在工具提取阶段实施。

### 3. 线程安全修复

#### 3.1 SceneGraph 加读写锁

```kotlin
private val lock = ReentrantReadWriteLock()
```
- 写入方（add/remove/clear）用 writeLock
- 读取方（getVisibleObjects/allObjects）用 readLock

#### 3.2 Config 加 @Volatile

`object Config` 中的 `var render: RenderConfig` 添加 `@Volatile`。Renderer 在每帧开头 `val cfg = Config.render` 一次性读入局部变量。

#### 3.3 needsGpuUpload 加 @Volatile

SceneObject.needsGpuUpload 添加 `@Volatile` 修饰。

#### 3.4 pendingDisposals 加 @Synchronized

SceneManager 中 pendingDisposals 和 pendingScreenshot 的读写操作用 `@Synchronized` 保护。

### 4. 整体优化（后续步骤）

- 提取 VAOBuilder 统一 GPU 几何体构建
- 提取 ArcballMath 球面投影算法
- 统一后处理 Vertex Shader（7 个相同 → 1 个共享）
- SceneTreePanel 优化 cellFactory 重复创建问题
- Config 变更通知机制（Observable 模式）
- 补充工具类/数学类的单元测试

### 5. 中文注释（最后步骤）

为所有主要类和方法添加中文注释，遵循以下规范：
- 类级别：描述职责和依赖
- 公共方法：描述参数和返回值
- 关键算法（Arcball 投影、光线-三角形相交等）：简要说明原理
- 线程安全相关字段：标注所属线程

## 不变项

- 不引入新的 Maven 依赖
- 不改变任何公开 API
- 不改变渲染行为或 UI 行为
- 保持现有包结构不变（仅新增文件）
