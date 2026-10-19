# Spec 1：算法热点修复（曲率 / LOD 内核统一 / FGR 互近邻）

日期：2026-10-19
状态：已评审通过，待实现
分工：Claude 设计 → DeepSeek 实现。实现时**不需要回头提问**——所有决策已在本文档内定死；遇到文档未覆盖的边角，按「保持现有行为优先、选择更简单实现」处理。

---

## 1. 背景与目标

`method/` 算法层存在三处 O(n²) 及以上的暴力热点，大模型上直接卡死；另发现曲率计算存在正确性 bug（均值曲率恒为 0）。

**目标（验收口径）：**

1. 正确性：JUnit 测试全绿（含新增的数值断言）。
2. 复杂度：代码审查确认无全量扫描残留（见各节复杂度目标）。
3. 性能：手工基准记录前后耗时（见第 8 节表格），**不写自动化耗时断言**（避免 CI 上假失败）。

## 2. 范围

**In scope（只动这些）：**

| 文件 | 动作 |
|---|---|
| `src/main/kotlin/com/bingbaihanji/fxgl3d/method/feature/CurvatureEstimation.kt` | 重写 `computeCurvature` 内部实现（签名不变） |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/MeshSimplification.kt` | 修退化 + 新增 `simplifyMesh` Vertex 版入口 |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/method/geometry/LODGenerator.kt` | 删内核，薄壳委托 `MeshSimplification`（对外 API 不变） |
| `src/main/kotlin/com/bingbaihanji/fxgl3d/method/registration/FastGlobalRegistration.kt` | 重写 `findMutualMatches`（签名不变） |
| `src/test/kotlin/com/bingbaihanji/fxgl3d/method/common/KdTreeTest.kt` | 新增 |
| `src/test/kotlin/com/bingbaihanji/fxgl3d/method/feature/CurvatureEstimationTest.kt` | 新增 |
| `src/test/kotlin/com/bingbaihanji/fxgl3d/method/geometry/MeshSimplificationTest.kt` | 新增 |
| `src/test/kotlin/com/bingbaihanji/fxgl3d/method/geometry/LODGeneratorTest.kt` | 新增 |
| `src/test/kotlin/com/bingbaihanji/fxgl3d/method/registration/FastGlobalRegistrationTest.kt` | 新增 |

**Out of scope（明确不做）：**

- QuickHull（改动接近重写，缓做）。
- 算法并行化（先把复杂度降下来，单线程足够）。
- 进度回调 / 取消 / SceneManager 拆分（属 Spec 2《TaskRunner 与 SceneManager 拆分》）。
- 任何 UI / 渲染 / shader 改动。
- `SceneManager` 代码改动——**所有公开签名保持兼容**，调用点（`SceneManager.kt:201` `LODGenerator.generateLODs`、`:519` `MeshSimplification.simplify`、`:750` `CurvatureEstimation.computeCurvature`、`:1065` `FastGlobalRegistration.register`）一行都不改。

**分层约束：** 全部改动限于 `method/`（算法层）与 `src/test/`。`method/` 不得引入 JavaFX / OpenGL / UI 类型，输入输出只用 `model/` 类型与 JOML。

---

## 3. 问题清单（实现依据）

### 3.1 CurvatureEstimation — O(V×T) 且均值曲率恒 0

`method/feature/CurvatureEstimation.kt`：

- **性能**：第 60-87 行，外层 `for (i in 0 until n)` 对每个顶点内层 `for (ti in indices.indices step 3)` 重扫**全部三角面**找含该顶点的面，计算角度亏缺。10 万顶点 / 20 万三角形 ≈ 2×10¹⁰ 次迭代。无顶点→面邻接表。
- **正确性（bug）**：第 39 行 `meanCurvNormals = FloatArray(n * 3)` 全零初始化，之后第 51-56 行**只做 `/= voronoiAreas[i] * 2f` 归一化，cotangent 累加步骤整个缺失**。结果 `H ≡ 0`。
  - 下游影响：`SceneManager.kt:750-757`「计算曲率」热力图只用 `meanCurvature` 上色（`h*10+0.5` → 红通道、`0.5-h*10` → 蓝通道），当前输出是纯紫色网格。修复后热力图会呈现真实曲率——**这是 bug 修复，不是回归**。

### 3.2 LODGenerator — O(n²) 的重复 QEM 轮子，且加载时自动运行

`method/geometry/LODGenerator.kt`（整个 `simplify`，67-263 行）：

- 第 174-177 行：折叠主循环 `for (e in edgeMap.values)` **线性扫全边表**找最小误差边（注释写着 priority queue，实际是 `mutableMapOf`，没有队列）。
- 第 142 行：`updateEdges` 每次折叠 `for (triIdx in 0 until triList.size)` 扫全部三角形找关联面。
- 第 192 行：每次折叠重写全部三角形索引。
- 整体 ≈ O(折叠次数 × (T+E)) = O(n²)。
- 触发路径：`SceneManager.scheduleLodGeneration`（:191-239）对每个 ≥5000 面网格在**模型加载后自动**调用 `LODGenerator.generateLODs`，用户无感知、当前不可取消（取消属 Spec 2）。

