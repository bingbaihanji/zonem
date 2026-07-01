# 架构重构：算法层与视图层分离 — 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将项目从当前耦合结构重构为 view → controller → transformed → method → model 严格分层架构，算法层零 UI 依赖。

**Architecture:** 5 层结构 — method/（算法）、controller/（全单例控制）、transformed/（双向转换 + DTO + 校验）、view/ui/ + view/renderer/（视图层顶层隔离）、model/ + loader/ + graphics/ + util/（基础设施）。算法层和视图层通过 controller → transformed 间接通信，禁止直接跨层依赖。

**Tech Stack:** Kotlin 2.3.0 + JDK 17 + Maven, 纯包重构 + 单例改造 + Observable 状态同步

---

## 包迁移映射表（全局参考）

### processing/ → method/ 子包

| 源文件 | 目标包 |
|--------|--------|
| `processing/BallPivoting.kt` | `method/geometry/BallPivoting.kt` |
| `processing/PoissonReconstruction.kt` | `method/geometry/PoissonReconstruction.kt` |
| `processing/MarchingCubes.kt` | `method/geometry/MarchingCubes.kt` |
| `processing/QuickHull.kt` | `method/geometry/QuickHull.kt` |
| `processing/MLSProjection.kt` | `method/geometry/MLSProjection.kt` |
| `processing/LaplacianDeformation.kt` | `method/geometry/LaplacianDeformation.kt` |
| `processing/MeshSimplification.kt` | `method/geometry/MeshSimplification.kt` |
| `processing/MeshSmoothing.kt` | `method/geometry/MeshSmoothing.kt` |
| `processing/LoopSubdivision.kt` | `method/geometry/LoopSubdivision.kt` |
| `processing/HarmonicField.kt` | `method/geometry/HarmonicField.kt` |
| `processing/ConnectedComponents.kt` | `method/geometry/ConnectedComponents.kt` |
| `processing/GeometricMeasures.kt` | `method/geometry/GeometricMeasures.kt` |
| `processing/HausdorffDistance.kt` | `method/geometry/HausdorffDistance.kt` |
| `processing/ICPAlign.kt` | `method/registration/ICPAlign.kt` |
| `processing/IcpPlane.kt` | `method/registration/IcpPlane.kt` |
| `processing/FastGlobalRegistration.kt` | `method/registration/FastGlobalRegistration.kt` |
| `processing/PoseGraph.kt` | `method/registration/PoseGraph.kt` |
| `processing/RobustKernels.kt` | `method/registration/RobustKernels.kt` |
| `processing/PointCloudNormals.kt` | `method/feature/PointCloudNormals.kt` |
| `processing/FpfhFeature.kt` | `method/feature/FpfhFeature.kt` |
| `processing/CurvatureEstimation.kt` | `method/feature/CurvatureEstimation.kt` |
| `processing/IssKeypoints.kt` | `method/feature/IssKeypoints.kt` |
| `processing/CloudCleaning.kt` | `method/cloud/CloudCleaning.kt` |
| `processing/CloudSampling.kt` | `method/cloud/CloudSampling.kt` |
| `processing/CloudClustering.kt` | `method/cloud/CloudClustering.kt` |
| `processing/RansacPlane.kt` | `method/cloud/RansacPlane.kt` |
| `processing/KdTree.kt` | `method/common/KdTree.kt` |
| `processing/SparseMatrix.kt` | `method/common/SparseMatrix.kt` |

### 加载器算法 → method/

| 源文件 | 目标包 |
|--------|--------|
| `loader/LODGenerator.kt` | `method/geometry/LODGenerator.kt` |
| `loader/internal/TangentGenerator.kt` | `method/common/TangentGenerator.kt` |

### 稀疏包合并 → model/

| 源文件 | 目标 |
|--------|------|
| `animation/AnimationClip.kt` | `model/AnimationClip.kt` |
| `animation/SkinningData.kt` | `model/SkinningData.kt` |
| `measure/Measurement.kt` | `model/Measurement.kt` |

### 控制器 → controller/

| 源文件 | 目标 |
|--------|------|
| `scene/SceneManager.kt` | `controller/SceneManager.kt` (→ object) |
| `scene/SceneGraph.kt` | `controller/SceneGraph.kt` (→ object) |
| `scene/SceneObject.kt` | `controller/SceneObject.kt` |
| `scene/GizmoController.kt` | `controller/GizmoController.kt` (→ object) |
| `scene/ModelImporter.kt` | `controller/ModelImporter.kt` (→ object) |
| `camera/ArcballCamera.kt` | `controller/ArcballCamera.kt` (→ object) |
| `camera/Projection.kt` | `controller/Projection.kt` |
| `animation/AnimationPlayer.kt` | `controller/AnimationPlayer.kt` (→ object) |
| `measure/MeasureManager.kt` | `controller/MeasureManager.kt` (→ object) |

### 视图组件 → view/

| 源文件 | 目标 |
|--------|------|
| `scene/AxisHelper.kt` | `view/renderer/AxisHelper.kt` |
| `scene/GridHelper.kt` | `view/renderer/GridHelper.kt` |
| `scene/TrackballSphere.kt` | `view/renderer/TrackballSphere.kt` |
| `measure/MeasureRenderer.kt` | `view/renderer/MeasureRenderer.kt` |
| `renderer/*.kt` (全部) | `view/renderer/*.kt` |
| `ui/*.kt` (全部) | `view/ui/*.kt` |

### DTO 迁移

| 源文件 | 目标 |
|--------|------|
| `ui/profiler/GpuStatsEvent.kt` | `transformed/dto/GpuStatsEvent.kt` |

---

## Phase 1: 目录结构 + package-info.java

### Task 1.1: 创建所有目标目录

**Files:** Create directories only (no files yet)

- [ ] **Step 1: 创建 method/ 子包目录**

```powershell
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/cloud
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/common
```

- [ ] **Step 2: 创建 transformed/ 子包目录**

```powershell
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/converter
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/dto
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/validator
```

- [ ] **Step 3: 创建 view/ 子包目录**

```powershell
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/pass
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/post
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/menu
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/texture
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/profiler
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/toolbar
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/viewport
```

- [ ] **Step 4: 创建 controller/ 目录（如已存在则跳过）**

```powershell
New-Item -ItemType Directory -Force -Path src/main/kotlin/com/bingbaihanji/fxgl3d/controller
```

- [ ] **Step 5: 验证目录结构**

```powershell
Get-ChildItem -Recurse -Directory -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method,src/main/kotlin/com/bingbaihanji/fxgl3d/transformed,src/main/kotlin/com/bingbaihanji/fxgl3d/view,src/main/kotlin/com/bingbaihanji/fxgl3d/controller | Select-Object FullName
```

### Task 1.2: 创建所有 package-info.java

**Files:** Create 17 package-info.java files

