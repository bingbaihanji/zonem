
# Open3D 算法迁移升级设计

## 目标

参考 Open3D 代码库，将缺失的核心算法迁移到 fxgl3d，分 3 批完成。
全部纯 Kotlin 实现，不引入外部 native 依赖。

## 新增文件总览

```
processing/
  # 第一批 — 曲面重建 + 简化
  SparseMatrix.kt           # CSR 稀疏矩阵 + CG 求解器
  MarchingCubes.kt          # 等值面提取
  PoissonReconstruction.kt  # Poisson 曲面重建
  MeshSimplification.kt     # QEM 边折叠
  ConnectedComponents.kt    # 连通分量
  CloudClustering.kt        # DBSCAN 聚类

  # 第二批 — 配准
  RobustKernels.kt          # Tukey / Huber / Cauchy
  IcpPlane.kt               # Point-to-Plane ICP
  FpfhFeature.kt            # FPFH 特征描述子
  FastGlobalRegistration.kt # 快速全局配准
  PoseGraph.kt              # 位姿图优化

  # 第三批 — 网格 + 高级点云
  LoopSubdivision.kt        # Loop 细分
  QuickHull.kt              # 3D QuickHull 凸包
  LaplacianDeformation.kt   # Laplacian 网格变形
  IssKeypoints.kt           # ISS 关键点
  RansacPlane.kt            # RANSAC 平面检测
```

## 架构原则

- 所有新算法在 `processing/` 中独立文件，与现有 12 个文件并列
- `SparseMatrix` 被 Poisson、Laplacian 变形、位姿图优化共享
- 新算法通过 `SceneManager` 上的方法暴露，复用现有工作流（后台线程 + StatusMessageEvent + Platform.runLater）
- 文件格式输入/输出复用现有 IO（`FloatArray`/`IntArray` → `Mesh` → `SceneObject`）
- 无外部依赖，稀疏矩阵和线性代数全部自实现

---

## 第一批：曲面重建 + 网格简化

### SparseMatrix.kt

CSR 格式稀疏矩阵 + 共轭梯度求解器。

```
class SparseMatrix(rows: Int, cols: Int):
    rowOffsets: IntArray        // 每行首非零元在 values/cols 的下标
    colIndices: IntArrayList    // 非零元列号
    values: FloatArrayList      // 非零元值

    fun add(row, col, value)    // 累加（组装阶段使用）
    fun freeze()                // 锁定结构，构建 rowOffsets
    fun mul(vec, out)           // y = A * x 矩阵-向量乘
    fun solveCG(rhs, maxIter=200, tol=1e-6): FloatArray
                                // 共轭梯度 + 对角预条件
```

**设计要点：**
- 组装阶段用 `add()` 累计元素，`freeze()` 后转为 CSR 只读用于求解
- CG 解法适用 Poisson（SPD 矩阵）和最小二乘正规方程（Laplacian 变形）
- 每行平均 7 个非零元（八叉树拉普拉斯模板）

### MarchingCubes.kt

经典 Marching Cubes 等值面提取。

```
data class MCGrid(origin: Vector3f, cellSize: Float, nx: Int, ny: Int, nz: Int)

fun extractIsosurface(grid: MCGrid, values: FloatArray, isoLevel=0f):
    Pair<FloatArray, IntArray>
    // (vertices: [x,y,z, x,y,z, ...], indices: [i1,i2,i3, ...])
```

**算法步骤：**
1. 遍历每个体素单元，用 8 顶点值计算 case index（0-255）
2. 查 256 条目边表 + 三角形配置表（14 种模式）
3. 线性插值计算边上交点位置
4. 输出可直接用于构建 `Mesh` 的顶点和索引数组
5. 不负责 GPU 操作，结果由调用方封装为 SceneObject

预估 ~200 行，含查找表常量。

### PoissonReconstruction.kt

Poisson 曲面重建（Kazhdan et al. 2006 简化版）。

```
fun poissonReconstruct(points, normals, maxDepth=8):
    Pair<FloatArray, IntArray>
```

