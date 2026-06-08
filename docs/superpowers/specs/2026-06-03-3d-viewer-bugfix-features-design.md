# FXGL3D 3D 模型查看器 — Bug 修复与功能增强设计

**日期：** 2026-06-03
**状态：** 已确认
**策略：** Bug 优先，分层增量实现

---

## 1. Bug 修复（3 项）

### 1.1 OBJ 纹理 Y 轴翻转

**问题：** STB 加载纹理原点在左上，OpenGL 纹理坐标原点在左下，导致纹理上下颠倒。

**修复：** `Texture.kt` 加载纹理前调用 `STBImage.stbi_set_flip_vertically_on_load(true)`。

**影响范围：** 全局一行代码。需验证 glTF/GLB 纹理是否受影响（如受影响则在加载前按格式判断是否 flip）。

**文件：** `src/main/kotlin/com/bingbaihanji/fxgl3d/graphics/Texture.kt`

### 1.2 法线长度减半

**问题：** 法线可视化线段太长（`normalLength = 0.2f`），遮挡模型。

**修复：** `NormalPass.kt` 第 13 行 `normalLength` 从 `0.2f` 改为 `0.1f`。同时加入 `Config.render.normalLength` 使其可配置。

**文件：** `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/NormalPass.kt`, `Config.kt`

### 1.3 右侧属性面板加载后不同步

**问题：** `PropertyPanel` 只响应 `SelectionChangedEvent`，模型首次加载时未自动选中。

**修复：** `PropertyPanel` 额外订阅 `ModelLoadedEvent`，新模型加载后自动填充信息。`SceneManager.loadModel()` 加载成功后自动调用 `selectObject(obj)`。

**文件：** `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/PropertyPanel.kt`, `SceneManager.kt`

---

## 2. 简单功能完善（3 项）

### 2.1 场景树可见性复选框

**需求：** 场景树每个模型旁边有复选框，勾选控制可见性。

**实现：**
- `SceneTreePanel` 使用 `CheckBoxTreeItem<String>` 替代 `TreeItem<String>`
- `CheckBoxTreeItem.selectedProperty()` 绑定 `SceneObject.visible`
- 根节点「场景」全选/全不选控制所有子节点
- `ModelLoadedEvent` 处理中创建 `CheckBoxTreeItem` 并绑定

**文件：** `src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/SceneTreePanel.kt`

### 2.2 一键清空所有模型

**需求：** 一键清除所有已加载模型，弹出确认对话框。

**实现：**
- `SceneManager` 新增 `clearAll()` 方法：清空 `SceneGraph`，重置相机，发布事件
- 菜单栏「文件」→「清空场景」
- 工具栏增加「清空」按钮
- 操作前弹出 `Alert(AlertType.CONFIRMATION)` 确认对话框

**文件：** `SceneManager.kt`, `MainMenuBar.kt`, `MainToolBar.kt`

### 2.3 视口角落固定 XYZ 导航 Gizmo

**需求：** 类似 Blender 导航 Gizmo，显示在视口右下角，不随旋转/平移变化，始终反映当前视角方向。

**实现：**
- 渲染完主场景后，`glViewport` 切换到视口右下角 100×100 区域
- 使用单独的固定 view matrix：只取 arcball 相机的旋转分量、固定距离
- 使用正交 projection，渲染三条彩色线段（X 红、Y 绿、Z 蓝）
- 渲染完恢复 `glViewport` 到全视口

**文件：** 新增 `src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/NavGizmo.kt`
**修改：** `Renderer.kt`（在 render 末尾调用 NavGizmo 渲染）、overlay shader 复用

---

## 3. 旋转优化（2 项）

### 3.1 惯性旋转

**需求：** 鼠标释放后模型带惯性继续旋转一小段，逐渐减速停止。

**实现：**
- `ArcballCamera` 记录最近两帧旋转之间的角速度（通过鼠标移动距离计算）
- 鼠标释放后 start inertial mode：每帧施加 `currentVelocity * damping`（damping = 0.92）
- 角速度趋近阈值（< 1e-5）时自动停止惯性模式
- 鼠标再次按下时立即终止惯性

**文件：** `src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ArcballCamera.kt`

### 3.2 旋转灵敏度

**需求：** 可调节旋转速度。

**实现：**
- `ArcballCamera` 增加 `rotationSensitivity: Float = 1.0f` 公开属性
- 旋转角度计算时乘以该系数
- `Config` 中增加 `rotationSensitivity` 配置项

**文件：** `ArcballCamera.kt`, `Config.kt`

---

## 4. 空格自动旋转

**需求：** 按空格切换模型自动绕 Y 轴缓慢旋转（toggle 模式）。

**实现：**
- `Config.render.autoRotate: Boolean = false`
- `ViewportPanel` 空格键绑定：`Config.render.autoRotate = !Config.render.autoRotate`
- 渲染循环中（`addOnRenderEvent`），如果 `autoRotate` 开启，调用 `camera.rotateAroundTargetY(angleIncrement)`
- 默认旋转速度 ~0.3°/帧，通过 `Config.render.autoRotateSpeed` 配置

**文件：** `Config.kt`, `ViewportPanel.kt`, `ArcballCamera.kt`