- [ ] **Step 1: method/ 根包 package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/package-info.java
/**
 * 计算机视觉与几何处理算法层。
 *
 * <p>本层提供纯粹的算法实现，不依赖任何 UI 框架（JavaFX、OpenGL）。
 * 输入/输出仅使用 {@code model/} 包中的数据类型和 JOML 数学类型。
 *
 * <h3>子包结构</h3>
 * <ul>
 *   <li>{@code geometry} — 曲面重建与网格操作</li>
 *   <li>{@code registration} — 点云配准与位姿图优化</li>
 *   <li>{@code feature} — 特征描述子、法线估计与曲率计算</li>
 *   <li>{@code cloud} — 点云预处理与操作</li>
 *   <li>{@code common} — 基础数据结构与数学工具</li>
 * </ul>
 */
package com.bingbaihanji.fxgl3d.method;
```

- [ ] **Step 2: method/geometry/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/package-info.java
/**
 * 曲面重建与网格操作。
 *
 * <p>包含曲面重建（Ball Pivoting、Poisson、Marching Cubes、MLS）、
 * 凸包（QuickHull）、网格编辑（简化、平滑、细分、变形）、
 * 拓扑分析（连通分量、谐波场）以及几何测量（PCA 主轴、Hausdorff 距离）。
 */
package com.bingbaihanji.fxgl3d.method.geometry;
```

- [ ] **Step 3: method/registration/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration/package-info.java
/**
 * 点云配准与位姿图优化。
 *
 * <p>包含刚性配准（点到点 ICP、点到面 ICP、快速全局配准 FGR）、
 * 位姿图 SLAM 优化以及鲁棒核函数（Tukey biweight）。
 */
package com.bingbaihanji.fxgl3d.method.registration;
```

- [ ] **Step 4: method/feature/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature/package-info.java
/**
 * 特征描述子、法线估计与曲率计算。
 *
 * <p>包含法线估计（PCA + 逆幂迭代）、FPFH 特征描述子（33 维）、
 * 离散曲率（均值曲率 H、高斯曲率 K、主曲率）以及 ISS 关键点检测。
 */
package com.bingbaihanji.fxgl3d.method.feature;
```

- [ ] **Step 5: method/cloud/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/cloud/package-info.java
/**
 * 点云预处理与操作。
 *
 * <p>包含点云清洗（去重、离群点移除、合并）、降采样（泊松磁盘、体素网格、随机）、
 * DBSCAN 密度聚类以及 RANSAC 平面检测（支持迭代多平面提取）。
 */
package com.bingbaihanji.fxgl3d.method.cloud;
```

- [ ] **Step 6: method/common/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/package-info.java
/**
 * 基础数据结构与数学工具。
 *
 * <p>包含 KD-Tree 空间索引（KNN + 半径搜索）、CSR 稀疏矩阵与共轭梯度求解器、
 * 以及切线向量计算工具（Lengyel-Gram-Schmidt 算法）。
 */
package com.bingbaihanji.fxgl3d.method.common;
```

- [ ] **Step 7: controller/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/controller/package-info.java
/**
 * UI 状态控制层，全部采用 Kotlin {@code object} 单例模式。
 *
 * <p>本层管理所有 UI 相关的状态：场景对象列表（SceneGraph）、相机状态（ArcballCamera）、
 * 选择/渲染调度（SceneManager）、Gizmo 交互（GizmoController）、
 * 动画播放（AnimationPlayer）、测量工具（MeasureManager）以及模型导入流程（ModelImporter）。
 *
 * <h3>状态同步机制</h3>
 * <ul>
 *   <li>渲染开关类配置 → JavaFX {@code Observable} 属性绑定</li>
 *   <li>业务事件 → {@code EventBus} 发布/订阅</li>
 *   <li>跨线程 GPU 任务 → {@code GlTaskQueue}</li>
 * </ul>
 *
 * <h3>依赖注入</h3>
 * 外部依赖（{@code LoaderRegistry}、{@code Renderer} 等）通过 {@code init()} 方法注入，
 * 内部状态由单例自行管理。
 */
package com.bingbaihanji.fxgl3d.controller;
```

- [ ] **Step 8: transformed/ 根包 package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/package-info.java
/**
 * 算法 ↔ 视图数据转换层。
 *
 * <p>负责 {@code method/}（算法层）与 {@code view/}（视图层）之间的双向数据转换。
 * 所有跨层通信的数据对象均在此定义，上层不直接引用算法层类型。
 *
 * <h3>子包结构</h3>
 * <ul>
 *   <li>{@code converter} — 算法结果 ↔ 视图数据的双向转换器</li>
 *   <li>{@code dto} — 跨层通信的数据传输对象</li>
 *   <li>{@code validator} — 算法参数校验</li>
 * </ul>
 */
package com.bingbaihanji.fxgl3d.transformed;
```

- [ ] **Step 9: transformed/converter/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/converter/package-info.java
/**
 * 算法结果与视图数据之间的双向转换器。
 *
 * <p>正向转换（method → view）：将算法产生的点云/网格数据转换为可渲染的 SceneObject。
 * 反向提取（view → method）：从 Gizmo 拖拽、框选等 UI 交互中提取算法所需参数。
 */
package com.bingbaihanji.fxgl3d.transformed.converter;
```

- [ ] **Step 10: transformed/dto/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/dto/package-info.java
/**
 * 跨层通信的数据传输对象（DTO）。
 *
 * <p>定义算法调用请求/响应、性能统计数据等跨层传递的纯数据结构。
 * DTO 不包含业务逻辑，仅用于数据携带。
 */
package com.bingbaihanji.fxgl3d.transformed.dto;
```

- [ ] **Step 11: transformed/validator/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/validator/package-info.java
/**
 * 算法参数校验。
 *
 * <p>对从 UI 传入算法的参数进行范围、类型、非空等校验，
 * 在参数到达算法层之前拦截非法输入。
 */
package com.bingbaihanji.fxgl3d.transformed.validator;
```

- [ ] **Step 12: view/ 根包 package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/package-info.java
/**
 * 视图层。
 *
 * <p>严格分为两个顶层隔离的子包：
 * <ul>
 *   <li>{@code view/ui} — JavaFX 用户界面控件（面板、菜单、工具栏、视口交互）</li>
 *   <li>{@code view/renderer} — OpenGL 渲染管线（渲染通道、后处理、视觉辅助）</li>
 * </ul>
 *
 * <h3>隔离规则</h3>
 * {@code view/ui/} 与 {@code view/renderer/} 禁止直接互相引用。
 * 跨域通信通过 {@code controller/} 或 {@code GlTaskQueue} 间接完成。
 */
package com.bingbaihanji.fxgl3d.view;
```

- [ ] **Step 13: view/ui/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/package-info.java
/**
 * JavaFX 用户界面控件。
 *
 * <p>包含主窗口布局、菜单栏、侧边面板、工具栏、视口交互（鼠标/键盘输入、右键菜单）
 * 以及 GPU 性能分析窗口。
 *
 * <p>本包仅依赖 {@code controller/} 单例和 {@code transformed/dto/}，
 * 不直接依赖 {@code method/} 或 {@code view/renderer/}。
 */