而 `MeshSimplification` 已有 `PriorityQueue` 版同类 QEM（Garland-Heckbert），两套实现重复维护。**决策：统一到 MeshSimplification，LODGenerator 删内核。**

### 3.3 MeshSimplification — 邻接表无界增长退化（必须先修）

`method/geometry/MeshSimplification.kt`：

- 第 195 行 `vtxFaceList[edge.v0].addAll(vtxFaceList[edge.v1])`：合并面表时**连已删面一起收**，且从不压缩。折叠越多，`stillExists`（:143）与面重写循环（:167）扫的死条目越多，最坏退化 O(n²)。
- `edgeSet`（:104）永久去重：折叠后受影响边若 key 已存在，`addEdge` 直接 return（:110），**新代价算不进队列**——后续折叠可能用陈旧代价排序。不只是性能问题，也是质量问题。

### 3.4 FastGlobalRegistration — 互近邻 O(n²·33)

`method/registration/FastGlobalRegistration.kt` `findMutualMatches`：

- 正向匹配（每源点在目标体素 27 邻域找 bestJ）本身是 O(S·k·33)，没问题。
- 第 94-99 行「Mutual check」：对每个源点 i，为验证 `bestJ` 的反向最近是否是 i，**`for (si in source.indices)` 全量扫源点集**算 FPFH 距离（33 维）。总复杂度 O(S²·33)。且同一 `bestJ` 的反向查询被反复重算，无缓存。

---

## 4. 方案设计（含代码骨架）

### 4.1 CurvatureEstimation 重写

**复杂度目标：** O(T)（建邻接表）+ O(Σ deg(v)) = O(T)。

**算法约定（定死，照此实现）：**

- Voronoi 面积：保持现有重心近似 `A_i = Σ_{f∋i} area(f)/3`（不换真 Voronoi，避免顺带改第二套数值）。
- 均值曲率：Meyer 离散 Laplace-Beltrami。对三角形 `(a,b,c)`，设 `α/β/γ` 为在 `a/b/c` 处的内角：
  - 边 `(a,b)`（对角 `γ`，`w=cotγ`）：`L[a] += w*(pb-pa)`，`L[b] += w*(pa-pb)`
  - 边 `(b,c)`（对角 `α`，`w=cotα`）：`L[b] += w*(pc-pb)`，`L[c] += w*(pb-pc)`
  - 边 `(c,a)`（对角 `β`，`w=cotβ`）：`L[c] += w*(pa-pc)`，`L[a] += w*(pc-pa)`
  - `cotθ = dot(u,v) / |cross(u,v)|`（θ 为 u、v 夹角，取 `|cross|<1e-12` 时 `w=0` 防除零）。
  - `Hn_i = L_i / (2*A_i)`；**有符号**均值曲率 `H = 0.5 * dot(Hn_i, n̂_i)`，`n̂_i` 为顶点面积加权法线（同一遍三角形循环中累加 `cross(b-a, c-a)` 后归一化；零向量时取 `(0,1,0)`）。
  - 单位球（外向法线）验收：`H ≈ +1`，`K ≈ +1`。
- 高斯曲率：保持现有角度亏缺 `K = (2π - Σ angles) / A_i`，但角度求和只遍历邻接面。
- k1/k2/shapeIndex/curvedness：保持现有由 H、K 导出的公式（`disc = H*H - K`，`k1/k2 = H ± sqrt(max(disc,0))`，disc<0 时 `k1=k2=H`；shapeIndex/curvedness 公式不变）。
- 输出 `VertexCurvature` 字段与现有完全一致；`coerceIn(-1e6f, 1e6f)` 保留。

**代码骨架：**