---

## 5. Ctrl+左键拾取模型

### 5.1 射线生成

- 从屏幕点击坐标 (x, y) 和相机参数生成世界空间射线
- `ArcballCamera` 新增 `screenToWorldRay(screenX, screenY, viewportW, viewportH): Ray`

### 5.2 射线-模型求交

- 粗筛：射线对各 `SceneObject` 的 AABB 做 AABB-ray 检测
- 精筛：对命中的 AABB 所属模型，遍历每个三角形做 Möller–Trumbore 求交
- 选命中距离最近的 (sceneObject, meshIndex)
- `SceneManager` 新增 `pick(screenX, screenY, viewportW, viewportH): Pair<SceneObject, Int>?`

### 5.3 选中高亮（Stencil Buffer 轮廓）

- 第一遍：正常渲染选中对象，写入 stencil = 1
- 第二遍：选中对象沿法线放大 scale(x1.02)，用纯亮黄色渲染在 stencil ≠ 1 的区域
- 需要 OpenGL stencil buffer 支持（GLCanvas 已配置 depth/stencil）
- 新增 `OutlinePass` 或集成到 `GeometryPass`

### 5.4 交互绑定

- `ViewportPanel`：Ctrl+左键 → 射线拾取 → `SceneManager.selectObject()`
- 无命中 → 取消选中

**文件：** 新增 `RayPicker.kt` (`util/`)、`OutlinePass.kt` (`renderer/pass/`)
**修改：** `ViewportPanel.kt`, `SceneManager.kt`, `ArcballCamera.kt`, `Renderer.kt`

---

## 6. 3D 平移 Gizmo

### 6.1 视觉呈现

- 选中模型时渲染三条彩色圆柱杆 + 锥形箭头（X 红、Y 绿、Z 蓝），位于模型包围盒中心
- 第一版简化：三条彩色粗线 + 末端小球标记轴线
- Gizmo 始终面向相机（billboarding），在屏幕空间保持固定像素大小

### 6.2 拖拽交互

- 点击检测优先于模型选择：先检查是否命中 Gizmo 任一轴
- 命中某轴后，将鼠标屏幕位移投影到该轴在屏幕空间的方向，换算为世界空间位移
- 拖拽更新 `SceneObject.transform.position`，实时重建 GPU buffer
- 释放鼠标停止拖拽

### 6.3 状态管理

- `SceneManager` 维护：`gizmoActive: Boolean`, `gizmoAxis: Int`, `gizmoDragStart: Vector3f`
- `ViewportPanel` 拖拽事件分发 → `SceneManager.onGizmoDrag()`

**文件：** 新增 `TranslationGizmo.kt` (`renderer/`)
**修改：** `Renderer.kt`, `SceneManager.kt`, `ViewportPanel.kt`, `SceneObject.kt`

---

## 7. 错误处理 & 边界情况

| 场景 | 处理 |
|------|------|
| 无模型时按清除 | 按钮灰色禁用，菜单项禁用 |
| 无模型时空格旋转 | 无效果 |
| 模型无三角形（点云） | 拾取退化为 AABB 粗选 |
| Gizmo 拖拽到极远处 | clamp 位置范围 |
| 自动旋转中手动旋转 | 立即终止自动旋转 |
| 场景树为空 | 显示「场景为空」占位文字 |

---

## 8. 实施顺序

按 Bug 优先、分层增量原则：

1. **Bug 修复** — 纹理翻转、法线长度、面板同步
2. **简单功能** — 可见性复选框、清空模型、导航 Gizmo
3. **旋转相关** — 惯性、灵敏度、空格自动旋转
4. **拾取系统** — 射线生成、求交、轮廓高亮
5. **平移 Gizmo** — 可视化 + 拖拽交互
6. **集成验证** — 端到端测试，手动验证所有功能

---

## 9. 涉及文件汇总

| 文件 | 操作 |
|------|------|
| `Texture.kt` | 修改 — flip Y |
| `NormalPass.kt` | 修改 — 法线长度 |
| `Config.kt` | 修改 — normalLength, autoRotate, sensitivity |
| `PropertyPanel.kt` | 修改 — 订阅 ModelLoadedEvent |
| `SceneManager.kt` | 修改 — clearAll(), selectObject 自动调用, pick() |
| `SceneTreePanel.kt` | 重写 — CheckBoxTreeItem |
| `MainMenuBar.kt` | 修改 — 清空菜单项 |
| `MainToolBar.kt` | 修改 — 清空按钮 |
| `ArcballCamera.kt` | 修改 — 惯性, 灵敏度, screenToWorldRay |
| `Renderer.kt` | 修改 — NavGizmo, OutlinePass 集成 |
| `ViewportPanel.kt` | 修改 — 空格, Ctrl+点击, 拾取绑定 |
| `OverlayPass.kt` | 修改 — NavGizmo 渲染支持 |
| **新增** `NavGizmo.kt` | 导航 Gizmo 渲染 |
| **新增** `RayPicker.kt` | 射线投射 |
| **新增** `OutlinePass.kt` | 轮廓高亮 |
| **新增** `TranslationGizmo.kt` | 平移 Gizmo |
