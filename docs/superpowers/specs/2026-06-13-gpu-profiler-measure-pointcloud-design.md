# GPU 性能分析 + 测量工具 + 点云处理管线 + 算法移植

## Context

3D 模型查看器（Kotlin + JavaFX 21 + LWJGL 3.3.6 + OpenGL 3.3 Core）。用户要求：
1. GPU 性能分析窗口（JavaFX Charts，线图+柱状图）
2. 测量工具（距离/角度，参考 MeshLab edit_measure）
3. 20 项 MeshLab A 类算法移植（纯数学，无外部依赖）
4. 点云构建模型（Ball Pivoting 曲面重建优先）

## Phase 1: GPU 性能窗口 + 测量工具

### GPU 性能窗口

**新文件**：`src/main/kotlin/com/bingbaihanji/fxgl3d/ui/profiler/GPUProfiler.kt`

- 独立 `Stage`，1100×500，标题"GPU 性能分析"
- 上半部分：2 行 × 2 列 `AreaChart`
  - 第 1 行：FPS（绿，范围 0-120）+ 帧耗时 ms（红，范围 0-50）
  - 第 2 行：Draw Call 数（蓝）+ 三角面数（橙，K/M 格式）
  - X 轴滚动 60 秒窗口
- 下半部分：`BarChart`，每秒汇总三角面/Draw Call，更新间隔 1 秒
- 数据通过 `GpuStatsEvent` 从 `ViewportPanel` 的渲染回调采集，EventBus 发布
- JavaFX Charts 已在 `javafx-controls` 模块中，无需新增 Maven 依赖

**修改文件**：
- `ViewportPanel.kt` — 扩展统计采集（增加顶点数、对象数、纹理内存估算），每帧发布 `GpuStatsEvent`
- `MainMenuBar.kt` — 新增「工具」菜单 +「GPU 性能分析」菜单项

### 测量工具

**新文件**：
- `measure/Measurement.kt` — `DistanceMeasurement` / `AngleMeasurement` 数据类
- `measure/MeasureManager.kt` — 状态机（空闲→等第一点→等第二点/第三点→完成），屏幕坐标→射线→RayPicker 命中→世界坐标
- `measure/MeasureRenderer.kt` — OpenGL 渲染测量线/点/标签，使用 `overlay_simple` 着色器

**修改文件**：
- `InputHandler.kt` — Alt+Click 路由到 `MeasureManager.handleClick`；新增 M 键切换测量可见性、Delete 键删除测量
- `OverlayPass.kt` — render 方法增加 `measurements` 参数，渲染 GL_LINES 线段 + GL_POINTS 端点
- `MainMenuBar.kt` —「工具」菜单下增加「测量工具」子菜单：距离模式 / 角度模式 / 关闭
- `Config.kt` — 新增 `showMeasurements: Boolean = true`
- `RayPicker.kt` — 新增点云命中方法 `pickPointCloud()`（距离阈值检测，非三角形）

**数据流**：
```
Alt+Click → InputHandler → MeasureManager.handleClick
  → Camera.screenToWorldRay → RayPicker.pick (CPU, 三角形求交)
  → HitResult.point → 暂存到当前测量状态
  → 完成后加入 MeasuringStore
  → OverlayPass.render 每帧读取渲染 GL 线段
  → MeasureRenderer 将世界坐标投影到屏幕 → Platform.runLater 更新 JavaFX Label
```

## Phase 2: 点云处理管线（A1-A5）

### A1. PCA 法线估计
**文件**：`processing/PointCloudNormals.kt`
- K-NN 搜索（KD-tree），协方差矩阵构建，最小特征值对应法线
- 法线朝向一致化（MST 传播或视点翻转）
- 需要 KD-tree 工具类

### A2. 法线平滑
**文件**：同上，`PointCloudNormals.kt` 内方法
- 对每个点的 K 近邻法线做加权平均（`tri::Smooth::VertexNormalPointCloud`）

### A3. 点云清洗
**文件**：`processing/CloudCleaning.kt`
- 去重（合并距离 < epsilon 的点）
- 离群点移除（基于 K-NN 距离统计）
- 半径滤波

