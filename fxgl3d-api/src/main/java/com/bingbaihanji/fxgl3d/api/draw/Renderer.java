package com.bingbaihanji.fxgl3d.api.draw;

import com.bingbaihanji.fxgl3d.api.structure.*;

/// 渲染后端端口。
///
/// `Renderer` 是 core 与具体绘制引擎之间的唯一边界：core 每帧构建 `RenderFrame`，
/// 由本接口的实现负责把帧数据绘制到宿主提供的表面。实现不得依赖 core 的
/// `SceneObject` / `SceneGraph` / 相机等业务类型。
///
/// 常见实现：
/// - `fxgl3d-draw-opengl`：OpenGL/LWJGL GPU 后端；
/// - CPU 软件光栅化（如 `BufferedImage`）；
/// - JavaFX `Canvas` 后端。
///
/// **线程模型**：`init`、`resize`、`render`、`dispose`、`createMesh`、`createLodMesh`、
/// `destroyMesh`、`updateSkinnedMesh`、`pollPickId`、`readPixels` 由宿主在渲染线程调用；
/// `requestPick`、`loadEnvironmentMap` 可从任意线程调用；`getStats` 返回快照，可跨线程读取。
/// `getGpuTasks()` 返回的队列线程安全，渲染线程在每帧开始时排空。
///
/// **实现约定**：
/// - 不创建窗口或图形上下文；窗口、表面与上下文由 gui/宿主负责。
/// - `render` 返回后不得继续持有 `RenderFrame`、`RenderItem`、`MaterialData` 等帧对象引用
///   （这些对象会被 core 复用）。
/// - 所有资源创建与销毁必须成对；`dispose` 后不得再调用其他方法。
/// - 实现不应抛出受检异常；后端错误应记录日志并尽量保持渲染循环可继续。
public interface Renderer {

    /// 初始化绘制后端。
    ///
    /// 由宿主在图形上下文/表面就绪后调用一次（例如 JavaFX `GLCanvas` 的初始化回调）。
    /// 实现可在此创建着色器程序、FBO、默认网格、拾取缓冲等内部资源，但**不能**创建窗口或上下文。
    ///
    /// **线程**：渲染线程。
    /// **生命周期**：只调用一次；`dispose()` 之后不得再次调用。
    void init();

    /// 通知后端视口表面的像素尺寸发生变化。
    ///
    /// 宿主在窗口/画布尺寸变化时调用，用于重建与尺寸相关的 FBO、后处理缓冲等。
    /// 帧中的 `RenderFrame.viewportWidth/Height` 是最终可视区域，实际绘制应以帧字段为准；
    /// 本方法只是尺寸变化提示，允许实现为空操作。
    ///
    /// **线程**：渲染线程，且与 `render` 串行调用。
    /// **参数**：
    /// - `width`：视口宽度（像素），应大于 0；
    /// - `height`：视口高度（像素），应大于 0。
    void resize(int width, int height);

    /// 执行一帧渲染。
    ///
    /// 这是后端的主入口：读取 `frame` 的相机矩阵、光源、渲染项、叠加层与设置，
    /// 完成清屏、阴影/IBL（如有）、几何绘制、后处理，并把结果输出到宿主表面。
    ///
    /// 实现应在帧开始时排空 `getGpuTasks()` 中的任务（网格上传、LOD 挂载、蒙皮更新等），
    /// 并保证任务恰好执行一次。核心每帧复用 `RenderFrame` 与 `RenderItem`，
    /// 因此本方法返回后不得保留对帧对象的引用。
    ///
    /// **线程**：渲染线程。
    /// **参数**：
    /// - `frame`：本帧的只读语义快照；调用期间有效，返回后可能被 core 复用。
    /// **实现建议**：
    /// - 捕获可恢复的后端异常并记录日志，避免单帧错误中断整个渲染循环；
    /// - 不要修改 `frame` 的内容（帧对象由 core 构建）。
    void render(RenderFrame frame);

    /// 释放后端持有的全部资源。
    ///
    /// 由宿主在表面销毁前调用（例如 `GLCanvas.onDispose`）。实现应释放网格、纹理、
    /// FBO、着色器、环境贴图、拾取缓冲等所有内部资源；调用后不得再执行渲染或资源操作。
    ///
    /// **线程**：渲染线程，且不得与 `render` 并发。
    /// **幂等性**：建议实现为幂等，重复调用不产生副作用。
    void dispose();

    /// 创建基础网格资源。
    ///
    /// 把 `data` 中的 CPU 顶点/索引数据上传或复制到后端私有资源，并返回不透明句柄。
    /// core 之后只通过句柄引用该网格，不再访问底层 VAO/VBO 或 CPU 缓冲。
    ///
    /// **线程**：渲染线程，或通过 `getGpuTasks()` 在渲染线程执行。
    /// **参数**：
    /// - `data`：顶点/索引缓冲、顶点格式与图元拓扑；`data.vertices` 通常非空。
    /// **返回**：非空 `MeshHandle`，由本后端解释；之后可用于 `createLodMesh`、`destroyMesh` 等。
    /// **资源约定**：实现必须在返回前完成数据消费；不得在返回后继续引用 `data` 的缓冲。
    MeshHandle createMesh(RenderMeshData data);

