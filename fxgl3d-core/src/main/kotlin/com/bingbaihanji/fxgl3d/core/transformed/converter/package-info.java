/**
 * 算法结果与视图数据之间的双向转换器。
 *
 * <p>正向转换（method → view）：将算法产生的点云/网格数据转换为可渲染的 SceneObject。
 * 反向提取（view → method）：从 Gizmo 拖拽、框选等 UI 交互中提取算法所需参数。
 */
package com.bingbaihanji.fxgl3d.core.transformed.converter;
