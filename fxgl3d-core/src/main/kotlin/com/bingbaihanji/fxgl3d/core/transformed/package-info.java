/**
 * 算法 ↔ 视图数据转换层。
 *
 * <p>负责 {@code method/}（算法层）与 {@code view/}（视图层）之间的双向数据转换。
 * 所有跨层通信的数据对象均在此定义，上层不直接引用算法层类型。
 *
 * <h3>子包结构</h3>
 * <ul>
 *   <li>{@code converter} — 算法结果 ↔ 视图数据的双向转换器</li>
 *   <li>{@code dto} — 跨层通信的数据传输对象</li>
 *   <li>{@code validator} — 算法参数校验</li>
 * </ul>
 */
package com.bingbaihanji.fxgl3d.core.transformed;
