# 模型树与部件拾取设计

**日期：** 2026-12-09

**目标：** OBJ 等模型加载后在左侧模型树中展示“实体 → 部件”层级；视口中 `Ctrl + 左键` 拾取最小部件，`Ctrl + Shift + 左键` 拾取整个实体。

## 范围

- 模型数据增加部件划分：OBJ 按 `o`/`g` 分组，同一对象组内不同材质仍拆成多个可渲染网格，但共享同一个部件。
- 左侧 `SceneTreePanel` 展示模型实体及其部件，树选择与视口拾取双向同步。
- GPU 拾取支持部件粒度；部件选中时只高亮该部件，实体选中时高亮整个对象。
- 保持 `Renderer` 接口不变，不拆分子 SceneObject，不复制几何与 GPU 缓冲。

## 非目标

- 不增加部件级显隐开关。
- 不增加部件级变换、材质编辑或属性面板。
- 不改变模型加载/导出的文件格式语义。
- 不引入新的渲染后端抽象或新的 Maven 模块。

## 数据模型

`Mesh` 增加可选 `partName`（默认空字符串）：

```kotlin
data class Mesh(
    val vertices: List<Vertex>,
    val indices: List<Int>,
    val renderMode: RenderMode = RenderMode.TRIANGLES,
    val materialIndex: Int = 0,
    val partName: String = "",
)
```

`Model` 由 `meshes` 派生部件列表，不新增构造参数：

```kotlin
data class ModelPart(
    val name: String,
    val meshIndices: List<Int>,
)
```

- `partName` 非空的网格按名称归为同一部件。
- `partName` 为空的网格各自单独成部件，名称为 `部件 N`。
- `Model.partIndexForMesh(meshIndex)` 返回网格所属部件下标，供拾取与树同步使用。

OBJ 解析规则：

- `o` 或 `g` 行更新当前部件名；两者都出现时以最后出现者为准。
- `usemtl` 只切换材质，不再单独决定部件。
- 面片按“当前部件 + 当前材质”收集；同一部件引用多个材质时，`assemble` 生成多个 `Mesh`，它们共享同一个 `partName`。
- 无 `o`/`g` 的 OBJ 视为一个部件，行为与现在一致。

其他格式：

- glTF 尽量使用 assimp 网格名作为 `partName`；空白名称退化为每网格一个部件。
- STL/PLY/PCD 等单网格格式显示一个部件，`Ctrl` 与 `Ctrl + Shift` 选择结果等价。

## 拾取 ID 分配

- `SceneGraph` 在对象入场景时分配：
  - 一个实体级 `pickId`（沿用现有 `SceneObject.pickId`）。
  - 每个部件一个 `pickId`，存入 `SceneObject.partPickIds: IntArray`。
- 实体与部件 ID 来自同一单调递增分配器，全局唯一，避免解析冲突。
- `SceneGraph.resolvePick(id)` 返回 `PickTarget(sceneObject, partIndex?)`：实体 ID 对应 `partIndex = null`，部件 ID 对应具体部件下标。

## 选择状态

`SceneManager` 的选择状态扩展为：

- `selectedObject`：当前实体。
- `selectedPartIndex: Int?`：`null` 表示整个实体，非空表示选中部件。

事件契约：

```kotlin
data class SelectionChangedEvent(
    val sceneObject: SceneObject?,
    val partIndex: Int? = null,
)
```

- `selectObject(obj)`：清空部件选择。
- `selectPart(obj, partIndex)`：同时选中实体与部件。
- 现有订阅方仍可只读取 `sceneObject`，保持兼容。

## 输入与拾取流程

- `InputHandler`：
  - `Ctrl + 左键` → `requestPick(..., selectPart = true)`。
  - `Ctrl + Shift + 左键` → `requestPick(..., selectPart = false)`。
- `RenderSubMesh` 增加 `pickId`；`GpuPicker` 对每个子网格写入其部件 ID，无部件 ID 时回退到实体 ID。
- `processPendingPick()` 解析 ID 后：
  - 部件模式且命中部件 → 选中该部件。
  - 实体模式 → 选中该部件所属实体。
  - 再次点击相同目标时取消选择，沿用现有切换行为。

## 高亮

- `RenderFrame` 增加 `selectedPartPickId`。
- 选中部件时，`OutlinePass` 只绘制该部件包含的网格；选中实体时绘制整个对象的全部子网格。
- Trackball 仍以实体为单位跟随。
- 渲染器接口 `Renderer` 不变。

## 左侧模型树

树结构：

```text
场景
└─ 模型实体（保留可见性复选框）
   ├─ 部件 1
   ├─ 部件 2
   └─ 部件 3
```

- 实体节点：显示模型名与上传状态；点击选中实体；保留右键“居中观察/删除”。
- 部件节点：显示 `o`/`g` 名称；同一部件含多个材质时追加材质名；点击选中该部件。部件节点不提供显隐复选框。
- 视口拾取发布 `SelectionChangedEvent` 后，树同步选中对应实体或部件节点，且不触发选择回环。
- 模型移除时同时清理实体节点、部件节点及映射。

## 涉及模块与依赖

| 模块 | 变更 |
|---|---|
| `fxgl3d-foundation` | `Mesh.partName`、`ModelPart`、`Model.parts` |
| `fxgl3d-api` | `RenderSubMesh.pickId`、`RenderFrame.selectedPartPickId` |
| `fxgl3d-analysis` | `ObjParserCore` 按部件分组；`GltfLoader` 可选写入网格名 |
| `fxgl3d-core` | `SceneObject.partPickIds`、`SceneGraph` ID 分配与解析、`SceneManager` 选择状态、`RenderFrameBuilder` 填充 |
| `fxgl3d-draw-opengl` | `GpuPicker` 按子网格写 ID、`OutlinePass` 部件高亮 |
| `fxgl3d-gui` | `SceneTreePanel` 部件层级、`InputHandler` 修饰键映射 |

依赖方向保持不变：`foundation` 不依赖上层；`api` 纯 Java 契约；`core` 不接触 JavaFX/OpenGL；`draw-opengl` 不依赖 core/gui/analysis；`gui` 只依赖 core/api。

## 验证

- `mvn -q -DskipTests compile` 通过。
- `bash scripts/check-architecture.sh` 通过。
- 人工验证：
  1. 加载 `D:\3D模型\女娲\女娲.obj`，左侧树出现模型实体及按 `o` 分组的部件。
  2. `Ctrl + 左键` 点击模型，只有对应部件出现轮廓，树选中对应部件。
  3. `Ctrl + Shift + 左键` 点击任意部件，整个模型实体出现轮廓，树选中实体节点。
  4. 点击树中的部件节点，视口仅该部件高亮；点击实体节点，整个实体高亮。
  5. 加载单网格 STL/PLY 模型，树显示一个部件，两种拾取方式结果一致。
