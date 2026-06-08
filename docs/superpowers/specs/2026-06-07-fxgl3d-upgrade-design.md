# FXGL3D 升级方案设计文档

日期：2026-06-07 | 修订：v3 | 状态：已确认

## 概述

FXGL3D 是基于 Kotlin + JavaFX + LWJGL + OpenGL 的 3D 模型查看器桌面应用。本方案聚焦**补齐基础交互体验**（对标 Blender/Maya 的查看与操作体验，不涉及建模），**修复关键渲染缺陷**，并新增**格式转换导出**和**点云曲面重建**能力。

复杂度过高、开发调试周期长的项目（CSM 级联阴影、实例化渲染）标记为延后。

### 设计原则

- **聚焦交互**：让用户能自然地操控 3D 场景，而非仅查看
- **利用既有资产**：优先补全已存在但未接入的代码（IBL 着色器、SSAO、TranslationGizmo、GizmoController）
- **单步可验证**：每个模块完成后立即可测试，不依赖后续模块
- **复杂项目降级**：CSM、实例化、GPU Profiling 标记延后，LOD 仅做简化版

---

## 第一期：基础设施 + 渲染修复 + 格式导出（9-14 周）

主题：先稳固地基，再补齐渲染，同时补齐格式导出能力。本期完成后，3D 画面品质显著提升，且支持模型格式互转。

### 1.1 JSON 库替换（1 周）★

**问题**：`ProjectFile.kt` 用手写 StringBuilder + Regex 构建和解析 JSON。

**方案**：
- 引入 `com.google.code.gson:gson:2.11.0`
- 替换 `ProjectFile.save()` / `load()` 为 Gson 序列化
- `ObjectData` 新增 `path` 字段（保存模型文件路径，当前缺失）
- 影响：仅 `ProjectFile.kt` + pom.xml

### 1.2 Logback 日志系统（1 周）★

**问题**：Logback 已声明为依赖但未使用，全项目 `println`。

**方案**：
- 创建 `logback.xml`（控制台 + 文件滚动日志，保留 7 天）
- 全局替换为 SLF4J Logger，级别：INFO（操作）/ WARN（纹理缺失）/ ERROR（异常）
- 影响：约 15 文件，机械替换

### 1.3 纹理加载分离（1 周）★

**问题**：`Texture.loadFromFile()` 在 `uploadToGPU()` 中调用，阻塞 GL 线程。

**方案**：
- `Texture` 新增 CPU 端解码方法，返回 `TextureData(ByteBuffer, w, h, channels)`
- `uploadToGPU()` 改为接收预解码的 `TextureData`，仅做 `glTexImage2D`
- `prepareGPUData()` 阶段完成纹理文件解码（可在后台线程执行）
- 影响：`SceneObject.kt`、`Texture.kt`

### 1.4 视锥剔除（1 周）★★

**问题**：所有 visible 对象都提交渲染。

**方案**：
- 新建 `FrustumCuller`：从 VP 矩阵提取 6 个平面，对每个对象的 AABB 做平面测试
- 在 `Renderer.render()` 中 `getVisibleObjects()` 后加一步 cull 过滤
- 影响：新建 `renderer/FrustumCuller.kt`，修改 `Renderer.kt`

### 1.5 IBL 管线完整化（2 周）★★

**问题**：irradianceMap / prefilterMap / brdfLUT 从未生成。所有 IBL 着色器（`equirect_to_cubemap`、`irradiance_convolution`、`prefilter`、`brdf_lut`）已就绪但从未调用。PBR 渲染缺少环境光照贡献。

**方案**：
- 在 `EnvironmentMap` 中新增 4 步生成管线：
  1. `equirect_to_cubemap`：equirect 2D → cubemap（6面 512×512）
  2. `irradiance_convolution`：cubemap → 漫反射 irradianceMap（32×32）
  3. `prefilter`：cubemap → 预过滤环境贴图（128×128，5级 mip）
  4. `brdf_lut`：生成 512×512 BRDF 积分查找表
- HDR 加载成功后自动触发完整管线
- 使用离线 FBO + ScreenQuad 执行各步骤

**影响**：主要影响 `EnvironmentMap.kt`（约 +150 行），`PBRPass` 中的 `useIBL` 实际生效

### 1.6 SSAO + 后处理串联（1 周）★

**问题**：SSAO 效果已实现但在 `Renderer.init()` 中被注释掉；Bloom/FXAA/Tonemap 着色器就绪但未接入管线。

**方案**：
- `Renderer.init()` 中注册特效链：SSAO → Bloom → FXAA → ACES Tonemap
- `PostProcessPipeline.apply()` 中检查 `Config.render` 开关决定跳过
- 特效各自 `init()` 已在 `PostProcessEffect` 基类中定义

