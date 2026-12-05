/// # fxgl3d-api — 跨层契约模块
///
/// 本模块是 fxgl3d 的**纯 Java 契约层**，只定义跨层接口与数据结构，不包含任何绘制、
/// 平台或框架实现，也不依赖 JavaFX / LWJGL / Gson。
///
/// 依赖方向：`api → foundation`；实现模块（core / draw-opengl / analysis / gui）依赖本模块。
///
/// ## 包结构
///
/// | 包 | 职责 |
/// | --- | --- |
/// | `api.draw` | 绘制后端端口接口：`Renderer`、`MeshHandle`、`GpuTaskQueue` |
/// | `api.structure` | 渲染帧/材质/光源/设置/统计等纯数据契约 |
/// | `api.loader` | 模型加载/导出 SPI 与注册表 |
/// | `api.platform` | UI 线程调度端口 `UiDispatcher` |
///
/// ## 更换绘制引擎
///
/// 绘制后端只需要实现 `api.draw` 中的接口：
///
/// 1. 实现 `Renderer`；
/// 2. 实现自己的 `MeshHandle`（例如 CPU 软件渲染可在句柄中保存 `RenderMeshData` 的顶点/索引）；
/// 3. 消费 `api.structure` 的 `RenderFrame` / `RenderItem` / `MaterialData` / `RenderSettings` 等数据。
///
/// 现有 OpenGL 后端位于 `fxgl3d-draw-opengl`，是实现 `Renderer` 的一个示例。
/// core / algorithm / analysis 不需要知道具体绘制 API。
///
/// ```java
/// public interface Renderer {
///     void init();
///     void resize(int width, int height);
///     void render(RenderFrame frame);
///     void dispose();
///     // 资源创建/销毁、拾取、截图、统计见完整接口
/// }
/// ```
///
/// ### 软件后端说明
///
/// 使用 `BufferedImage` 或 JavaFX `Canvas` 实现软件渲染时：
///
/// - `createMesh` / `createLodMesh` 在 `MeshHandle` 中保存 CPU 顶点与索引；
/// - `render` 从 `RenderFrame` 读取相机、光源、材质和 `RenderItem`，自行光栅化；
/// - `reloadShaders`、`loadEnvironmentMap` 等能力可安全 no-op 或按后端实现；
/// - `readPixels` 返回 `ImageData`；GUI 侧需要一个对应的视口适配器
///   （例如 `ImageView` / `Canvas`）来显示软件渲染结果，见 gui 模块。
///
/// ## 线程与资源
///
/// - `Renderer.init/resize/render/dispose/createMesh/destroyMesh/updateSkinnedMesh`
///   在渲染线程调用；
/// - 非渲染线程通过 `GpuTaskQueue` 提交任务，由渲染线程排空；
/// - `RenderFrame` / `RenderItem` / `OverlayData` 由 core 复用并在渲染线程消费；
/// - `RenderSettings` / `LightData` 等为不可变快照。
///
/// ## 约定
///
/// - 本模块只允许 Java 源码；
/// - 不引入 JavaFX / LWJGL / Gson；
/// - `@NullMarked` 在各子包 `package-info.java` 中声明；
/// - 契约变更需同步所有实现模块并运行 `scripts/check-architecture.sh`。
package com.bingbaihanji.fxgl3d.api;