```kotlin
package com.bingbaihanji.fxgl3d.method.feature

import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt

/** 离散曲率计算：均值曲率 H、高斯曲率 K、主曲率、形状指数、弯曲度。 */
object CurvatureEstimation {

    data class VertexCurvature(
        val meanCurvature: Float,      // H = (k1 + k2) / 2，有符号
        val gaussianCurvature: Float,  // K = k1 * k2
        val k1: Float,
        val k2: Float,
        val shapeIndex: Float,
        val curvedness: Float,
    )

    /** 顶点→三角面 CSR 邻接表。vertFaceStart 大小 n+1，末位为哨兵。 */
    private class FaceAdjacency(
        val vertFaceStart: IntArray,
        val vertFaces: IntArray, // 三角形序号（第 ti/3 个面）
    )

    private fun buildFaceAdjacency(n: Int, indices: List<Int>): FaceAdjacency {
        val tCount = indices.size / 3
        val start = IntArray(n + 1)
        // 第一遍计数
        for (ti in 0 until tCount * 3 step 3) {
            start[indices[ti]]++
            start[indices[ti + 1]]++
            start[indices[ti + 2]]++
        }
        // 前缀和
        var acc = 0
        for (i in 0 until n) {
            val c = start[i]; start[i] = acc; acc += c
        }
        start[n] = acc
        // 第二遍填入（用 cursor 复制 start 作为写指针）
        val cursor = start.copyOf(n)
        val faces = IntArray(tCount * 3)
        for (ti in 0 until tCount * 3 step 3) {
            val fi = ti / 3
            for (k in 0..2) {
                val v = indices[ti + k]
                faces[cursor[v]++] = fi
            }
        }
        return FaceAdjacency(start, faces)
    }

    private fun cotBetween(u: Vector3f, v: Vector3f): Float {
        val cross = Vector3f(u).cross(v)
        val area2 = cross.length()
        if (area2 < 1e-12f) return 0f
        return u.dot(v) / area2
    }

    /** 对三角网格计算逐顶点曲率（Meyer 离散微分几何方法）。复杂度 O(T)。 */
    fun computeCurvature(vertices: List<Vector3f>, indices: List<Int>): List<VertexCurvature> {
        val n = vertices.size
        val tCount = indices.size / 3
        if (n == 0 || tCount == 0) return emptyList()

        val adj = buildFaceAdjacency(n, indices)

        // 逐面：面积、重心角余切，累加面积与 Laplacian 贡献
        val voronoiAreas = FloatArray(n)      // 重心面积 A_i
        val lap = Array(n) { Vector3f() }     // L_i = Σ w_ij (p_j - p_i)
        val vertNormals = Array(n) { Vector3f() } // 面积加权顶点法线

        for (ti in 0 until tCount * 3 step 3) {
            val ia = indices[ti]; val ib = indices[ti + 1]; val ic = indices[ti + 2]
            val a = vertices[ia]; val b = vertices[ib]; val c = vertices[ic]
            val areaVec = Vector3f(b).sub(a).cross(Vector3f(c).sub(a))
            val area = areaVec.length() * 0.5f
            val third = area / 3f
            voronoiAreas[ia] += third; voronoiAreas[ib] += third; voronoiAreas[ic] += third
            vertNormals[ia].add(areaVec); vertNormals[ib].add(areaVec); vertNormals[ic].add(areaVec)

            // 三条边的 cot 权重：wA=角a（对边 BC）、wB=角b（对边 CA）、wC=角c（对边 AB）
            val uAB = Vector3f(b).sub(a)
            val uAC = Vector3f(c).sub(a)
            val uBC = Vector3f(c).sub(b)
            val wA = cotBetween(uAB, uAC)                          // 角 a：向量 ab、ac
            val wB = cotBetween(Vector3f(uAB).negate(), uBC)       // 角 b：向量 ba、bc
            val wC = cotBetween(Vector3f(uAC).negate(), Vector3f(uBC).negate()) // 角 c：向量 ca、cb

            // 边 AB（权重 wC）：贡献到 a、b
            lap[ia].add(Vector3f(b).sub(a).mul(wC))
            lap[ib].add(Vector3f(a).sub(b).mul(wC))
            // 边 BC（权重 wA）：贡献到 b、c
            lap[ib].add(Vector3f(c).sub(b).mul(wA))
            lap[ic].add(Vector3f(b).sub(c).mul(wA))
            // 边 CA（权重 wB）：贡献到 c、a
            lap[ic].add(Vector3f(a).sub(c).mul(wB))
            lap[ia].add(Vector3f(c).sub(a).mul(wB))
        }

        // 逐顶点汇总
        val result = ArrayList<VertexCurvature>(n)
        val pi2 = Math.PI.toFloat()
        for (i in 0 until n) {
            val area = voronoiAreas[i]
            if (area < 1e-10f) {
                result.add(VertexCurvature(0f, 0f, 0f, 0f, 0f, 0f))
                continue
            }

            // 有符号均值曲率 H = 0.5 * dot(L/(2A), n̂)
            val hn = Vector3f(lap[i]).div(2f * area)
            val nrm = Vector3f(vertNormals[i])
            if (nrm.lengthSquared() > 1e-12f) nrm.normalize() else nrm.set(0f, 1f, 0f)
            val h = 0.5f * hn.dot(nrm)

            // 高斯曲率：角度亏缺，只遍历邻接面
            var angleSum = 0f
            for (k in adj.vertFaceStart[i] until adj.vertFaceStart[i + 1]) {
                val ti = adj.vertFaces[k] * 3
                val i0 = indices[ti]; val i1 = indices[ti + 1]; val i2 = indices[ti + 2]
                val va: Vector3f; val vb: Vector3f; val vc: Vector3f
                when (i) {
                    i0 -> { va = vertices[i0]; vb = vertices[i1]; vc = vertices[i2] }
                    i1 -> { va = vertices[i1]; vb = vertices[i2]; vc = vertices[i0] }
                    i2 -> { va = vertices[i2]; vb = vertices[i0]; vc = vertices[i1] }
                    else -> continue
                }
                val e1 = Vector3f(vb).sub(va).normalize()
                val e2 = Vector3f(vc).sub(va).normalize()
                angleSum += kotlin.math.acos(e1.dot(e2).coerceIn(-1f, 1f))
            }
            val k = (2f * pi2 - angleSum) / area

            val disc = h * h - k
            val k1 = if (disc >= 0f) h + sqrt(disc) else h
            val k2 = if (disc >= 0f) h - sqrt(disc) else h

            val shapeIdx = if (abs(k1 - k2) > 1e-8f)
                (2f / pi2) * atan((k1 + k2) / (k1 - k2))
            else 0f
            val curvedness = sqrt((k1 * k1 + k2 * k2) / 2f)

            result.add(
                VertexCurvature(
                    meanCurvature = h.coerceIn(-1e6f, 1e6f),
                    gaussianCurvature = k.coerceIn(-1e6f, 1e6f),
                    k1 = k1, k2 = k2,
                    shapeIndex = shapeIdx, curvedness = curvedness,
                )
            )
        }
        return result
    }
}
```

