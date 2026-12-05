/**
 * 计算机视觉与几何处理算法层。
 *
 * <p>本层提供纯粹的算法实现，不依赖任何 UI 框架（JavaFX、OpenGL）。
 * 输入/输出仅使用 {@code model/} 包中的数据类型和 JOML 数学类型。
 *
 * <h3>子包结构</h3>
 * <ul>
 *   <li>{@code geometry} — 曲面重建与网格操作</li>
 *   <li>{@code registration} — 点云配准与位姿图优化</li>
 *   <li>{@code feature} — 特征描述子、法线估计与曲率计算</li>
 *   <li>{@code cloud} — 点云预处理与操作</li>
 *   <li>{@code common} — 基础数据结构与数学工具</li>
 * </ul>
 */
package com.bingbaihanji.fxgl3d.method;
