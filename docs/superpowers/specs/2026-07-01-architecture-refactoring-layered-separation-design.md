# 架构重构：算法层与视图层分离

日期: 2026-07-01
状态: 待实施

## 目标

将当前耦合的代码重构为严格分层架构，使算法层可无缝迁移到其他项目，视图层与算法层零依赖。

## 分层架构

```
┌─────────────────────────────────────────────────────────┐
│  view/                        (视图层)                   │
│  ├─ view/ui/          JavaFX 控件、面板、菜单            │
│  └─ view/renderer/    OpenGL 渲染、pass、post、视觉辅助  │
├─────────────────────────────────────────────────────────┤
│  controller/                  (控制层·全单例)            │
│  SceneManager SceneGraph SceneObject GizmoController    │
│  ArcballCamera MeasureManager AnimationPlayer ...       │
├─────────────────────────────────────────────────────────┤
│  transformed/                 (转换层)                   │
│  算法结果↔视图数据  参数校验  DTO                        │
├─────────────────────────────────────────────────────────┤
│  method/                      (算法层)                   │
│  ├─ method/geometry/      曲面重建、网格操作             │
│  ├─ method/registration/  配准、位姿图                   │
│  ├─ method/feature/       特征、法线、曲率               │
│  ├─ method/cloud/         点云操作                       │
│  └─ method/common/        KdTree SparseMatrix Kernel     │
├─────────────────────────────────────────────────────────┤
│  model/  loader/  util/  graphics/  (基础设施)           │
└─────────────────────────────────────────────────────────┘
```

**依赖方向（严格单向）**：view → controller → transformed → method → model

`util/`、`graphics/` 被所有层横切使用，不依赖任何业务层。`loader/` 依赖 `model/`。

---

## 一、method/ — 算法层

### 分包

```
src/main/kotlin/com/bingbaihanji/fxgl3d/method/
├── package-info.java               "计算机视觉与几何处理算法层"
├── geometry/
│   ├── package-info.java            "曲面重建与网格操作"
│   ├── BallPivoting.kt              滚球重建 (从 processing/)
│   ├── PoissonReconstruction.kt     泊松重建
│   ├── MarchingCubes.kt             等值面提取
│   ├── QuickHull.kt                 3D 凸包
│   ├── MLSProjection.kt             MLS 投影平滑
│   ├── LaplacianDeformation.kt      拉普拉斯变形
│   ├── MeshSimplification.kt        网格简化 (QEM)
│   ├── MeshSmoothing.kt             网格平滑
│   ├── LoopSubdivision.kt           循环细分
│   ├── HarmonicField.kt             谐波场求解
│   ├── ConnectedComponents.kt       连通分量
│   ├── GeometricMeasures.kt         PCA 主轴分析
│   └── HausdorffDistance.kt         Hausdorff 距离
├── registration/
│   ├── package-info.java            "点云配准与位姿图优化"
│   ├── ICPAlign.kt                  点对点 ICP
│   ├── IcpPlane.kt                  点对面 ICP
│   ├── FastGlobalRegistration.kt    快速全局配准 (FPFH + Tukey)
│   ├── PoseGraph.kt                 位姿图 SLAM
│   └── RobustKernels.kt             鲁棒核 (Tukey biweight)
├── feature/
│   ├── package-info.java            "特征描述子、法线估计与曲率计算"
│   ├── PointCloudNormals.kt         法线估计 (PCA + 逆幂迭代)
│   ├── FpfhFeature.kt               FPFH 特征 (33 维)
│   ├── CurvatureEstimation.kt       离散曲率 (H, K, 主曲率)
│   └── IssKeypoints.kt              ISS 关键点
├── cloud/
│   ├── package-info.java            "点云预处理与操作"
│   ├── CloudCleaning.kt             去重、离群点移除、合并
│   ├── CloudSampling.kt             泊松磁盘、体素网格、随机降采样
│   ├── CloudClustering.kt           DBSCAN 密度聚类
│   └── RansacPlane.kt               RANSAC 平面检测
└── common/
    ├── package-info.java            "基础数据结构与数学工具"
    ├── KdTree.kt                     KD-Tree (KNN + 半径搜索)
    └── SparseMatrix.kt              CSR 稀疏矩阵 + CG 求解器
```