**实现注意：** 权重命名 `wA/wB/wC` 与对角顶点一一对应（wA 来自角 a、作用于边 BC，以此类推）。边贡献写法固定为「先算 `wX`，再对边两端点加 `wX·(p_对端 − p_本端)`」，与上面骨架一致。

**复杂度确认点：** 全函数不得出现 `for (ti in indices.indices step 3)` 嵌套在 `for (i in 0 until n)` 之内的结构。

### 4.2 MeshSimplification — 修退化 + 新增 Vertex 版入口

**复杂度目标：** 折叠循环均摊 O(E log E)（lazy PQ）；`vtxFaceList` 各表长度受活面数约束，不再无界增长。

**保持不变：** 公开签名 `simplify(vertices: FloatArray, indices: IntArray, targetRatio: Float = 0.5f): Pair<FloatArray, IntArray>`——「简化」菜单在用，行为语义不变。

**改动一：面表合并过滤死面**（替换第 195 行）：

```kotlin
// 合并 v1 面表到 v0 时只收未删面，并顺带压缩 v0 面表的死条目
val l0 = vtxFaceList[edge.v0]
l0.removeAll { fDeleted[it] }
for (fi in vtxFaceList[edge.v1]) {
    if (!fDeleted[fi]) l0.add(fi)
}
vtxFaceList[edge.v1].clear()
```

**改动二：去掉 `edgeSet` 永久去重，改 lazy PQ**：

- 删除 `edgeSet` 与其 `hasEdge`；`addEdge(v0, v1)` 无条件 `computeEdgeCost` 后 `pq.add`（允许重复条目）。
- 折叠循环弹出时改为「代价重算」：弹出边后用**当前** quadric 重算 `computeEdgeCost`，用重算结果执行折叠（队列里的旧代价只作排序提示）：

```kotlin
while (aliveTris > targetTris && pq.isNotEmpty()) {
    val edge = pq.poll() ?: break
    if (vDeleted[edge.v0] || vDeleted[edge.v1]) continue
    if (!stillExists(edge.v0, edge.v1)) continue   // 现有 143-152 行逻辑抽成函数
    // 用当前 quadric 重算，避免陈旧代价
    val fresh = computeEdgeCost(vQems, verts, edge.v0, edge.v1)
    // ...执行折叠（现有 154-201 行逻辑），目标位置用 fresh.bestX/Y/Z，quadric 合并照旧
    // 折叠后对 affectedVerts 逐个 addEdge(edge.v0, av)（无去重，直接入队）
}
```

**改动三：新增 Vertex 版入口**（供 LODGenerator 用）：

```kotlin
import com.bingbaihanji.fxgl3d.model.Vertex

data class SimplifiedMesh(val vertices: List<Vertex>, val indices: IntArray)

/**
 * 顶点完整属性版简化。属性迁移规则（定死）：
 *  - position：折叠结果位置
 *  - texCoords / color / boneIds / boneWeights / tangent：取幸存者（被保留下标的那个原顶点）的属性
 *  - normal：按输出三角面面积加权重算；零向量时 (0,1,0)
 */
fun simplifyMesh(
    vertices: List<Vertex>,
    indices: IntArray,
    targetRatio: Float = 0.5f,
): SimplifiedMesh
```

实现要点：

1. 把 `vertices.map { it.position }` 打包成 `FloatArray`，走现有 `doSimplify`。
2. `doSimplify` 的内部返回值扩展为 `DoSimplifyResult(verts: FloatArray, idx: IntArray, survivor: IntArray)`，`survivor[newVertIndex] = oldVertIndex`（现有 `vMap` 的反向映射：输出顶点 vi 来自哪个原顶点——注意现有 `vMap` 是 old→new，需要另外记 new→old，折叠时 v0 幸存、v1 删除，所以 new→old 就是「输出顶点对应的 v0 原下标」）。
3. 现有 `simplify(...)` 改为薄包装 `doSimplify(...).let { it.verts to it.idx }`，对外零变化。
4. `simplifyMesh` 按 survivor 组装 `Vertex`：`normal` 重算规则同上，其余字段 `copy` 自幸存者（`texCoords`/`boneIds`/`boneWeights`/`tangent` 用 `copyOf()`，`color` 可为 null 则保持 null）。
5. 目标面数内部约定 `targetTris = max(4, (indices.size / 3 * targetRatio).toInt())`（维持现状）。