    /// 创建 LOD 网格资源。
    ///
    /// 与 `createMesh` 类似，但用于一个基础网格的 LOD 级别。若 `data.vertices` 为 `null`，
    /// 表示共享 `base` 的顶点缓冲，仅创建/上传索引数据（点云 LOD 的典型用法）。
    ///
    /// **线程**：渲染线程，或通过 `getGpuTasks()` 在渲染线程执行。
    /// **参数**：
    /// - `data`：LOD 顶点/索引数据；`data.vertices == null` 时复用 `base` 的顶点缓冲；
    /// - `base`：`createMesh` 返回的基础网格句柄，不能为空或已销毁。
    /// **返回**：非空 LOD 句柄；`RenderSubMesh.selectedLodIndex` 大于 0 时使用。
    /// **资源约定**：共享顶点缓冲的 LOD 句柄销毁时不得删除 `base` 的顶点缓冲。
    MeshHandle createLodMesh(RenderMeshData data, MeshHandle base);

    /// 销毁网格资源。
    ///
    /// 释放句柄关联的 VAO/VBO/EBO、索引缓冲以及该网格使用的材质纹理引用。
    /// 句柄可以是 `createMesh` 或 `createLodMesh` 的返回值；销毁后句柄不可再使用。
    ///
    /// **线程**：渲染线程，或通过 `getGpuTasks()` 在渲染线程执行。
    /// **参数**：
    /// - `handle`：待销毁的网格句柄；实现应容忍重复销毁或已失效句柄（记录日志即可）。
    void destroyMesh(MeshHandle handle);

    /// 更新蒙皮后的顶点缓冲。
    ///
    /// 用于 CPU 蒙皮：core 在 CPU 上完成骨骼变换与顶点更新后，把完整的顶点数据交给后端覆盖写入。
    /// 数据布局与创建网格时一致（`VertexFormat.STANDARD_16F`），长度应与句柄的顶点数匹配。
    ///
    /// **线程**：渲染线程。
    /// **参数**：
    /// - `handle`：`createMesh` 返回的基础网格句柄；
    /// - `vertexData`：完整顶点缓冲，调用期间有效；实现应在返回前完成上传/复制。
    void updateSkinnedMesh(MeshHandle handle, java.nio.FloatBuffer vertexData);

    /// 请求加载等距柱状投影的环境贴图（HDR/EXR）。
    ///
    /// 可从任意线程调用。实现通常只记录待加载路径，在渲染线程完成解码、GPU 上传与 IBL 预计算；
    /// 加载/失败状态通过 `getEnvironmentStatus()` 查询。新请求应替换旧的待加载项；
    /// 已有环境贴图在替换成功前可继续使用。
    ///
    /// **线程**：任意线程。
    /// **参数**：
    /// - `path`：HDR/EXR 文件路径；不支持或加载失败时状态置为 `FAILED`。
    void loadEnvironmentMap(String path);

    /// 返回当前环境贴图加载状态。
    ///
    /// **线程**：任意线程（实现应保证可见性，例如使用 volatile/原子快照）。
    /// **返回**：`NONE`（未请求）、`LOADING`、`READY` 或 `FAILED`。
    EnvironmentStatus getEnvironmentStatus();

    /// 热重载后端着色器程序。
    ///
    /// 供调试快捷键（如 F5）触发。实现应重新编译其着色器并替换旧程序；
    /// **编译失败时必须保留/回退到旧程序**，避免渲染器进入不可用状态。
    /// 软件后端没有着色器时可以安全地实现为空操作。
    ///
    /// **线程**：渲染线程，或通过 `getGpuTasks()` 在渲染线程执行。
    void reloadShaders();

    /// 请求一次屏幕拾取。
    ///
    /// 可从任意线程调用。坐标为视口像素坐标，原点在视口**左上角**，x 向右、y 向下；
    /// 实现需要自行转换为后端坐标系（例如 OpenGL 的左下角原点）。
    /// 只保留最近一次请求；实际拾取在渲染线程完成，结果通过 `pollPickId()` 获取。
    ///
    /// **线程**：任意线程。
    /// **参数**：
    /// - `x`：视口内像素 x 坐标，建议满足 `0 <= x < viewportWidth`；
    /// - `y`：视口内像素 y 坐标，建议满足 `0 <= y < viewportHeight`。
    void requestPick(int x, int y);

    /// 读取最近一次拾取结果。
    ///
    /// 必须在渲染线程调用（通常在 `render` 之后）。实现应消费待处理请求/结果并返回 pickId；
    /// 没有请求、没有命中或后端不支持拾取时返回 `-1`。
    /// pickId 由 core 分配，有效范围 `1..0xFFFFFF`；`0` 和 `-1` 保留为“无对象”。
    ///
    /// **线程**：渲染线程。
    /// **返回**：命中的 pickId；无结果返回 `-1`。
    int pollPickId();

    /// 读取当前帧缓冲的原始像素，用于截图。
    ///
    /// 图像为 RGBA8、行优先、原点在**左上角**；实现应负责从后端坐标系翻转。
    /// 该方法只负责读取，PNG 编码与文件写入由 gui 侧完成。
    ///
    /// **线程**：渲染线程。
    /// **返回**：`ImageData`；视口无效或后端不支持时返回宽高为 0 的空数据。
    ImageData readPixels();

    /// 返回渲染统计快照。
    ///
    /// 字段包含帧时间、绘制调用数、三角形/点数等；具体精度由后端决定。
    /// 返回值应是一次性快照，调用方可以跨线程读取。
    ///
    /// **线程**：任意线程。
    RenderStats getStats();

    /// 返回渲染线程任务队列。
    ///
    /// 非渲染线程可通过该队列提交网格上传、LOD 挂载、蒙皮更新等任务；渲染线程在每帧开始时排空。
    /// 队列必须线程安全，并保证每个任务恰好执行一次。
    ///
    /// 名称中的 `Gpu` 是历史命名；软件后端同样可以实现一个 CPU 任务队列。
    ///
    /// **线程**：任意线程读取引用；入队线程安全；任务在渲染线程执行。
    GpuTaskQueue getGpuTasks();
}
