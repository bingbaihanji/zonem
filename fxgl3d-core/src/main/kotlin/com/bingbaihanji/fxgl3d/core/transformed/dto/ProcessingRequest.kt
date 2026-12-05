package com.bingbaihanji.fxgl3d.core.transformed.dto

/**
 * 算法调用请求 DTO。
 *
 * @property algorithm 算法标识（如 "ball_pivoting", "icp_align", "poisson_reconstruction"）
 * @property parameters 算法参数键值对
 * @property sourceObjectNames 输入数据来源的场景对象名称列表
 */
data class ProcessingRequest(
    val algorithm: String,
    val parameters: Map<String, Any> = emptyMap(),
    val sourceObjectNames: List<String> = emptyList(),
)