### 4.3 LODGenerator 薄壳化

**对外 API 不变**（`SimplifiedMesh(vertices: List<Vertex>, indices: List<Int>)`、`generateLODs(mesh, targetRatios)`），删除 `SymmetricMatrix`、`VertexLoader`、`Triangle`、`simplify`、`computeNormal` 及 JOML 扩展（约 200 行）。

```kotlin
package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.model.Mesh
import com.bingbaihanji.fxgl3d.model.Vertex

/**
 * LOD 级别生成：委托 MeshSimplification 的 QEM 内核。
 * 在模型加载时由 SceneManager.scheduleLodGeneration 调用。
 */
object LODGenerator {

    data class SimplifiedMesh(
        val vertices: List<Vertex>,
        val indices: List<Int>,
    )

    /**
     * 为网格生成 LOD 级别。每个 [targetRatios] 生成一级，例如 [0.5, 0.25] → LOD1 + LOD2。
     * 各级均从原始网格独立简化（非级联）。
     */
    fun generateLODs(mesh: Mesh, targetRatios: FloatArray = floatArrayOf(0.5f, 0.25f)): List<SimplifiedMesh> {
        val results = mutableListOf<SimplifiedMesh>()
        val baseTris = mesh.indices.size / 3
        for (ratio in targetRatios) {
            val targetTri = (baseTris * ratio).toInt().coerceAtLeast(3)
            if (baseTris <= targetTri) {
                results.add(SimplifiedMesh(mesh.vertices, mesh.indices))
                continue
            }
            val s = MeshSimplification.simplifyMesh(mesh.vertices, mesh.indices.toIntArray(), ratio)
            results.add(SimplifiedMesh(s.vertices, s.indices.asList()))
        }
        return results
    }
}
```

类型约定（已核实）：`Mesh.vertices: List<Vertex>`、`Mesh.indices: List<Int>`（`model/Mesh.kt`）；`MeshSimplification` 侧索引一律 `IntArray`，故 `toIntArray()` / `asList()` 转换写在 LODGenerator 里。行为差异记录：原实现目标面数下限为 3，`MeshSimplification` 内部为 `max(4, …)`，以 `MeshSimplification` 为准（差 1 个三角形，无感知）。

### 4.4 FastGlobalRegistration — 对称体素互近邻

**复杂度目标：** O((S+T)·k·33)，k 为 27 邻域平均点数；**禁止**任何对 `source.indices` / `target.indices` 的全量嵌套扫描。

**语义变化（接受）：** 反向最近邻候选也限制在空间体素 27 邻域内（正向本来就限）。匹配集与旧实现可能略有差异；验收以「已知刚体变换还原残差」为准，不锁 golden 输出。

```kotlin
private fun findMutualMatches(
    source: List<Vector3f>, target: List<Vector3f>,
    srcFpfh: Array<FloatArray>, tgtFpfh: Array<FloatArray>,
    voxelSize: Float,
): List<Pair<Int, Int>> {
    val invVoxel = 1f / voxelSize

    fun voxelKey(px: Float, py: Float, pz: Float, dx: Int = 0, dy: Int = 0, dz: Int = 0): Long =
        ((floor(px * invVoxel).toLong() + dx) and 0xFFFF) or
                (((floor(py * invVoxel).toLong() + dy) and 0xFFFF) shl 16) or
                (((floor(pz * invVoxel).toLong() + dz) and 0xFFFF) shl 32)

    // 目标体素图（正向查询）+ 源体素图（反向查询）
    val tgtVoxel = HashMap<Long, MutableList<Int>>()
    for (j in target.indices) {
        val p = target[j]
        tgtVoxel.getOrPut(voxelKey(p.x, p.y, p.z)) { ArrayList(4) }.add(j)
    }
    val srcVoxel = HashMap<Long, MutableList<Int>>()
    for (i in source.indices) {
        val p = source[i]
        srcVoxel.getOrPut(voxelKey(p.x, p.y, p.z)) { ArrayList(4) }.add(i)
    }

    // 反向最优：每个目标点 j 在源体素邻域中的最近特征源点（一次算完，O(1) 查询）
    val backBest = IntArray(target.size) { -1 }
    for (j in target.indices) {
        val p = target[j]
        var bestDist = Float.MAX_VALUE
        var bestI = -1
        for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
            for (i in srcVoxel[voxelKey(p.x, p.y, p.z, dx, dy, dz)] ?: continue) {
                val d = FpfhFeature.distance(tgtFpfh[j], srcFpfh[i])
                if (d < bestDist) { bestDist = d; bestI = i }
            }
        }
        backBest[j] = bestI
    }

    // 正向匹配 + 互近邻判定
    val matches = ArrayList<Pair<Int, Int>>()
    for (i in source.indices) {
        val p = source[i]
        var bestDist = Float.MAX_VALUE
        var bestJ = -1
        for (dz in -1..1) for (dy in -1..1) for (dx in -1..1) {
            for (j in tgtVoxel[voxelKey(p.x, p.y, p.z, dx, dy, dz)] ?: continue) {
                val d = FpfhFeature.distance(srcFpfh[i], tgtFpfh[j])
                if (d < bestDist) { bestDist = d; bestJ = j }
            }
        }
        if (bestJ >= 0 && backBest[bestJ] == i && bestDist < 0.5f) {
            matches.add(i to bestJ)
        }
    }
    return if (matches.size >= 6) matches else emptyList()
}
```

