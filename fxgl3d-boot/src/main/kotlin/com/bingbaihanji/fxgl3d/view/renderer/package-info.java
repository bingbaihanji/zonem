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