package com.bingbaihanji.fxgl3d.view.ui;
```

- [ ] **Step 14: view/renderer/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/package-info.java
/**
 * OpenGL 3.3 Core 渲染管线。
 *
 * <p>包含场景渲染入口（Renderer）、渲染通道（Geometry/PBR/Outline/Wireframe/Normal/Overlay）、
 * 后处理特效（SSAO/Bloom/FXAA/ACES/SSR）、着色器管理、光源管理、阴影映射（CSM）、
 * 天空盒、视锥体裁剪、遮挡剔除、LOD 选择以及视觉辅助组件（坐标轴、网格、Gizmo、轨迹球）。
 *
 * <p>本包仅依赖 {@code graphics/}（GPU 资源）和 {@code controller/} 的只读状态快照，
 * 不直接依赖 {@code method/} 或 {@code view/ui/}。
 */
package com.bingbaihanji.fxgl3d.view.renderer;
```

- [ ] **Step 15: view/ui/menu/ package-info.java**

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/menu/package-info.java
/** 主菜单栏（文件、视图、渲染、处理、测量）。 */
package com.bingbaihanji.fxgl3d.view.ui.menu;
```

- [ ] **Step 16: view/ui/panels/ + texture/ + viewport/ + toolbar/ + profiler/ package-info.java**

Write the following files in a single batch:

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/package-info.java
/** 侧边面板与对话框（场景树、属性、材质、光照、变换、动画、状态栏）。 */
package com.bingbaihanji.fxgl3d.view.ui.panels;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/texture/package-info.java
/** 纹理查看器（纹理列表、画布、信息面板、异步加载器）。 */
package com.bingbaihanji.fxgl3d.view.ui.panels.texture;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/viewport/package-info.java
/** 视口面板（GLCanvas、渲染循环、鼠标/键盘输入、右键菜单、HUD 叠加层）。 */
package com.bingbaihanji.fxgl3d.view.ui.viewport;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/toolbar/package-info.java
/** 快捷图标工具栏。 */
package com.bingbaihanji.fxgl3d.view.ui.toolbar;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/profiler/package-info.java
/** GPU 性能分析窗口（实时帧率/帧时间/绘制调用图表，GpuStatsEvent DTO 位于 transformed/dto/）。 */
package com.bingbaihanji.fxgl3d.view.ui.profiler;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/pass/package-info.java
/** 渲染通道（Geometry、PBR、Outline、Wireframe、Normal、Overlay）。 */
package com.bingbaihanji.fxgl3d.view.renderer.pass;
```

```java
// src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/post/package-info.java
/** 后处理特效（SSAO、Bloom、FXAA、ACES 色调映射、SSR）。 */
package com.bingbaihanji.fxgl3d.view.renderer.post;
```

- [ ] **Step 17: 编译验证 package-info.java 无语法错误**

```powershell
mvn compile -q
```

Expected: BUILD SUCCESS (package-info.java are valid Java files)

- [ ] **Step 18: Commit**

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/method/ src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/ src/main/kotlin/com/bingbaihanji/fxgl3d/view/ src/main/kotlin/com/bingbaihanji/fxgl3d/controller/
git commit -m "refactor: create directory structure and package-info.java for layered architecture

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 2: 算法层 — processing/ → method/ 迁移

### Task 2.1: 迁移 method/common/ (KdTree, SparseMatrix, TangentGenerator)

最低层依赖，被其他 method 子包依赖，先迁移。

**Files:**
- Move: `processing/KdTree.kt` → `method/common/KdTree.kt`
- Move: `processing/SparseMatrix.kt` → `method/common/SparseMatrix.kt`
- Move: `loader/internal/TangentGenerator.kt` → `method/common/TangentGenerator.kt`

- [ ] **Step 1: 移动文件并更新 package 声明**

For each file, use PowerShell to copy to new location, then update the `package` line.

```powershell
# Copy files to new locations
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/processing/KdTree.kt src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/KdTree.kt
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/processing/SparseMatrix.kt src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/SparseMatrix.kt
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/TangentGenerator.kt src/main/kotlin/com/bingbaihanji/fxgl3d/method/common/TangentGenerator.kt
```

- [ ] **Step 2: 更新 KdTree.kt 的 package 声明**

Read `method/common/KdTree.kt` and change:
```kotlin
package com.bingbaihanji.fxgl3d.processing
```
to:
```kotlin
package com.bingbaihanji.fxgl3d.method.common
```

Also update its internal import if it references other processing/ classes. KdTree imports `org.joml.Vector3f` and `kotlin.math.*` — no internal imports to change.

- [ ] **Step 3: 更新 SparseMatrix.kt 的 package 声明**

Change `package com.bingbaihanji.fxgl3d.processing` → `package com.bingbaihanji.fxgl3d.method.common`

- [ ] **Step 4: 更新 TangentGenerator.kt 的 package 声明**

Change `package com.bingbaihanji.fxgl3d.loader.internal` → `package com.bingbaihanji.fxgl3d.method.common`

Check if TangentGenerator has internal imports — it imports model types (Vertex, Mesh, Model) which stay in model/ — no changes needed.

- [ ] **Step 5: 全局替换 import 引用 — KdTree**

Search all Kotlin files for `import com.bingbaihanji.fxgl3d.processing.KdTree` and replace with `import com.bingbaihanji.fxgl3d.method.common.KdTree`

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    (Get-Content $_.FullName -Raw) -replace 'import com\.bingbaihanji\.fxgl3d\.processing\.KdTree', 'import com.bingbaihanji.fxgl3d.method.common.KdTree' | Set-Content $_.FullName -NoNewline
}
```

- [ ] **Step 6: 全局替换 import 引用 — SparseMatrix**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    (Get-Content $_.FullName -Raw) -replace 'import com\.bingbaihanji\.fxgl3d\.processing\.SparseMatrix', 'import com.bingbaihanji.fxgl3d.method.common.SparseMatrix' | Set-Content $_.FullName -NoNewline
}
```

- [ ] **Step 7: 全局替换 import 引用 — TangentGenerator**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    (Get-Content $_.FullName -Raw) -replace 'import com\.bingbaihanji\.fxgl3d\.loader\.internal\.TangentGenerator', 'import com.bingbaihanji.fxgl3d.method.common.TangentGenerator' | Set-Content $_.FullName -NoNewline
}
```

- [ ] **Step 8: 删除旧文件**

```powershell
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/processing/KdTree.kt
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/processing/SparseMatrix.kt
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/loader/internal/TangentGenerator.kt
```

- [ ] **Step 9: 编译验证**

```powershell
mvn compile -q
```

Expected: BUILD SUCCESS

- [ ] **Step 10: Commit**

```bash
git add -A && git commit -m "refactor: migrate KdTree, SparseMatrix, TangentGenerator to method/common

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 2.2: 迁移 method/geometry/ (13 文件 + LODGenerator)

- [ ] **Step 1: 复制文件并更新 package**