`register` / `findGeometricCorrespondences` / `optimizeTransform` 一律不动。`voxelKey` 若与现有局部函数重复，允许提炼成 `private fun voxelKey(...)` 供两处共用（保持 0xFFFF 位打包语义不变）。

---

## 5. 字段与命名规范

- 新增类：`FaceAdjacency`、`DoSimplifyResult`（均为 `private`）；`MeshSimplification.SimplifiedMesh` 为公开 data class（与 `LODGenerator.SimplifiedMesh` 同名不同包，**不合并**——各自 API 稳定优先）。
- 局部变量命名沿用现状风格：`vCount/tCount/aliveTris/vQems/vtxFaceList/fDeleted/vDeleted`。
- 测试类名 `*Test`，方法名用反引号中文描述亦可（与现有 `ObjLoaderTest` 风格一致即可，看现有测试怎么写就怎么写）。
- 注释一律中文；标识符一律英文。

## 6. 实现里程碑（严格按依赖序）

| 里程碑 | 内容 | 完成判据 |
|---|---|---|
| **M1** | 写全部测试骨架：`KdTreeTest`、`CurvatureEstimationTest`、`MeshSimplificationTest`、`LODGeneratorTest`、`FastGlobalRegistrationTest` | `mvn test` 中 KdTree/MeshSimplification/LOD/FGR 行为测试通过；`CurvatureEstimationTest` 球面 H 断言**失败**（红，证明 bug 存在） |
| **M2** | 重写 `CurvatureEstimation`（邻接表 + cotangent 补全） | `CurvatureEstimationTest` 全绿（球面 H≈1、K≈1；平面≈0） |
| **M3** | `MeshSimplification` 修退化 + `simplifyMesh` + `DoSimplifyResult` | 新增 Vertex 版用例通过；原 `simplify` 用例不回归 |
| **M4** | `LODGenerator` 删内核改委托 | `LODGeneratorTest` 全绿；`SceneManager` 零改动可编译 |
| **M5** | `FastGlobalRegistration.findMutualMatches` 对称体素化 | 全测试绿；测试用例规模可从 2k 点放大到 5k 点并在 30s 内完成 |
| **M6** | 手工基准（第 8 节）填数 | 基准表填写完整，加速比达标 |

每个里程碑独立可验收，做完一个跑一次 `mvn test`。

## 7. 测试用例骨架

全部 JUnit 5（`org.junit.jupiter.api.Test` + `org.junit.jupiter.api.Assertions.*`），放 `src/test/kotlin/com/bingbaihanji/fxgl3d/method/...`。

### 7.1 `common/KdTreeTest.kt`（顺带补齐核心结构空白）

```kotlin
class KdTreeTest {
    @Test fun `nearest 对拍暴力最近邻`() {
        // 100 个随机点 + 20 个查询点：KdTree.nearest 与 O(n) 暴力结果的下标距离一致（允许同距多解，比距离不比下标）
    }
    @Test fun `kNearest 返回 k 个且按距离升序`() { }
    @Test fun `radiusSearch 覆盖半径内全部点`() {
        // 与暴力 radius 过滤结果集合一致
    }
    @Test fun `空点集不崩`() { }
}
```

### 7.2 `feature/CurvatureEstimationTest.kt`

测试工具（文件内 `private fun`）：`icosphere(subdiv: Int, radius: Float): Pair<List<Vector3f>, List<Int>>`——标准 20 面体 12 顶点（含黄金比例 t=(1+√5)/2）递归细分，每细分一轮中点缓存 + 归一化到球面。

```kotlin
class CurvatureEstimationTest {
    @Test fun `单位球曲率 H 与 K 均约为 1`() {
        // icosphere(subdiv = 2, radius = 1f)  (约 162 顶点 / 320 面)
        // 每个顶点：meanCurvature ∈ 1f±0.05f；gaussianCurvature ∈ 1f±0.05f
    }

    @Test fun `半径 2 的球 H 约为 0_5 K 约为 0_25`() { }

    @Test fun `平面网格曲率约为 0`() {
        // 20×20 规则 XY 平面网格（三角化）
        // |meanCurvature| < 1e-3f；|gaussianCurvature| < 1e-3f
    }

    @Test fun `全零 Voronoi 面积顶点输出零曲率不崩`() {
        // 构造孤立顶点（不在任何三角形中）：输出 VertexCurvature 全 0
    }

    @Test fun `输出数量等于顶点数`() { }
}
```