**影响**：`Renderer.kt`（约 +10 行）、`PostProcessPipeline.kt`

### 1.7 PCF 软阴影（0.5 周）★

**问题**：当前阴影硬边缘，无软阴影。

**方案**：
- 在 `pbr.frag` / `phong_multi_light.frag` 的阴影采样中，将单点采样改为 3×3 PCF
- `ShadowMap` 新增 `shadowMapTexelSize` uniform（1/2048）
- 不需要修改 ShadowMap 类本身，纯 shader 改动

**影响**：`pbr.frag`、`phong_multi_light.frag`、`PBRPass.kt`

### 1.8 格式转换导出（1.5 周）★★

**问题**：只能加载模型，无法导出为其他格式。

**方案**：
- 新增 `ModelWriter` 接口：`fun write(model: Model, path: String)`
- 实现 `ObjWriter`：写顶点位置/法线/纹理坐标/面索引，支持材质分组
- 实现 `StlWriter`：写 ASCII 或二进制 STL
- 文件菜单新增"导出为..."项，支持 OBJ / STL 两种目标格式
- 导出时使用当前 `SceneObject` 的 world transform（烘焙变换到顶点）

**ObjWriter 输出示例**：
```obj
# Exported by FXGL3D
o Cube
v 1.0 1.0 -1.0
vn 0.0 1.0 0.0
vt 0.5 0.5
f 1/1/1 2/2/2 3/3/3
```

**影响**：新建 `loader/ModelWriter.kt`、`loader/ObjWriter.kt`、`loader/StlWriter.kt`，修改 `MainMenuBar.kt`

---

**第一期产出**：稳定可靠的渲染管线 + 完整 IBL + SSAO + 软阴影 + 视锥剔除 + 格式导出 + 规范化日志/序列化

---

## 第二期：交互体验升级 + 点云重建（14-18 周）

主题：从查看器升级为编辑器，对标 Blender/Maya 的基础交互；新增点云→网格重建能力。

### 2.1 场景层级还原（1.5 周）★★

**问题**：glTF 节点树在加载时丢失，所有 mesh 变扁平列表。父子变换关系断裂。

**方案**：
- `GltfLoader.processScene()` 递归遍历 `scene.mRootNode()`：
  - 有 mesh 的节点 → 创建 `SceneObject`
  - 无 mesh 的节点 → 创建空 `SceneObject`（仅 Transform 占位）
  - 建立 `parent/children` 引用
- `SceneObject.buildWorldTransform()`：递归叠加所有祖先的变换矩阵
- 渲染时使用世界矩阵：`PBRPass` / `GeometryPass` 的 `model` uniform 改为世界矩阵
- `SceneTreePanel` 支持树形展开/折叠

**影响**：`GltfLoader.kt`、`SceneObject.kt`、`PBRPass.kt`、`GeometryPass.kt`、`SceneTreePanel.kt`

### 2.2 Undo/Redo 系统（2 周）★★

**方案**：
```kotlin
interface Command {
    fun execute()
    fun undo()
    val description: String
}

class UndoManager(maxHistory: Int = 50) {
    // 双栈：undoStack + redoStack
    fun execute(cmd: Command)
    fun undo()
    fun redo()
}
```

**具体命令**：
| 命令 | 触发场景 | 撤销方式 |
|------|---------|---------|
| `TransformCommand` | Gizmo拖拽释放 / TransformPanel修改 | 恢复旧 position/rotation/scale |
| `DeleteCommand` | 场景树删除 / Delete键 | 重新添加回 SceneGraph |
| `VisibilityCommand` | 场景树勾选框 | 恢复旧 visible 状态 |
| `CompositeCommand` | 批量操作（如删除群组） | 打包一次撤销 |

**集成**：Ctrl+Z / Ctrl+Y 快捷键、工具栏按钮、TransformPanel + SceneTreePanel + Gizmo

**影响**：新建 `util/UndoManager.kt`、`util/Command.kt`，修改 `SceneManager.kt`、`TransformPanel.kt`、`SceneTreePanel.kt`、`InputHandler.kt`

### 2.3 Gizmo 操控系统（3 周）★★★

**当前状态**：`GizmoController` 存在但用硬编码 800×600 视口，无视觉渲染；`TranslationGizmo` 渲染器存在但未接入主循环。

**方案**：

**2.3.1 可视化**
- 接入已有 `TranslationGizmo` 到 `Renderer.render()` 管线（选中对象时渲染）
- 新建 `RotationGizmo`：三个彩色圆环（torus），用线段近似圆环
- 新建 `ScaleGizmo`：三个带方块末端的轴线
- Gizmo 尺寸随相机距离缩放（屏幕空间保持约 100px）