### 约定

- 每个子包必须有 `package-info.java` 说明职责
- 每个公开类必须有 KDoc 注释
- 算法层不允许导入 JavaFX、OpenGL 或任何 UI 框架的类型
- 输入/输出只使用 `model/` 中的数据类型和 JOML 数学类型
- 不依赖 `controller/`、`transformed/`、`view/`

### 额外迁入

| 源文件 | 目标包 | 原因 |
|--------|--------|------|
| `loader/LODGenerator.kt` | `method/geometry/` | QEM 简化算法，属于几何操作 |
| `loader/internal/TangentGenerator.kt` | `method/common/` | 通用切线计算工具 |

---

## 二、controller/ — 控制层

### 文件列表（全部改造为 Kotlin `object` 单例）

```
src/main/kotlin/com/bingbaihanji/fxgl3d/controller/
├── package-info.java               "UI 状态控制层，全部单例模式"
├── SceneManager.kt                  中央编排：加载、选择、渲染、处理调度
├── SceneGraph.kt                    线程安全场景对象列表 (读写锁)
├── SceneObject.kt                   可渲染场景条目 (GPU 缓冲区 + 纹理 + 动画剪辑)
├── ArcballCamera.kt                 相机状态：旋转/平移/缩放/惯性
├── Projection.kt                    投影模式枚举 (PERSPECTIVE / ORTHOGRAPHIC)
├── GizmoController.kt               Gizmo 拖拽交互状态机
├── AnimationPlayer.kt               动画播放：播放/暂停/速度/循环
├── MeasureManager.kt                测量工具状态机：距离/角度
└── ModelImporter.kt                 导入流程：加载 + 相机/网格自动适配
```

### 单例改造模式

```kotlin
object SceneManager : Disposable {
    private var renderer: Renderer? = null
    private var registry: LoaderRegistry? = null
    private var initialized = false

    fun init(registry: LoaderRegistry, renderer: Renderer, ...) {
        if (initialized) return
        this.registry = registry
        this.renderer = renderer
        initialized = true
    }

    // ... 原有方法 ...
}
```

- 外部依赖（`LoaderRegistry`、`Renderer` 等）通过 `init()` 注入
- 内部状态（选中对象、可见性等）自管理
- `SceneManager` 实现 `Disposable`，在 `GLCanvas.onDispose` 中调用 `dispose()`

### 状态同步机制

| 场景 | 机制 | 示例 |
|------|------|------|
| 渲染开关（线框/法线/PBR/SSAO/Bloom等） | JavaFX `SimpleBooleanProperty` | `Config.render.wireframeEnabled` → `BooleanProperty`，UI 直接 bind |
| 数值参数（FOV/光源强度等） | JavaFX `SimpleDoubleProperty` | UI 滑块双向绑定 |
| 业务事件（模型加载/选择/删除/动画帧） | `EventBus` 发布/订阅 | `EventBus.publish(ModelLoadedEvent(...))` |
| 跨线程 GPU 任务 | `GlTaskQueue` | 非 GL 线程提交 → 渲染循环执行 |

### 状态统一

- 所有"开启/关闭"类开关统一存储在 `Config` 的 `Observable` 属性中
- 右键菜单的 toggle 操作直接修改 `Config` 对应属性
- 设置菜单面板通过 `bindBidirectional` 同步
- 消除当前"右键开启了线框，菜单栏没勾上"的问题

---

## 三、transformed/ — 转换层

### 文件结构

```
src/main/kotlin/com/bingbaihanji/fxgl3d/transformed/
├── package-info.java                "算法 ↔ 视图数据转换层"
├── converter/                       算法 ↔ 视图 双向转换
│   ├── package-info.java             "算法结果与视图数据之间的双向转换器"
│   ├── MeshConverter.kt              处理结果 (Model) → SceneObject
│   ├── PointCloudConverter.kt        点云算法结果 → 可视化几何
│   ├── NormalVisualizer.kt           法线数据 → 可视化线段几何
│   ├── CurvatureHeatmap.kt           曲率值 → 顶点颜色映射
│   ├── SelectionExtractor.kt         Gizmo 拖拽矩阵 → ICP 初始位姿
│   └── CropRegionExtractor.kt        框选区域 → 裁剪参数
├── dto/                             跨层数据传输对象
│   ├── package-info.java             "跨层通信的数据传输对象"
│   ├── ProcessingRequest.kt          算法调用请求 (算法类型枚举 + 参数)
│   ├── ProcessingResult.kt          算法返回结果 (状态 + 数据 + 错误信息)
│   └── GpuStatsEvent.kt              帧性能统计 DTO (从 view/ui/profiler/ 迁入)
└── validator/                       参数校验
    ├── package-info.java             "算法参数校验"
    └── AlgorithmParams.kt            输入参数范围/类型校验
```