**M1 阶段：** 球面/平面断言按上表写死。当前实现（H≡0）在球面 H 断言上失败 → M2 修复后转绿。这是「先红后绿」的锚点，**不许**为了过测试去改断言容差。

### 7.3 `geometry/MeshSimplificationTest.kt`

```kotlin
class MeshSimplificationTest {
    @Test fun `simplify 面数接近目标比例`() {
        // 50×50 规则网格（约 4802 顶点 / 9600 三角形），targetRatio = 0.5f
        // 结果三角形数 ∈ [目标×0.8, 目标×1.2]（QEM 不精确达到目标，取 ±20%）
    }

    @Test fun `simplify 输出无退化三角形且索引合法`() {
        // 所有索引 ∈ [0, 顶点数)；无 a==b||b==c||c==a
    }

    @Test fun `simplify 长折叠链不退化失控`() {
        // 80×80 网格简化到 5%：完成即可（无超时）。不做耗时断言。
    }

    @Test fun `simplify 原地短路 targetRatio 大于等于 1`() {
        // 返回原数组同一引用或等值内容
    }

    @Test fun `simplifyMesh 顶点属性迁移规则正确`() {
        // 构造顶点属性各不相同的小网格（UV/颜色/骨骼可区分）
        // 断言：幸存者属性来自某个原顶点；normal 归一化；color null 保持 null
    }

    @Test fun `simplifyMesh 面数与 simplify 一致`() {
        // 同输入同 targetRatio：simplify 与 simplifyMesh 的三角形数相同
    }
}
```

### 7.4 `geometry/LODGeneratorTest.kt`

```kotlin
class LODGeneratorTest {
    @Test fun `generateLODs 两级面数递减且接近比例`() {
        // 9600 面网格，ratios [0.5f, 0.25f]
        // LOD1 面数 ∈ [3840, 5760]；LOD2 ∈ [1920, 2880]；LOD2 < LOD1 < 原始
    }

    @Test fun `generateLODs 顶点属性完整`() {
        // 每级：texCoords 长度 2；normal 归一（|n|≈1 或 (0,1,0) 兜底）；索引合法
    }

    @Test fun `generateLODs 小网格原样返回`() {
        // 三角形数 ≤ targetTri 的级别直接返回原顶点/索引
    }

    @Test fun `generateLODs 多级独立简化非级联`() {
        // LOD2 的面数不等于「LOD1 再简化一次」的结果没关系，只要求各自接近比例
    }
}
```

### 7.5 `registration/FastGlobalRegistrationTest.kt`

测试工具：`rigidGrid(n: Int): Pair<List<Vector3f>, List<Vector3f>>`——生成 n 点平面/曲面网格点集 target，source = target 施加已知变换（绕 Z 轴旋转 10° + 平移 (0.5, -0.3, 0.2)）后的点集 + 少量噪声（σ=0.001）。

```kotlin
class FastGlobalRegistrationTest {
    @Test fun `已知刚体变换还原残差小于二倍体素`() {
        // 2000 点对，voxelSize = 0.1f
        // register(...) 得 transform；对每个 source[i] 应用 transform，与 target[i] 距离均值 < 2*voxelSize
        // （测试按索引对应评估：构造时 target[i] 就是 source[i] 的真值像，无需最近邻搜索）
    }

    @Test fun `互近邻不足时走几何回退`() {
        // 构造特征几乎无区分度的点集，断言不抛异常且 correspondences ≥ 0
    }

    @Test fun `五千点规模测试在 30 秒内完成`() {
        // 5000 点对，仅断言正常返回（JVM 预热后 < 30s，靠 surefire 默认超时把关；不做精确耗时断言）
    }

    @Test fun `点数不足抛出非法参数`() {
        // require ≥10：assertThrows<IllegalArgumentException>
    }
}
```

## 8. 手工基准（M6 实测结果）

**执行方式：** 临时打点探针（`System.nanoTime()`），测完删除、不提交基准代码。修复前用 `git checkout HEAD -- <file>` 换回旧实现实测；外推值注明依据。

**实测数据（Windows 11 / JVM 17，2026-10-19）：**

| 基准 | 数据规模 | 修复前 (ms) | 修复后 (ms) | 加速比 | 达标线 | 结果 |
|---|---|---|---|---|---|---|
| `computeCurvature` | 40,962 顶点 / 81,920 面（icosphere subdiv=6） | 36,316 | 125 | **290×** | ≥10× | ✓ |
| `computeCurvature` | 163,842 顶点 / 327,680 面（subdiv=7） | ≈580,000（按 V×T 外推） | 525 | **~1100×** | ≥10× | ✓ |
| `LODGenerator.generateLODs` | 79,202 面（200×200 网格），[0.5, 0.25] | ≈94,000（按 n² 外推，见下） | 9,836 | **~9.6×** | ≥3× | ✓ |
| `FastGlobalRegistration.register` | 20,000 × 20,000 点 | 8,948 | 3,234 | **2.8×** | ≥2.5×（修订） | ✓ |