```powershell
$sources = @(
    'BallPivoting', 'PoissonReconstruction', 'MarchingCubes', 'QuickHull',
    'MLSProjection', 'LaplacianDeformation', 'MeshSimplification', 'MeshSmoothing',
    'LoopSubdivision', 'HarmonicField', 'ConnectedComponents', 'GeometricMeasures',
    'HausdorffDistance'
)
foreach ($f in $sources) {
    Copy-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt" "src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/${f}.kt"
}
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/loader/LODGenerator.kt src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/LODGenerator.kt
```

- [ ] **Step 2: 更新每个 geometry/ 文件的 package 声明**

For each file, change `package com.bingbaihanji.fxgl3d.processing` → `package com.bingbaihanji.fxgl3d.method.geometry`.
For LODGenerator, change `package com.bingbaihanji.fxgl3d.loader` → `package com.bingbaihanji.fxgl3d.method.geometry`.

Run a bulk regex replace on the copied files:

```powershell
Get-ChildItem -Path src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/ -Filter *.kt | ForEach-Object {
    $content = Get-Content $_.FullName -Raw
    $content = $content -replace '^package com\.bingbaihanji\.fxgl3d\.processing', 'package com.bingbaihanji.fxgl3d.method.geometry'
    $content = $content -replace '^package com\.bingbaihanji\.fxgl3d\.loader', 'package com.bingbaihanji.fxgl3d.method.geometry'
    Set-Content $_.FullName -Value $content -NoNewline
}
```

- [ ] **Step 3: 修复 method/geometry/ 文件内部的跨子包 import**

Files in method/geometry/ that import other processing/ classes (e.g., BallPivoting imports KdTree) need their internal imports updated. The global search-replace in step 5 will handle this.

- [ ] **Step 4: 全局替换所有旧 import 路径**

The old import pattern `com.bingbaihanji.fxgl3d.processing.Xxx` maps to various `method/*` subpackages. Run targeted replacements for each file:

```powershell
# Bulk replace all processing/* imports → method/geometry/* for the geometry files
$geometryFiles = @('BallPivoting', 'PoissonReconstruction', 'MarchingCubes', 'QuickHull',
    'MLSProjection', 'LaplacianDeformation', 'MeshSimplification', 'MeshSmoothing',
    'LoopSubdivision', 'HarmonicField', 'ConnectedComponents', 'GeometricMeasures',
    'HausdorffDistance')
foreach ($f in $geometryFiles) {
    $pattern = "import com\.bingbaihanji\.fxgl3d\.processing\.${f}"
    $replacement = "import com.bingbaihanji.fxgl3d.method.geometry.${f}"
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $pattern, $replacement | Set-Content $_.FullName -NoNewline
    }
}

# LODGenerator
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    (Get-Content $_.FullName -Raw) -replace 'import com\.bingbaihanji\.fxgl3d\.loader\.LODGenerator', 'import com.bingbaihanji.fxgl3d.method.geometry.LODGenerator' | Set-Content $_.FullName -NoNewline
}
```

- [ ] **Step 5: 删除旧文件**

```powershell
foreach ($f in $geometryFiles) {
    Remove-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt"
}
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/loader/LODGenerator.kt
```

- [ ] **Step 6: 编译验证**

```powershell
mvn compile -q
```

Expected: BUILD SUCCESS. If errors, check for missed import updates and fix.

- [ ] **Step 7: Commit**

```bash
git add -A && git commit -m "refactor: migrate geometry algorithms to method/geometry

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 2.3: 迁移 method/registration/ (5 文件)

- [ ] **Step 1: 复制并更新 package 声明**

```powershell
$files = @('ICPAlign', 'IcpPlane', 'FastGlobalRegistration', 'PoseGraph', 'RobustKernels')
foreach ($f in $files) {
    Copy-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt" "src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration/${f}.kt"
    $content = Get-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration/${f}.kt" -Raw
    $content = $content -replace '^package com\.bingbaihanji\.fxgl3d\.processing', 'package com.bingbaihanji.fxgl3d.method.registration'
    Set-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration/${f}.kt" -Value $content -NoNewline
}
```

- [ ] **Step 2: 全局替换 import 引用**

```powershell
foreach ($f in $files) {
    $pattern = "import com\.bingbaihanji\.fxgl3d\.processing\.${f}"
    $replacement = "import com.bingbaihanji.fxgl3d.method.registration.${f}"
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $pattern, $replacement | Set-Content $_.FullName -NoNewline
    }
}
```

- [ ] **Step 3: 删除旧文件并编译验证**

```powershell
foreach ($f in $files) { Remove-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt" }
mvn compile -q
```

- [ ] **Step 4: Commit**

```bash
git add -A && git commit -m "refactor: migrate registration algorithms to method/registration

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 2.4: 迁移 method/feature/ (4 文件)

- [ ] **Step 1: 复制、更新 package、替换 import、删除旧文件**

Same pattern:

```powershell
$files = @('PointCloudNormals', 'FpfhFeature', 'CurvatureEstimation', 'IssKeypoints')
foreach ($f in $files) {
    Copy-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt" "src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature/${f}.kt"
    $content = Get-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature/${f}.kt" -Raw
    $content = $content -replace '^package com\.bingbaihanji\.fxgl3d\.processing', 'package com.bingbaihanji.fxgl3d.method.feature'
    Set-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature/${f}.kt" -Value $content -NoNewline
    $pattern = "import com\.bingbaihanji\.fxgl3d\.processing\.${f}"
    $replacement = "import com.bingbaihanji.fxgl3d.method.feature.${f}"
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $pattern, $replacement | Set-Content $_.FullName -NoNewline
    }
    Remove-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt"
}
mvn compile -q
```

- [ ] **Step 2: Commit**

```bash
git add -A && git commit -m "refactor: migrate feature algorithms to method/feature

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 2.5: 迁移 method/cloud/ (4 文件)

- [ ] **Step 1: 复制、更新 package、替换 import、删除旧文件**

```powershell
$files = @('CloudCleaning', 'CloudSampling', 'CloudClustering', 'RansacPlane')
foreach ($f in $files) {
    Copy-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt" "src/main/kotlin/com/bingbaihanji/fxgl3d/method/cloud/${f}.kt"
    $content = Get-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/cloud/${f}.kt" -Raw
    $content = $content -replace '^package com\.bingbaihanji\.fxgl3d\.processing', 'package com.bingbaihanji.fxgl3d.method.cloud'
    Set-Content "src/main/kotlin/com/bingbaihanji/fxgl3d/method/cloud/${f}.kt" -Value $content -NoNewline
    $pattern = "import com\.bingbaihanji\.fxgl3d\.processing\.${f}"
    $replacement = "import com.bingbaihanji.fxgl3d.method.cloud.${f}"
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $pattern, $replacement | Set-Content $_.FullName -NoNewline
    }
    Remove-Item "src/main/kotlin/com/bingbaihanji/fxgl3d/processing/${f}.kt"
}
mvn compile -q
```

- [ ] **Step 2: Commit**

```bash
git add -A && git commit -m "refactor: migrate cloud algorithms to method/cloud

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 2.6: 清理空的 processing/ 目录

- [ ] **Step 1: 验证 processing/ 已空并删除**

```powershell
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/processing/
# 应无输出（目录为空）
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/processing/ -Force
```

