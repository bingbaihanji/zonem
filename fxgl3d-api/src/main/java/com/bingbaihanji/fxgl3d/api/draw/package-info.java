/**
 * 绘制后端端口接口：{@code Renderer}、{@code MeshHandle}、{@code GpuTaskQueue}。
 *
 * <p>更换绘制引擎时只需实现 {@code Renderer}（以及必要的 MeshHandle 实现）；
 * 渲染帧、材质、设置等数据结构统一放在 {@code api.structure}。</p>
 */
@NullMarked
package com.bingbaihanji.fxgl3d.api.draw;

import org.jspecify.annotations.NullMarked;
