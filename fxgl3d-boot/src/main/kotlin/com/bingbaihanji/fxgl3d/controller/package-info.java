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