### 职责约定

- 所有 `method/` → `view/` 的数据转换 **必须** 经过 `converter/`
- 所有 `view/` → `method/` 的交互输入 **必须** 经过 `converter/` 提取
- `controller/` 调用 `transformed/`，不直接碰 `method/`
- `view/` 只接触 `controller/` 和 `transformed/dto/`，不直接依赖 `method/`

---

## 四、view/ — 视图层

### 严格顶层隔离：`view/ui/` 与 `view/renderer/` 不互相直接引用

### view/ui/ — JavaFX UI 控件

```
src/main/kotlin/com/bingbaihanji/fxgl3d/view/ui/
├── package-info.java                "JavaFX 用户界面控件"
├── MainWindow.kt                    主窗口 BorderPane 布局
├── DarkTheme.kt                     暗色主题 CSS 注入
├── menu/
│   ├── package-info.java             "主菜单"
│   └── MainMenuBar.kt               文件/视图/渲染/处理/测量菜单
├── panels/
│   ├── package-info.java             "侧边面板与对话框"
│   ├── AnimationPanel.kt            动画播放控制
│   ├── LightingDialog.kt            光源参数编辑
│   ├── MaterialPanel.kt             PBR 材质编辑
│   ├── PropertyPanel.kt             选中对象属性
│   ├── SceneTreePanel.kt            场景层级树
│   ├── StatusBar.kt                 底部状态栏
│   ├── TransformPanel.kt            变换编辑
│   └── texture/                     纹理查看器子模块
│       ├── package-info.java         "纹理查看器"
│       ├── TextureAsyncLoader.kt    后台纹理加载
│       ├── TextureCanvas.kt         可缩放纹理画布
│       ├── TextureInfoPanel.kt      纹理元数据面板
│       ├── TextureSlot.kt           纹理槽位 DTO
│       ├── TextureSlotList.kt       纹理槽位列表
│       └── TextureViewer.kt         独立纹理查看窗口
├── profiler/
│   ├── package-info.java             "GPU 性能分析"
│   └── GPUProfiler.kt               GPU 性能窗口 (GpuStatsEvent DTO 在 transformed/dto/)
├── toolbar/
│   ├── package-info.java             "快捷工具栏"
│   └── MainToolBar.kt               图标工具栏
└── viewport/
    ├── package-info.java             "视口与输入"
    ├── ViewportPanel.kt             GLCanvas 面板 + 渲染循环
    ├── InputHandler.kt              鼠标/键盘事件处理
    ├── ViewportContextMenu.kt       右键菜单 (线框/法线/PBR/SSAO等开关)
    ├── MeasurementLabelOverlay.kt   测量文本标注
    ├── StatsOverlay.kt              FPS/Triangle/DrawCall HUD
    └── ViewingAxes.kt               2D 方向指示器 (JavaFX Canvas)
```

### view/renderer/ — OpenGL 渲染