**流程：**
1. 构建自适应八叉树（maxDepth=8，等效 256³ 分辨率）
   - 每个点落入 maxDepth 层节点
   - 若节点内含点，则在其内部再开 maxDepth 层叶节点
2. 在每个节点处累积法线场四元组 (nx, ny, nz, 0)
3. 构建 Poisson 方程：`Δχ = ∇·V`
   - 用 B样条基函数的卷积定义拉普拉斯模板
   - 每个叶节点一个自由度
4. CG 求解 → 各节点指示函数值
5. 在叶节点层构建 MCGrid 规则网格（插值）
6. Marching Cubes 提取等值面（isoLevel = 所有点处指示函数的均值）

**为什么用规则网格而非八叉树叶节点直接提取：**
八叉树叶节点大小不一，Marching Cubes 需要规则网格。在 maxDepth 层构建规则网格并用节点基函数插值得到函数值，可保证正确的等值面拓扑。

预估 ~350 行。

### MeshSimplification.kt

QEM（Quadric Error Metrics）边折叠简化（Garland & Heckbert 1997）。

```
fun simplify(vertices, indices, targetRatio=0.5f):
    Pair<FloatArray, IntArray>
```

**算法步骤：**
1. 每个顶点计算初始 Q = Σ (n·p = d 的 4×4 矩阵)
2. 每条边计算折叠代价：`min v^T (Q1+Q2) v` + 最优位置（解 4×4 线性系统）
3. 最小堆选取最低代价边
4. 折叠：移除旧三角形，更新受影响顶点的 Q 和边的代价
5. 迭代至 `面数 <= 目标面数`

**边界处理：**
- 若最优位置在边线段外，回退到线段端点
- 边界边（只有一个邻接面）加惩罚因子（×100）

预估 ~250 行。

### ConnectedComponents.kt

```
fun splitByComponents(vertices, indices):
    List<Pair<FloatArray, IntArray>>
```

BFS 遍历三角形面邻接图（共享至少一条边的两个面视为相邻）。
返回各分量独立的面片，每个分量重新索引顶点。

预估 ~50 行。

### CloudClustering.kt

```
fun dbscan(points, eps, minPts=10): Array<IntArray>
    // 每元素: [n0, n1, ...] 本簇点下标数组，-1 下标为噪声
```

用现有 `KdTree.radiusSearch()` 查邻域，核心点扩张标记。
噪声下标收集为独立数组，簇按下标 0..k 输出。

预估 ~40 行。

---

## 第二批：配准 + 特征

### RobustKernels.kt

```
interface RobustKernel:
    fun weight(r: Float): Float   // 用于 IRLS 重加权
    fun loss(r: Float): Float     // 用于残差评估

class TukeyKernel(k: Float):    weight = (1-(r/k)^2)^2 if |r|<k else 0
class HuberKernel(k: Float):    weight = 1 if |r|<=k else k/|r|
class CauchyKernel(k: Float):   weight = 1 / (1+(r/k)^2)
```

每个类 ~12 行，纯数学。

### IcpPlane.kt

Point-to-Plane ICP 配准。扩展现有 `ICPAlign`（Point-to-Point）。

```
fun alignPointToPlane(source, target, targetNormals, initTransform, ...):
    Result(transform, rmse, iterations)
```

**与 Point-to-Point 的差异：**
- 误差项：`(R·p + t - q) · n`（沿目标法线方向的距离）
- 用小角度近似（sin θ ≈ θ, cos θ ≈ 1）将旋转线性化
- 每轮解 6×3 线性最小二乘（3 旋转 + 3 平移）
- 需目标点云预先有法线

预估 ~150 行。

### FpfhFeature.kt

快速点特征直方图（Rusu et al. 2009）。

```
fun computeFPFH(points, normals, kNeighbors=33):
    Array<IntArray>  // 每点 33 维 int 直方图
```