- [ ] **Step 2: Commit**

```bash
git add -A && git commit -m "refactor: remove empty processing/ directory

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 3: 稀疏包合并 → model/

### Task 3.1: 合并 AnimationClip, SkinningData, Measurement → model/

**Files:**
- Move: `animation/AnimationClip.kt` → `model/AnimationClip.kt`
- Move: `animation/SkinningData.kt` → `model/SkinningData.kt`
- Move: `measure/Measurement.kt` → `model/Measurement.kt`

- [ ] **Step 1: 移动并更新 package**

```powershell
# AnimationClip
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationClip.kt src/main/kotlin/com/bingbaihanji/fxgl3d/model/AnimationClip.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/AnimationClip.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.animation', 'package com.bingbaihanji.fxgl3d.model'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/AnimationClip.kt -Value $c -NoNewline

# SkinningData
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/animation/SkinningData.kt src/main/kotlin/com/bingbaihanji/fxgl3d/model/SkinningData.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/SkinningData.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.animation', 'package com.bingbaihanji.fxgl3d.model'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/SkinningData.kt -Value $c -NoNewline

# Measurement
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/measure/Measurement.kt src/main/kotlin/com/bingbaihanji/fxgl3d/model/Measurement.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/Measurement.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.measure', 'package com.bingbaihanji.fxgl3d.model'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/model/Measurement.kt -Value $c -NoNewline
```

- [ ] **Step 2: 全局替换 import 引用**

```powershell
$moves = @{
    'com\.bingbaihanji\.fxgl3d\.animation\.AnimationClip' = 'com.bingbaihanji.fxgl3d.model.AnimationClip'
    'com\.bingbaihanji\.fxgl3d\.animation\.SkinningData' = 'com.bingbaihanji.fxgl3d.model.SkinningData'
    'com\.bingbaihanji\.fxgl3d\.measure\.Measurement' = 'com.bingbaihanji.fxgl3d.model.Measurement'
}
foreach ($old in $moves.Keys) {
    $new = $moves[$old]
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $old, $new | Set-Content $_.FullName -NoNewline
    }
}
```

- [ ] **Step 3: 删除旧文件并编译验证**

```powershell
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/animation/AnimationClip.kt
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/animation/SkinningData.kt
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/measure/Measurement.kt
mvn compile -q
```

- [ ] **Step 4: Commit**

```bash
git add -A && git commit -m "refactor: merge AnimationClip, SkinningData, Measurement into model/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 4: 控制层 — controller/ 迁移 + 单例改造

### Task 4.1: 迁移 SceneObject 和 Projection (不改单例，保持 class)

These two are data/enum types, not controllers. Move them first.

- [ ] **Step 1: 移动 SceneObject**

```powershell
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt src/main/kotlin/com/bingbaihanji/fxgl3d/controller/SceneObject.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/controller/SceneObject.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.scene', 'package com.bingbaihanji.fxgl3d.controller'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/controller/SceneObject.kt -Value $c -NoNewline
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneObject.kt
```

- [ ] **Step 2: 移动 Projection**

```powershell
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/camera/Projection.kt src/main/kotlin/com/bingbaihanji/fxgl3d/controller/Projection.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/controller/Projection.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.camera', 'package com.bingbaihanji.fxgl3d.controller'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/controller/Projection.kt -Value $c -NoNewline
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/camera/Projection.kt
```

- [ ] **Step 3: 全局替换 import 引用**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.scene\.SceneObject', 'import com.bingbaihanji.fxgl3d.controller.SceneObject'
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.camera\.Projection', 'import com.bingbaihanji.fxgl3d.controller.Projection'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 4: 编译验证并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "refactor: move SceneObject and Projection to controller/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 4.2: SceneGraph 迁移 + 单例化

**Files:** Move `scene/SceneGraph.kt` → `controller/SceneGraph.kt`, convert `class` → `object`

- [ ] **Step 1: 读取当前 SceneGraph.kt 代码** (Read the file first to understand its structure)

SceneGraph is currently a `class SceneGraph` with constructor. Read it to understand its fields and methods.

- [ ] **Step 2: 写新的单例版 SceneGraph.kt**

After reading the file, create the singleton version at the new location. The key changes:
- `class SceneGraph {` → `object SceneGraph {`
- Remove constructor, use `init {}` if needed
- `private val objects` stays as-is
- `private val lock = ReentrantReadWriteLock()` stays

```kotlin
package com.bingbaihanji.fxgl3d.controller

import com.bingbaihanji.fxgl3d.model.Transform
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * 线程安全场景图，管理 [SceneObject] 列表及其层级关系。
 *
 * 使用读写锁保护对象列表：读（遍历渲染）并发，写（增删改）互斥。
 */
object SceneGraph {
    private val objects = mutableListOf<SceneObject>()
    private val lock = ReentrantReadWriteLock()

    val allObjects: List<SceneObject>
        get() = lock.read { objects.toList() }

    val count: Int
        get() = lock.read { objects.size }

    fun add(obj: SceneObject) = lock.write { objects.add(obj) }
    fun remove(obj: SceneObject) = lock.write { objects.remove(obj) }
    fun clear() = lock.write { objects.clear() }

    fun getVisibleObjects(): List<SceneObject> = lock.read {
        objects.filter { it.visible }
    }

    fun findByName(name: String): SceneObject? = lock.read {
        objects.find { it.name == name }
    }
}
```

Note: Read the actual SceneGraph.kt first to preserve all methods. The above is the structural template.

- [ ] **Step 3: 删除旧文件**

```powershell
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/SceneGraph.kt
```

- [ ] **Step 4: 全局替换 import + 调用点**

SceneGraph 的调用者从 `val graph = SceneGraph()` 或 `sceneGraph.xxx` 改为直接 `SceneGraph.xxx`。

Search for `SceneGraph(` (constructor calls) and remove them. Also update imports:

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.scene\.SceneGraph', 'import com.bingbaihanji.fxgl3d.controller.SceneGraph'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 5: 编译验证**

```powershell
mvn compile -q
```

Fix any compilation errors (constructor call sites, missing method signatures).

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "refactor: convert SceneGraph to singleton, move to controller/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 4.3: ArcballCamera 迁移 + 单例化

**Files:** Move `camera/ArcballCamera.kt` → `controller/ArcballCamera.kt`, convert to `object`

- [ ] **Step 1: 读取当前 ArcballCamera.kt**

ArcballCamera is currently a class with constructor params (viewport dimensions). For singleton, use `init(width, height)` pattern.

- [ ] **Step 2: 写单例版**

```kotlin
object ArcballCamera {
    // all state fields go here (was constructor params → mutable properties)
    var width: Float = 1280f; private set
    var height: Float = 800f; private set
    // ... rotation, target, distance, etc.

    fun init(width: Float, height: Float) {
        this.width = width
        this.height = height
    }

    fun resize(width: Float, height: Float) {
        this.width = width
        this.height = height
    }

    // ... viewMatrix, projectionMatrix, rotate, pan, zoom methods
}
```