```
src/main/kotlin/com/bingbaihanji/fxgl3d/view/renderer/
├── package-info.java                "OpenGL 3.3 Core 渲染管线"
├── Renderer.kt                      主渲染入口 (通道编排)
├── ShaderManager.kt                 着色器编译缓存
├── LightManager.kt                  光源管理 (方向光 + 点光源)
├── ShadowMap.kt                     级联阴影映射 (CSM, 3级联)
├── SkyboxRenderer.kt                天空盒 (程序化 / HDR)
├── FrustumCuller.kt                 视锥体裁剪
├── OcclusionCuller.kt               硬件遮挡剔除
├── LODSelector.kt                   LOD 级别选择 (相机距离)
├── UniformBuffer.kt                 UBO 封装
├── TrackballRenderer.kt             轨迹球参考线
├── NavGizmo.kt                      方向导航立方体
├── TranslationGizmo.kt              三轴平移 Gizmo
├── AxisHelper.kt                    坐标轴 (从 scene/ 迁入)
├── GridHelper.kt                    网格线 (从 scene/ 迁入)
├── TrackballSphere.kt               经纬线参考球 (从 scene/ 迁入)
├── MeasureRenderer.kt               测量线段/点渲染 (从 measure/ 迁入)
├── pass/
│   ├── package-info.java             "渲染通道"
│   ├── GeometryPass.kt              Phong 多光源
│   ├── PBRPass.kt                   PBR + IBL + 阴影
│   ├── OutlinePass.kt               选中轮廓
│   ├── WireframePass.kt             线框叠加
│   ├── NormalPass.kt                法线可视化
│   └── OverlayPass.kt               网格/轴/包围盒/测量
└── post/
    ├── package-info.java             "后处理特效"
    ├── PostProcessPipeline.kt       乒乓 FBO + 特效链
    ├── PostProcessEffect.kt         特效接口
    ├── SSAOEffect.kt                屏幕空间环境光遮蔽
    ├── BloomEffect.kt               Dual Kawase Bloom
    ├── FXAAEffect.kt                快速近似抗锯齿
    ├── ACESToneMapEffect.kt         ACES 色调映射
    └── SSREffect.kt                 屏幕空间反射
```

### view/ 隔离规则

- `view/ui/` 只依赖 `controller/` 单例 + `transformed/dto/`
- `view/renderer/` 只依赖 `graphics/`（顶层 GPU 资源）+ `controller/` 的 `Config` 只读快照
- `view/ui/` ↔ `view/renderer/` 跨域通信走 `controller/` 或 `GlTaskQueue`，**禁止直接引用**

---

## 五、基础设施（顶层横切包）

| 包 | 内容 | 说明 |
|----|------|------|
| `model/` | Material, Mesh, Model, Vertex, Transform, **+AnimationClip, +SkinningData, +Measurement** | 纯数据，被所有层依赖。合并 `animation/`、`measure/` 的数据类 |
| `loader/` | 文件加载/导出 + 注册表 | 移除 LODGenerator → method/geometry/, TangentGenerator → method/common/ |
| `graphics/` | GPUBuffer, Texture, EnvironmentMap, ScreenQuad | GPU 资源封装，被 view/renderer/ 和 controller/ 依赖 |
| `util/` | Config, EventBus, MathUtils, GlTaskQueue, Disposable, FileDialog, Screenshot, GpuPicker, ArcballMath, RayPicker | 横切工具 |

### 消除的稀疏包

| 原包 | 文件 | 去向 | 原因 |
|------|------|------|------|
| `animation/` | AnimationClip, SkinningData | → `model/` | 纯数据类，AnimationPlayer 已迁入 controller/ |
| `camera/` | Projection | → `controller/` | 仅 ArcballCamera 使用，随之一同迁入 |
| `measure/` | Measurement | → `model/` | 密封类 DTO，MeasureManager → controller/，MeasureRenderer → view/renderer/ |
| `scene/` | SceneObject | → `controller/` | 被 SceneGraph 管理，GPU 上传由 SceneManager 触发 |

### 保持不变的

| 位置 | 内容 | 说明 |
|------|------|------|
| `scene/project/ProjectFile.kt` | 项目 JSON 序列化 | 依赖 model/，scene/ 下唯一保留文件 |
| `App.kt` | 入口 | 调整 import |

---

## 六、迁移约束

1. **不改业务逻辑**：仅调整包名和 import，算法和渲染代码行为不变
2. **测试必须全部通过**：67/67 测试随着迁移路径同步更新
3. **每移一个子包→编译验证**：增量迁移，不批量操作
4. **保持 Git 历史**：使用 `git mv` 或等效的重命名操作

## 七、验证标准

1. `mvn compile` 零错误
2. `mvn test` 全部通过
3. 应用启动正常，模型加载、渲染、交互无回归
4. 右键菜单与设置菜单状态同步（关闭再打开菜单，勾选状态一致）
