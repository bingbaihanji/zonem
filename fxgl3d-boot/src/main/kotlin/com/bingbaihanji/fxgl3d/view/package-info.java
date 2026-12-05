/**
 * 视图层。
 *
 * <p>严格分为两个顶层隔离的子包：
 * <ul>
 *   <li>{@code view/ui} — JavaFX 用户界面控件（面板、菜单、工具栏、视口交互）</li>
 *   <li>{@code view/renderer} — OpenGL 渲染管线（渲染通道、后处理、视觉辅助）</li>
 * </ul>
 *
 * <h3>隔离规则</h3>
 * {@code view/ui/} 与 {@code view/renderer/} 禁止直接互相引用。
 * 跨域通信通过 {@code controller/} 或 {@code GlTaskQueue} 间接完成。
 */
package com.bingbaihanji.fxgl3d.view;