- [ ] **Step 3: 更新所有调用点 + 删除旧文件 + 编译**

Update imports, remove constructor calls (`ArcballCamera(...)` → configure via `ArcballCamera.init(...)` or direct property access).

- [ ] **Step 4: Commit**

```bash
git add -A && git commit -m "refactor: convert ArcballCamera to singleton, move to controller/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 4.4: GizmoController 迁移 + 单例化

- [ ] **Step 1: 移动、单例化、更新调用点、编译、Commit**

Same pattern as above. GizmoController has a dependency on SceneManager — since both are singletons, remove the constructor injection.

### Task 4.5: AnimationPlayer 迁移 + 单例化

- [ ] **Step 1: 移动、单例化、更新调用点、编译、Commit**

AnimationPlayer is currently a class. Convert to `object`.

### Task 4.6: MeasureManager 迁移 + 单例化

- [ ] **Step 1: 移动、单例化、更新调用点、编译、Commit**

### Task 4.7: ModelImporter 迁移 + 单例化

- [ ] **Step 1: 移动、单例化、更新调用点、编译、Commit**

### Task 4.8: SceneManager 迁移 + 单例化（核心 + 最复杂）

This is the most impactful singleton conversion. SceneManager is the central orchestrator.

- [ ] **Step 1: 读取当前 SceneManager.kt 分析结构**

Read the file. Identify:
- All constructor parameters → become `init()` params or internal state
- All `@Volatile` fields → keep
- All method signatures → preserve

- [ ] **Step 2: 写单例版**

```kotlin
object SceneManager : Disposable {
    // Dependencies (via init)
    private lateinit var registry: LoaderRegistry
    private var renderer: Renderer? = null
    private var initialized = false

    // Internal state
    private val executor = Executors.newFixedThreadPool(...)
    private var selectedObject: SceneObject? = null
    // ... all other fields

    fun init(registry: LoaderRegistry, renderer: Renderer) {
        if (initialized) return
        this.registry = registry
        this.renderer = renderer
        initialized = true
    }

    // ... all methods preserved
    override fun dispose() { /* cleanup */ }
}
```

- [ ] **Step 3: 更新 App.kt 和 MainWindow.kt 的初始化代码**

In `App.kt`, instead of `val sceneManager = SceneManager(...)`:
```kotlin
SceneManager.init(registry, renderer)
```

- [ ] **Step 4: 全局替换 import + 编译**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.scene\.SceneManager', 'import com.bingbaihanji.fxgl3d.controller.SceneManager'
    Set-Content $_.FullName -Value $c -NoNewline
}
mvn compile -q
```

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "refactor: convert SceneManager to singleton, move to controller/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 4.9: 清理空目录 (scene/ 中已移走的文件, animation/, camera/, measure/)

- [ ] **Step 1: 删除空文件残留**

```powershell
# Remove empty animation/ (AnimationPlayer + AnimationClip + SkinningData all moved)
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/animation/ -Recurse -Force -ErrorAction SilentlyContinue
# Remove empty camera/ (ArcballCamera + Projection both moved)
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/camera/ -Recurse -Force -ErrorAction SilentlyContinue
# Remove empty measure/ (Measurement + MeasureManager + MeasureRenderer all moved)
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/measure/ -Recurse -Force -ErrorAction SilentlyContinue
# Remove moved scene/ files (only ProjectFile.kt remains in scene/project/)
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/AxisHelper.kt -Force -ErrorAction SilentlyContinue
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/GridHelper.kt -Force -ErrorAction SilentlyContinue
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/TrackballSphere.kt -Force -ErrorAction SilentlyContinue
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/GizmoController.kt -Force -ErrorAction SilentlyContinue
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/ModelImporter.kt -Force -ErrorAction SilentlyContinue
```

- [ ] **Step 2: 编译验证**

```powershell
mvn compile -q
```

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "refactor: remove empty animation/, camera/, measure/ directories

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 5: 转换层 — transformed/ 新建文件

### Task 5.1: 迁移 GpuStatsEvent → transformed/dto/

- [ ] **Step 1: 移动文件**

```powershell
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/profiler/GpuStatsEvent.kt src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/dto/GpuStatsEvent.kt
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/dto/GpuStatsEvent.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.profiler', 'package com.bingbaihanji.fxgl3d.transformed.dto'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/dto/GpuStatsEvent.kt -Value $c -NoNewline
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/profiler/GpuStatsEvent.kt
```

- [ ] **Step 2: 全局替换 import**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    (Get-Content $_.FullName -Raw) -replace 'import com\.bingbaihanji\.fxgl3d\.ui\.profiler\.GpuStatsEvent', 'import com.bingbaihanji.fxgl3d.transformed.dto.GpuStatsEvent' | Set-Content $_.FullName -NoNewline
}
```

- [ ] **Step 3: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "refactor: move GpuStatsEvent to transformed/dto/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 5.2: 创建 ProcessingRequest DTO

**Files:** Create `transformed/dto/ProcessingRequest.kt`

- [ ] **Step 1: Write ProcessingRequest.kt**

```kotlin
package com.bingbaihanji.fxgl3d.transformed.dto

/**
 * 算法调用请求 DTO。
 *
 * @property algorithm 算法标识（如 "ball_pivoting", "icp_align"）
 * @property parameters 算法参数键值对
 * @property sourceObjectNames 输入数据来源的场景对象名称列表
 */
data class ProcessingRequest(
    val algorithm: String,
    val parameters: Map<String, Any> = emptyMap(),
    val sourceObjectNames: List<String> = emptyList(),
)
```

### Task 5.3: 创建 ProcessingResult DTO

**Files:** Create `transformed/dto/ProcessingResult.kt`

- [ ] **Step 1: Write ProcessingResult.kt**

```kotlin
package com.bingbaihanji.fxgl3d.transformed.dto

/**
 * 算法返回结果 DTO。
 *
 * @property success 是否执行成功
 * @property message 结果描述或错误信息
 * @property outputModelNames 输出模型在场景中的名称列表（供 UI 展示）
 */
data class ProcessingResult(
    val success: Boolean,
    val message: String = "",
    val outputModelNames: List<String> = emptyList(),
)
```

### Task 5.4: 创建 AlgorithmParams 校验器

**Files:** Create `transformed/validator/AlgorithmParams.kt`

- [ ] **Step 1: Write AlgorithmParams.kt**

```kotlin
package com.bingbaihanji.fxgl3d.transformed.validator

/**
 * 算法参数校验工具。
 *
 * 在 UI 传入的参数到达算法层之前进行范围/类型/非空校验。
 */
object AlgorithmParams {

    /**
     * 校验正浮点数参数。
     * @throws IllegalArgumentException 如果值无效
     */
    fun requirePositive(value: Double, name: String) {
        require(value > 0.0) { "$name 必须为正数，当前值: $value" }
    }

    /** 校验非负整数参数 */
    fun requireNonNegative(value: Int, name: String) {
        require(value >= 0) { "$name 不能为负数，当前值: $value" }
    }