**2.3.2 交互**
- 重构 `GizmoController`：
  - 三种模式：W（平移）/ E（旋转）/ R（缩放）
  - 射线-轴线最近点 → translate
  - 射线-圆环相交 → rotate
  - 射线-方块 → scale
  - 悬停高亮（黄色）
- 吸附：平移步长 1.0 / 旋转 15° / 缩放 10%，Shift 临时禁用

**影响**：`GizmoController.kt` 重构，新建 `RotationGizmo.kt`、`ScaleGizmo.kt`，修改 `TranslationGizmo.kt`、`Renderer.kt`、`InputHandler.kt`

### 2.4 多选 + 群组（2 周）★★

**2.4.1 多选**
- `SceneManager.selectedObjects: List<SceneObject>` 替代单个 `selectedObject`
- 场景树：Ctrl+点击追加、Shift+点击范围选
- 视口：Ctrl+点击追加、框选（拖拽空白区域画选择矩形）
- TransformPanel 对多选显示共同变换

**2.4.2 群组**
- 新建 `Group` 数据类（本质是包含 children 的 SceneObject）
- 上下文菜单：Ctrl+G 创建群组 / 解散群组
- 群组变换统一影响所有子对象（通过世界矩阵递归）

**影响**：`SceneManager.kt`、`SceneTreePanel.kt`、`InputHandler.kt`，新建 `scene/Group.kt`

### 2.5 材质编辑器（1.5 周）★★

- 新建 `MaterialPanel`：右侧 VBox 面板，选中对象时显示
- 编辑项：diffuse 颜色（ColorPicker）、metallic（0-1 slider）、roughness（0-1 slider）、ao（0-1 slider）、emissive（颜色+强度）
- 纹理槽：diffuse map / normal map / metallic-roughness map，显示文件名 + 更换按钮
- 修改通过 EventBus 实时通知 PBRPass 更新
- 无选中对象时面板隐藏

**影响**：新建 `ui/panels/MaterialPanel.kt`，修改 `PBRPass.kt`、`PBRMaterial` 数据类、`MainWindow.kt`

### 2.6 光源编辑器（1.5 周）★★

- 新建 `LightPanel`：列出所有光源 + 添加/删除按钮
- 每光源：类型（方向光/点光）、颜色、强度、方向/位置 XYZ
- 方向光在视口中渲染小箭头指示器
- 光源变更通过 EventBus 通知 LightManager → PBRPass 更新 UBO

**影响**：新建 `ui/panels/LightPanel.kt`，修改 `LightManager.kt`、`OverlayPass.kt`、`MainWindow.kt`

### 2.7 点云曲面重建（4 周）★★★★

**目标**：将点云模型（来自 PCD/PLY 加载）重建为三角网格模型，参考 MeshLab 流程。

**流程**：`点云 → 法线估计 → 曲面重建 → 3D 模型（可导出 OBJ）`

#### 2.7.1 法线估计（1.5 周）

- 对每个点，用 KD-tree（k=16）找最近邻
- PCA 计算局部平面法向量（最小特征值对应的特征向量）
- 法线方向一致性传播（最小生成树遍历，邻接法线夹角 > 90° 则翻转）
- 新建 `util/KDTree.kt`、`util/NormalEstimator.kt`

#### 2.7.2 曲面重建（2 周）

选用 **Ball Pivoting Algorithm (BPA)**，原因：
- 直接作用于带法线的点云，不依赖体素网格
- 比 Poisson 重建更简单、更快速
- 适合密度均匀的点云

算法概要：
1. 从种子三角形开始（选一个点及其最近两个邻点，法线方向一致）
2. 围绕当前边旋转球体（ball radius），找下一个点形成新三角形
3. 重复直到无边可扩展
4. 多个 seed 覆盖整个点云

可调参数：球体半径（默认取点云平均密度的 2-3 倍）

#### 2.7.3 UI 集成（0.5 周）

- 点云模型右键菜单：`重建曲面`
- 弹出参数对话框：球体半径、是否保留原始点云
- 重建完成后，生成新的 `SceneObject`（Mesh），添加到场景
- 创建的 Mesh 可用第一期已完成的格式导出功能导出为 OBJ

**影响**：新建 `util/KDTree.kt`、`util/NormalEstimator.kt`、`util/BallPivoting.kt`，修改 `PcdLoader.kt`（确保点云顶点颜色保留）、`SceneTreePanel.kt`（右键菜单）

---

**第二期产出**：完整的 3D 场景交互体验 —— 场景层级浏览、可撤销的变换操作、可视化 Gizmo + 吸附、多选群组管理、材质/光源实时编辑、点云→网格重建

---

## 第三期：高级功能（5-7 周）

主题：骨骼动画蒙皮、LOD 简化。

### 3.1 骨骼动画蒙皮（3 周）★★★

