package com.bingbaihanji.fxgl3d.core.transformed.dto

/**
 * 算法返回结果 DTO。
 *
 * @property success 是否执行成功
 * @property message 结果描述或错误信息
 * @property outputModelNames 输出模型在场景中的名称列表（供 UI 展示）
 */
data class ProcessingResult(
    val success: Boolean,
    val message: String = "",
    val outputModelNames: List<String> = emptyList(),
)