**步骤：**
1. 每点查 kNeighbors 个近邻
2. 对每对近邻 (p, q)，构建 Darboux 坐标系 (u=n_p, v=(q-p)×u, w=u×v)
3. 计算三元组 (α=v·n_q, φ=u·(q-p)/d, θ=atan2(w·n_q, u·n_q))
4. 3 个维度各 11 个 bin → 33 维 SPFH 直方图
5. 重新加权近邻的 SPFH：`FPFH(p) = SPFH(p) + Σ (1/d_k · SPFH(k))`

预估 ~180 行。

### FastGlobalRegistration.kt

快速全局配准（Zhou et al. 2016）。

```
fun fastGlobalRegister(source, target, sourceFpfh, targetFpfh, voxelSize):
    Matrix4f
```

**步骤：**
1. 用 `HashMap<Long, List<Pair>>` 做体素哈希，加速 FPFH 互匹配
2. 互匹配 → 过滤共线检查（保留非共面点对）
3. 优化目标 E = Σ ρ(||T(p) - q||)，ρ 为 Geman-McClure 函数
4. 使用交替优化 + Gauss-Newton 求解（线过程框架）
5. 输出粗略变换矩阵，交给 IcpPlane 精修

预估 ~300 行。

### PoseGraph.kt

位姿图全局优化。

```
class PoseGraph:
    fun addNode(id, initialPose: Matrix4f)
    fun addEdge(src, dst, relativePose, infoMatrix: FloatArray)
    fun optimize(): Map<Int, Matrix4f>  // nodeId → optimized pose
```

**步骤：**
1. 构建误差函数：`E_edge = log(T_dst^-1 * T_edge * T_src)`
2. 6×6 块稀疏 Jacobian + 稀疏 Cholesky 求解正规方程
3. Levenberg-Marquardt 阻尼保证收敛
4. 迭代至误差收敛

预估 ~250 行。

---

## 第三批：网格操作 + 高级点云

### LoopSubdivision.kt

Loop 细分（Charles Loop 1987）。

```
fun loopSubdivide(vertices, indices, iterations=1):
    Pair<FloatArray, IntArray>
```

**步骤：**
1. 每条边的中点作为新顶点（记下两个关联面）
2. 原顶点更新：`v_new = (1-nβ)v + β Σ 近邻`，β = (5/8 - (3/8+1/4cos(2π/n))²)/n
3. 边界边用 1/2-1/2 规则
4. 每三角形 1→4 分裂，用新索引组装配

预估 ~120 行。

### QuickHull.kt

3D QuickHull（Barber et al. 1996）。

```
fun convexHull(points): Pair<FloatArray, IntArray>
```

**步骤：**
1. 选 6 个极值点（±x, ±y, ±z）构造初始四面体
2. 为每个面收集未被分配的外部点
3. 若某面有外部点 → 选取最远点 → 构建新面（地平线扩张）
4. 迭代至所有面都无外部点

预估 ~350 行。

### LaplacianDeformation.kt

微分坐标网格变形（Sorkine et al. 2004）。

```
fun deform(vertices, indices, handles: IntArray, handleTargets: Array<Vector3f>):
    FloatArray  // 新顶点坐标 xyz 平铺
```

**步骤：**
1. 预计算余切拉普拉斯矩阵 L（复用 SparseMatrix）
2. 计算微分坐标 δ_i = v_i - (1/d_i) Σ v_j（在全局坐标系）
3. 将手柄约束作为软约束加入：`min Σ||Lv' - δ||² + λ Σ||v'_h - h_target||²`
4. 用 CG 求解正规方程：`(L^T L + λ² I_handles) v' = b`
5. 返回变形后顶点坐标

预估 ~200 行。

### IssKeypoints.kt

固有形状签名关键点检测（Zhong 2009）。

```
fun detectISSKeypoints(points, salientRadius, nonMaxRadius,
    gamma21=0.975f, gamma32=0.975f, minNeighbors=5):
    IntArray  // 关键点下标
```