**当前状态**：`AnimationPlayer` 支持节点变换动画，`Vertex` 有 `boneIds/boneWeights` 字段，`GltfLoader` 有 `loadAnimations()`。但无蒙皮着色器，无骨骼层级构建。

**方案**：

**3.1.1 骨骼层级（1 周）**
- `GltfLoader` 解析 `skin` + `joints` → 构建 `Skeleton`
- `Skeleton` = `List<Bone>`，每个 Bone：inverseBindMatrix + 动画驱动的 localTransform
- 每帧 `AnimationPlayer.update()` 后级联更新骨骼世界矩阵

**3.1.2 蒙皮着色器（1 周）**
- 新建 `skinned.vert`：`uniform mat4 boneMatrices[64]`
- `Vertex.boneIds`（4 ints → ivec4）和 `boneWeights`（4 floats → vec4）上传为 vertex attribute
- 蒙皮：`pos = Σ boneMatrix[id] * (inverseBind * pos) * weight`
- `PBRPass` 检测对象是否有骨骼数据，有则用 skinned shader

**3.1.3 动画混合（1 周）**
- 支持多 clip 同步播放（不同骨骼组）
- Cross-fade（0.3s lerp）用于动画切换

**影响**：新建 `skinned.vert`、`animation/Skeleton.kt`，修改 `GltfLoader.kt`、`AnimationPlayer.kt`、`PBRPass.kt`

### 3.2 LOD 简化版（可选，2 周）★★

**若时间允许**，做简化 LOD：
- 基于网格顶点聚类简化（Vertex Clustering）：将 AABB 划分为 3D 网格，每个 cell 内顶点合并为一个
- 提供 3 级（100%/50%/25% 顶点），自动生成 LOD mesh
- 根据相机距离切换
- 不做完整的 QEM 简化（复杂度太高）

---

**第三期产出**：带动画角色支持 + LOD 性能优化

---

## 总览

| 期数 | 主题 | 模块 | 周期 | 复杂度 |
|------|------|------|------|--------|
| 第一期 | 基础设施+渲染修复+格式导出 | JSON库、Logback、纹理分离、视锥剔除、IBL完整化、SSAO+后处理、PCF软阴影、格式导出 | 9-14周 | ★~★★ |
| 第二期 | 交互体验升级+点云重建 | 场景层级、Undo/Redo、Gizmo+吸附、多选+群组、材质编辑器、光源编辑器、点云曲面重建 | 14-18周 | ★★~★★★★ |
| 第三期 | 高级功能 | 骨骼蒙皮、(可选)LOD简化版 | 5-7周 | ★★★ |

**总计：约 28-39 周**

### 延后项目（暂不做）

| 项目 | 原因 |
|------|------|
| CSM 级联阴影 | 3级 shadow map 管理 + shader 分支调试周期长，当前 PCF 软阴影已可接受 |
| 实例化渲染 | 当前场景模型数少，收益有限；且与骨骼蒙皮存在交互复杂度 |
| GPU Profiling | 辅助调试功能，非核心体验 |
| 异步模型加载 | 竞态条件多，当前加载速度可接受，搁置 |

### 依赖关系

```
JSON库 ──→ [无强依赖]
Logback ──→ [无强依赖]
纹理分离 ──→ [无强依赖]

视锥剔除 ──→ [无强依赖]
IBL完整化 ──→ PCF软阴影 ──→ [完成渲染基础]
SSAO+后处理 ──→ [独立]
格式导出 ──→ [独立]

场景层级 ──→ Gizmo操控 ──→ 多选/群组
  │               │
  └──→ Undo/Redo ←┘
                    │
                    └──→ 材质编辑器
                    └──→ 光源编辑器

场景层级 ──→ 骨骼蒙皮 ──→ [完成动画]

点云曲面重建 ←── 法线估计 ←── KDTree ──→ [独立]
  └──→ 格式导出（第一期已完成）
```

### 风险与缓解

| 风险 | 概率 | 缓解 |
|------|------|------|
| 骨骼蒙皮 shader 调试复杂 | 中 | 先用简单 cube + 2 骨骼验证，再上完整模型 |
| Ball Pivoting 对稀疏点云效果差 | 中 | 提供多档球体半径，默认值基于自动密度估计；效果不好可尝试 voxel-based MC 备选 |
| Gizmo 射线检测精度问题 | 低 | 轴线/圆环检测用 world-space 解析几何，不依赖屏幕空间近似 |
| IBL 管线顺序错误导致黑屏 | 低 | 每一步后 glCheckFramebufferStatus 验证，加 logger 输出中间结果 |
| Undo/Redo 与多选交互导致状态不一致 | 低 | TransformCommand 保存整个 selectedObjects 列表的变换快照 |