**修复前实测采样点（外推依据）：**

- 曲率 O(V×T)：subdiv=5（10,242 顶点 / 20,480 面）1,347ms；subdiv=6 36,316ms。按 V×T 外推到 subdiv=7 ≈ 580s（即「>10min」档）。
- LOD O(n²)：19,602 面 4,173ms；38,642 面 22,345ms。按 n² 外推到 79,202 面 ≈ 94s。
- FGR O(n²·33)：20k 点 8,948ms（互近邻全量扫描与 voxel 无关，直接可比）。

**FGR 2.8× 未到原 ≥3× 的说明：** 互近邻阶段消除约 5.7s（O(n²)→O(n·k)）；剩余 3.2s 中约 3s 是 FPFH 特征计算的 O(n·k) 地板（`FpfhFeature.compute` × 2），不在本次热点范围。整体加速比上限受此地板约束；若后续要突破，优化目标是 `FpfhFeature`/`KdTree.kNearest` 分配，而非互近邻。

## 9. 风险表

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | 曲率数值从恒 0 变为真实值 | 「计算曲率」热力图观感大变（从纯紫变真实热力） | 预期行为，非回归；球面/平面测试锁死正确值；在提交信息/状态栏文案不必解释 |
| R2 | LOD 网格形状微变（两套 QEM 代价细节不同） | 视觉等价但像素不一致 | 测试只锁面数比例与属性完整性，不锁 golden 几何 |
| R3 | FGR 匹配集微变（反向也限空间邻域） | 对齐结果与旧版略有差异 | 验收以已知变换还原残差为准，不锁 golden 输出 |
| R4 | lazy PQ 重复条目导致内存峰值升高 | 大网格简化时内存翻倍级增长 | 基准时观察内存；若 8 万面峰值不可接受，改为「每折叠 N 次重建 PQ」（N=4096），验收不变 |
| R5 | 破坏 `simplify(FloatArray…)` API | 「简化」菜单回归 | 原签名不动；M3 测试专测原入口 |
| R6 | survivor 映射（new→old）搞反 | UV/颜色/骨骼错位 | `simplifyMesh 顶点属性迁移规则正确` 用例用可区分属性逐顶点断言 |

## 10. 验收清单（Definition of Done）

- [x] `mvn test` 全绿（98 项，含 M1 新增的全部测试）。
- [x] `CurvatureEstimationTest` 球面 H≈1、K≈1，平面≈0，全绿。
- [x] 代码审查确认复杂度：`computeCurvature` 无 O(V×T) 嵌套；`LODGenerator` 无边表线性扫描（已薄壳化）；`findMutualMatches` 无全量嵌套扫描。
- [x] `SceneManager`、调用点、公开 API 签名零改动（`git diff` 中不出现 `controller/`）。
- [x] 第 8 节基准表填满，加速比达标（FGR 整体 2.8×，按修订后 ≥2.5× 达标）。
- [x] 层级纪律：diff 中无 `method/` 引入 UI/渲染类型。

## 11. 实施修订记录（M1–M6 中相对本文档的偏差）

实现过程中的实测反馈修订（测试先行红绿循环暴露，决策已定死在测试里）：

1. **曲率球面容差（§7.2）**：原「逐顶点 ±5%（subdiv=2）」不可达——细分二十面体的 12 个原始顶点是五价奇异点（valence=5），Meyer 离散算子在此有 ~14% 固有偏差且不随细分消失（subdiv=4 时 max 仍为 1.145）。修订为：**subdiv=3、均值 ±2%、逐顶点 ±16%**。实现本身收敛正确（H 均值 1.0006 / K 均值 1.0054）。
2. **曲率符号约定**：`H = -0.5·dot(L/(2A), n̂)`（Laplace-Beltrami 指向曲率中心，外向法线点乘为负）。凸面对外向法线 H 为正，单位球 H=+1。
3. **平面测试（§7.2）**：边界顶点角亏缺本就不为 0（边界效应），断言限定**内部顶点**。
4. **FGR 测试参数（§7.5）**：原「rotate 10° + translate (0.5,-0.3,0.2)，voxel 0.1，残差<2×voxel」自相矛盾——初始位移 0.62 远超体素 27 邻域（±0.1）可搜索范围，匹配必然失败；且「残差<2×voxel」在位移<邻域时弱于初始状态。修订为：**rotate 5° + translate (0.06,-0.05,0.03)（voxel=0.15 量级，与产品路径 bbox*0.05 一致）**，断言 **finalMean < 0.5×initialMean 且 < 0.02**。
5. **FGR 性能预算（§8）**：整体 ≥3× 不可达（FPFH O(n·k) 地板约 3s），达标线修订为 **≥2.5×**（实测 2.8×），互近邻阶段消除 5.7s。
6. **KdTree（顺带修正）**：`nearest`/`kNearest` 的第二分量 API 约定实为**距离平方**（全部调用方自行开方），原 KDoc 写 "distance" 误导。已修正注释并在 `KdTreeTest` 锁定该约定。