**步骤：**
1. 对每个点，用 salientRadius 内邻域计算 3×3 协方差矩阵
2. Jacobi 特征分解得 λ1 ≥ λ2 ≥ λ3
3. 过滤：λ2/λ1 < γ21（非退化）且 λ3/λ2 < γ32（显著形状变化）
4. 保留满足条件者，按 λ3 降序排序
5. 非极大抑制：在 nonMaxRadius 内只保留 λ3 最大者

预估 ~120 行。

### RansacPlane.kt

RANSAC 平面检测。

```
data class PlaneModel(val normal: Vector3f, val d: Float, val inliers: IntArray)

fun detectPlanes(points, distanceThreshold, maxIterations, minPoints):
    List<PlaneModel>
```

**步骤：**
1. 每轮随机取 3 点计算平面：(p2-p1)×(p3-p1) 为法线
2. 统计距离小于阈值的点数（内点）
3. 若内点数 > 当前最佳，保存模型
4. 支持迭代提取多平面（移除已确认的内点后重新 RANSAC）
5. 最后用全部内点 PCA 精化法线

预估 ~100 行。

---

## 集成方式

### SceneManager 新增方法

```
// 第一批
fun reconstructSurfacePoisson()           // Poisson 替代 Ball Pivoting
fun simplifySelectedMesh(targetRatio)      // QEM 简化选中网格
fun splitSelectedByComponents()            // 连通分量分离
fun clusterSelectedCloud(eps, minPts)      // DBSCAN 聚类

// 第二批
fun registerSelectedICPPlane()             // Point-to-Plane ICP
fun registerFastGlobal()                   // 全局配准
fun optimizePoseGraph()                    // 位姿图优化

// 第三批
fun subdivideSelectedMesh(iterations)      // Loop 细分
fun computeConvexHull()                    // 凸包
fun deformSelectedMesh(handles)            // Laplacian 变形
fun detectKeypoints()                      // ISS 关键点
fun detectPlanes()                         // RANSAC 平面检测
```

### 工作流复用

所有耗时操作在 `"BP-Reconstruct"` 线程池的后台线程运行，通过 `StatusMessageEvent` 推送进度，`Platform.runLater` 更新 UI。

### UI 集成

`MainMenuBar.kt` 的 Tools 菜单下扩展：
- 曲面重建 → 新增 Poisson 重建
- 网格处理 → 新增 QEM 简化、Loop 细分、Laplacian 变形、连通分量
- 点云处理 → 新增 DBSCAN、平面检测
- 配准 → 新增子菜单（Plane ICP、Fast Global、位姿图）
- 分析 → 新增凸包、ISS 关键点

---

## 测试

每个算法文件配有对应单元测试，使用已知输入验证输出不变量：
- Poisson：球面点云 → 球面三角网格，顶点法线朝外
- QEM：cube 8000 面 → 简化到 4000 面，简化后面数 ±2%
- Marching Cubes：已知球体标量场 → 三角网格顶点均在球面上
- CG 求解器：已知解的小型 SPD 系统，残差 < 1e-5
- ICP：已知旋转+平移的相同点云 → 恢复变换矩阵误差 < 1e-4
- DBSCAN：3 个分离簇 + 噪声 → 3 簇 + 噪声正确分类
- 连通分量：2 个不相连的面片 → 2 个分量
- 凸包：cube 顶点 → 12 个三角形面的凸包
- Loop 细分：四面体 → 细分后面数 = 16，顶点位置符合 Loop 规则

---

## 不纳入的范围

以下 Open3D 功能不予迁移：
- Tensor 引擎（依赖 CUDA 硬件）
- ML 操作（连续/稀疏卷积）— 需要 PyTorch/TensorFlow
- SLAM / RGB-D Odometry — 需要实时传感器
- 3D Gaussian Splatting — 需要 Vulkan Compute
- WebRTC 流式传输 — 与桌面工具定位不符
- Alpha Shapes — 需要 3D Delaunay 三角剖分（实现过于复杂，Poisson 已覆盖重建需求）
- TSDF 融合 — 需要 RGB-D 输入
- Colored ICP / Generalized ICP — Point-to-Plane ICP 对个人工具已满足精度需求
- UV 展开 — 对 3D 查看器非核心需求