### A4. 点云采样
**文件**：`processing/CloudSampling.kt`
- Poisson Disk 采样（最小间距约束）
- 聚类简化（体素网格降采样）
- 随机/均匀采样

### A5. Ball Pivoting 曲面重建
**文件**：`processing/BallPivoting.kt`
- 输入：有法线的点云
- 核心：固定半径球体在点云表面"滚动"，每三步形成三角形
- 需要空间索引（KD-tree）用于高效邻域查询
- 输出：顶点列表 + 索引列表 + 法线 → `Mesh` 对象

**管线调用顺序**：`加载点云 → A3(清洗) → A1(法线) → A2(平滑) → A4(采样) → A5(重建) → Model`

## Phase 3-5: 其余算法移植

### Phase 3: 曲面分析 + 几何/拓扑测量（A6-A11）

| # | 文件 | 算法 |
|---|---|---|
| A6 | `processing/CurvatureEstimation.kt` | 均值/高斯曲率（离散微分几何） |
| A7 | `processing/CurvatureEstimation.kt` | 主曲率方向、形状指数、弯曲度 |
| A8 | `processing/MLSProjection.kt` | MLS/RIMLS/APSS 投影 + 等值面提取 |
| A9 | `processing/GeometricMeasures.kt` | 表面积、体积、质心、惯性张量 |
| A10 | `processing/TopologicalMeasures.kt` | 连通分量、亏格、孔洞、边界 |
| A11 | `processing/PrincipalAxes.kt` | PCA 主轴方向 + 轴矩 |

### Phase 4: 网格平滑/增强（A12-A16）

| # | 文件 | 算法 |
|---|---|---|
| A12 | `processing/MeshSmoothing.kt` | Laplacian 平滑（Uniform/Cotangent） |
| A13 | `processing/MeshSmoothing.kt` | Taubin λ/μ 平滑（无收缩） |
| A14 | `processing/MeshSmoothing.kt` | HC Laplacian（保形） |
| A15 | `processing/MeshSmoothing.kt` | Unsharp Masking（法线/几何/颜色） |
| A16 | `processing/HarmonicField.kt` | 标量谐波场（Laplace 方程求解） |

### Phase 5: 对齐/比较/简化（A17-A20）

| # | 文件 | 算法 |
|---|---|---|
| A17 | `processing/ICPAlign.kt` | SVD ICP 点对点/点对面配准 |
| A18 | `processing/HausdorffDistance.kt` | Hausdorff 距离计算 |
| A19 | `processing/MeshSimplification.kt` | 增强 QEM（纹理感知 + 边界保留） |
| A20 | Phase 1 已覆盖 | 交互测距/测角 |

## 通用依赖

### KD-Tree 空间索引
**文件**：`processing/KdTree.kt`
- 用于法线估计、Ball Pivoting、采样、ICP 等所有需要空间查询的算法
- 中位数分割，O(n log n) 构建，O(log n + k) K-NN 查询

### 菜单集成
`MainMenuBar`「工具」菜单：
```
工具
├── GPU 性能分析...
├── 测量工具
│   ├── 距离测量
│   ├── 角度测量
│   └── 关闭测量
├── 分隔线
├── 点云处理
│   ├── 估计法线
│   ├── 清洗点云
│   ├── 采样点云
│   └── 曲面重建 (Ball Pivoting)
├── 网格处理
│   ├── 平滑
│   ├── 简化
│   └── ...
└── 分析
    ├── 几何测量
    ├── 曲率计算
    └── ICP 配准...
```

## 验证

1. `mvn compile` 每个 Phase 编译通过
2. GPU 窗口：启动应用 → 工具→GPU性能分析 → 窗口显示实时曲线
3. 测量：加载模型 → Alt+Click 放置点 → 显示距离标签；角度模式同理
4. 点云：加载 PCD/PLY 点云 → 估计法线 → 可视化法线 → Ball Pivoting → 生成网格
5. 全套算法单元测试覆盖（`processing/` 下每个类对应测试）