    /** 校验球半径（用于 Ball Pivoting 等） */
    fun requireBallRadius(radius: Double) {
        requirePositive(radius, "球半径")
        require(radius <= 100.0) { "球半径过大: $radius (最大 100.0)" }
    }
}
```

### Task 5.5: 创建转换器骨架

**Files:** Create placeholder files for converter classes (will be filled in later as needed)

- [ ] **Step 1: Write MeshConverter.kt (skeleton)**

```kotlin
package com.bingbaihanji.fxgl3d.transformed.converter

import com.bingbaihanji.fxgl3d.controller.SceneObject
import com.bingbaihanji.fxgl3d.model.Model

/** 处理结果 (Model) → SceneObject 转换器 */
object MeshConverter {
    fun toSceneObject(model: Model, name: String): SceneObject {
        val obj = SceneObject(name, model)
        obj.prepareGPUData()
        return obj
    }
}
```

- [ ] **Step 2: Write PointCloudConverter.kt (skeleton)**

```kotlin
package com.bingbaihanji.fxgl3d.transformed.converter

/** 点云算法结果 → 可视化几何转换器（预留） */
object PointCloudConverter
```

- [ ] **Step 3: Write NormalVisualizer.kt (skeleton), CurvatureHeatmap.kt (skeleton), SelectionExtractor.kt (skeleton), CropRegionExtractor.kt (skeleton)**

Same pattern — `object` with empty body for now.

- [ ] **Step 4: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/
git commit -m "refactor: create transformed/ layer — DTOs, validators, converter skeletons

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 6: 视图层 — view/renderer/ 迁移

### Task 6.1: 迁移 Scene 视觉辅助 → view/renderer/

**Files:** Move AxisHelper, GridHelper, TrackballSphere, MeasureRenderer

- [ ] **Step 1: 移动 AxisHelper**

```powershell
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/scene/AxisHelper.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/AxisHelper.kt -ErrorAction SilentlyContinue
$c = Get-Content src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/AxisHelper.kt -Raw
$c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.scene', 'package com.bingbaihanji.fxgl3d.view.renderer'
Set-Content src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/AxisHelper.kt -Value $c -NoNewline
```

- [ ] **Step 2: 同样移动 GridHelper, TrackballSphere, MeasureRenderer**

Same pattern for each.

- [ ] **Step 3: 全局替换 import**

```powershell
$moves = @{
    'com\.bingbaihanji\.fxgl3d\.scene\.AxisHelper' = 'com.bingbaihanji.fxgl3d.view.renderer.AxisHelper'
    'com\.bingbaihanji\.fxgl3d\.scene\.GridHelper' = 'com.bingbaihanji.fxgl3d.view.renderer.GridHelper'
    'com\.bingbaihanji\.fxgl3d\.scene\.TrackballSphere' = 'com.bingbaihanji.fxgl3d.view.renderer.TrackballSphere'
    'com\.bingbaihanji\.fxgl3d\.measure\.MeasureRenderer' = 'com.bingbaihanji.fxgl3d.view.renderer.MeasureRenderer'
}
foreach ($old in $moves.Keys) {
    Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
        (Get-Content $_.FullName -Raw) -replace $old, $moves[$old] | Set-Content $_.FullName -NoNewline
    }
}
```

- [ ] **Step 4: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "refactor: move scene visual helpers to view/renderer/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 6.2: 迁移整个 renderer/ → view/renderer/

This is the largest single move — 25 files from `renderer/` to `view/renderer/`.

- [ ] **Step 1: 复制全部 renderer/ 文件**

```powershell
# Top-level renderer files
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/*.kt | ForEach-Object {
    Copy-Item $_.FullName "src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/$($_.Name)"
}
# pass/ subdirectory
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/pass/*.kt | ForEach-Object {
    Copy-Item $_.FullName "src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/pass/$($_.Name)"
}
# post/ subdirectory
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/post/*.kt | ForEach-Object {
    Copy-Item $_.FullName "src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/post/$($_.Name)"
}
```

- [ ] **Step 2: 批量更新 package 声明**

```powershell
# view/renderer/ root files: renderer → view.renderer
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.renderer\b', 'package com.bingbaihanji.fxgl3d.view.renderer'
    Set-Content $_.FullName -Value $c -NoNewline
}
# pass/ files: renderer.pass → view.renderer.pass
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/pass/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.renderer\.pass', 'package com.bingbaihanji.fxgl3d.view.renderer.pass'
    Set-Content $_.FullName -Value $c -NoNewline
}
# post/ files: renderer.post → view.renderer.post
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/post/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.renderer\.post', 'package com.bingbaihanji.fxgl3d.view.renderer.post'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 3: 全局替换 import 引用**

The old package `com.bingbaihanji.fxgl3d.renderer` → `com.bingbaihanji.fxgl3d.view.renderer`. This is a single regex:

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.renderer\.', 'import com.bingbaihanji.fxgl3d.view.renderer.'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 4: 删除旧 renderer/ 目录**

```powershell
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/renderer/ -Recurse -Force
```

- [ ] **Step 5: 编译验证**

```powershell
mvn compile -q
```

Expected: BUILD SUCCESS. May need manual fixes for any missed references.

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "refactor: migrate entire renderer/ to view/renderer/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 7: 视图层 — view/ui/ 迁移

### Task 7.1: 迁移整个 ui/ → view/ui/

Same pattern as Phase 6.

- [ ] **Step 1: 复制全部 ui/ 文件到 view/ui/**

```powershell
# Top-level UI files
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/ui/*.kt | ForEach-Object {
    Copy-Item $_.FullName "src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/$($_.Name)"
}
# Subdirectories
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/menu/*.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/menu/ -Force
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/*.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/ -Force
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/panels/texture/*.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/texture/ -Force
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/profiler/GPUProfiler.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/profiler/ -Force
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/toolbar/*.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/toolbar/ -Force
Copy-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/viewport/*.kt src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/viewport/ -Force
```

- [ ] **Step 2: 批量更新 package 声明**

```powershell
# view/ui/ root
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\b', 'package com.bingbaihanji.fxgl3d.view.ui'
    Set-Content $_.FullName -Value $c -NoNewline
}
# subdirectories
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/menu/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.menu', 'package com.bingbaihanji.fxgl3d.view.ui.menu'
    Set-Content $_.FullName -Value $c -NoNewline
}
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.panels\b', 'package com.bingbaihanji.fxgl3d.view.ui.panels'
    Set-Content $_.FullName -Value $c -NoNewline
}
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/panels/texture/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.panels\.texture', 'package com.bingbaihanji.fxgl3d.view.ui.panels.texture'
    Set-Content $_.FullName -Value $c -NoNewline
}
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/profiler/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.profiler', 'package com.bingbaihanji.fxgl3d.view.ui.profiler'
    Set-Content $_.FullName -Value $c -NoNewline
}
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/toolbar/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.toolbar', 'package com.bingbaihanji.fxgl3d.view.ui.toolbar'
    Set-Content $_.FullName -Value $c -NoNewline
}
Get-ChildItem src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/viewport/*.kt | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace '^package com\.bingbaihanji\.fxgl3d\.ui\.viewport', 'package com.bingbaihanji.fxgl3d.view.ui.viewport'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 3: 全局替换 import 引用**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.ui\.', 'import com.bingbaihanji.fxgl3d.view.ui.'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 4: 删除旧 ui/ 目录**

```powershell
Remove-Item src/main/kotlin/com/bingbaihanji/fxgl3d/ui/ -Recurse -Force
```

- [ ] **Step 5: 编译验证**

```powershell
mvn compile -q
```

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "refactor: migrate entire ui/ to view/ui/

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 8: 更新入口点 App.kt

### Task 8.1: 更新 App.kt 的 import

- [ ] **Step 1: Read current App.kt and update**

Change `import com.bingbaihanji.fxgl3d.ui.MainWindow` → `import com.bingbaihanji.fxgl3d.view.ui.MainWindow`

- [ ] **Step 2: 更新 MainWindow.kt 中所有跨层 import**

MainWindow previously created `SceneManager(loaderRegistry, renderer, ...)`. Now:
```kotlin
SceneManager.init(registry, renderer)
```

Also update MainWindow's internal imports since it now lives at `view.ui.MainWindow`.

- [ ] **Step 3: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "refactor: update App.kt and MainWindow for new package structure

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 9: 更新测试文件

### Task 9.1: 更新所有测试文件的 import

Tests import processing/, loader/, model/, scene/ classes that have moved.

- [ ] **Step 1: 更新测试 import — processing → method**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/test/ | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    # processing → method subpackages
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.processing\.QuickHull', 'import com.bingbaihanji.fxgl3d.method.geometry.QuickHull'
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.processing\.SparseMatrix', 'import com.bingbaihanji.fxgl3d.method.common.SparseMatrix'
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.processing\.PoissonReconstruction', 'import com.bingbaihanji.fxgl3d.method.geometry.PoissonReconstruction'
    # scene/project → same
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.scene\.project', 'import com.bingbaihanji.fxgl3d.scene.project'
    # TangentGenerator → method/common
    $c = $c -replace 'import com\.bingbaihanji\.fxgl3d\.loader\.internal\.TangentGenerator', 'import com.bingbaihanji.fxgl3d.method.common.TangentGenerator'
    Set-Content $_.FullName -Value $c -NoNewline
}
```

- [ ] **Step 2: 运行测试验证**

```powershell
mvn test
```

Expected: BUILD SUCCESS, all tests pass.

- [ ] **Step 3: Commit**

```bash
git add -A && git commit -m "refactor: update test imports for new package structure

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 10: 状态同步 — Observable 属性绑定

### Task 10.1: Config 中渲染开关改为 JavaFX Observable 属性

**Files:** Modify `util/Config.kt`

- [ ] **Step 1: 读取当前 Config.kt**

Read the current Config structure to understand RenderConfig fields.

- [ ] **Step 2: 添加 Observable 属性**

For each boolean toggle (wireframe, normals, PBR, SSAO, bloom, fxaa, tonemap, etc.), add corresponding `SimpleBooleanProperty`:

```kotlin
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleDoubleProperty

class RenderConfig {
    // Existing @Volatile fields keep for render thread snapshot
    @Volatile var wireframeEnabled: Boolean = false

    // New: JavaFX Observable for UI binding
    val wireframeEnabledProperty = SimpleBooleanProperty(false)

    // Sync: when property changes, update volatile
    init {
        wireframeEnabledProperty.addListener { _, _, newVal ->
            wireframeEnabled = newVal
        }
    }
}
```

Repeat for: `normalEnabled`, `pbrEnabled`, `ssaoEnabled`, `bloomEnabled`, `fxaaEnabled`, `tonemapEnabled`, `gridEnabled`, `axisEnabled`, `boundingBoxEnabled`.

- [ ] **Step 3: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "feat: add Observable properties to Config for UI state sync

Co-Authored-By: Claude <noreply@anthropic.com>"
```

### Task 10.2: 更新右键菜单和设置菜单绑定

**Files:** Modify `view/ui/viewport/ViewportContextMenu.kt` and `view/ui/menu/MainMenuBar.kt`

- [ ] **Step 1: 更新 ViewportContextMenu**

Replace direct config writes with Observable property sets:

```kotlin
// Before: Config.render.wireframeEnabled = true
// After:
Config.render.wireframeEnabledProperty.set(true)
```

- [ ] **Step 2: 更新 MainMenuBar**

Menu checkboxes use `selectedProperty().bindBidirectional()`:

```kotlin
wireframeMenuItem.selectedProperty().bindBidirectional(Config.render.wireframeEnabledProperty)
normalMenuItem.selectedProperty().bindBidirectional(Config.render.normalEnabledProperty)
// ... etc for all toggles
```

This ensures: right-click toggle → checkbox syncs. Menu toggle → renderer sees change.

- [ ] **Step 3: 编译并 Commit**

```powershell
mvn compile -q
```

```bash
git add -A && git commit -m "feat: bind UI menus to Config Observable properties for state sync

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## Phase 11: 最终验证

### Task 11.1: 完整编译 + 测试

- [ ] **Step 1: 清理构建**

```powershell
mvn clean compile -q
```

Expected: BUILD SUCCESS

- [ ] **Step 2: 运行全部测试**

```powershell
mvn test
```

Expected: BUILD SUCCESS, all tests pass

- [ ] **Step 3: 检查未清理的旧 import 残留**

```powershell
Get-ChildItem -Recurse -Filter *.kt -Path src/ | ForEach-Object {
    Select-String -Path $_.FullName -Pattern 'com\.bingbaihanji\.fxgl3d\.(processing|animation\.(?!null)|camera\.(?!null)|measure\.(?!null)|renderer\.(?!null)|scene\.(SceneManager|SceneGraph|SceneObject|GizmoController|ModelImporter|AxisHelper|GridHelper|TrackballSphere)|loader\.(LODGenerator|internal\.TangentGenerator))' | ForEach-Object {
        Write-Host "$($_.Path):$($_.LineNumber): $($_.Line)"
    }
}
```

Any output = stale import that needs fixing.

- [ ] **Step 4: 验证最终包结构**

```powershell
Get-ChildItem -Recurse -Directory -Path src/main/kotlin/com/bingbaihanji/fxgl3d/ | ForEach-Object { $_.FullName.Replace("$pwd\", "") }
```

Expected top-level packages: `controller/`, `graphics/`, `loader/`, `method/`, `model/`, `scene/` (only `project/` inside), `transformed/`, `util/`, `view/`

- [ ] **Step 5: Final commit**

```bash
git add -A && git commit -m "refactor: final verification — all imports clean, package structure correct

Co-Authored-By: Claude <noreply@anthropic.com>"
```

---

## 风险与回滚

- **Git 保护**：每个 Phase 独立 commit，出问题可 `git revert` 单个 commit
- **编译守护**：每个 Task 末尾编译验证，不累积错误
- **class 文件冲突**：如果新旧文件同时存在（copy 而非 move），注意删除旧文件
- **import 遗漏**：Phase 11 Step 3 的残留检查脚本可捕获
