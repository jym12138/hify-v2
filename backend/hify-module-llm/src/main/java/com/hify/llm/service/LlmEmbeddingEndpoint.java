package com.hify.llm.service;

import java.math.BigDecimal;

/**
 * 向量化模型调用端点（服务端内部使用，跨模块传递调用凭据）。
 *
 * @param modelId        模型 id（llm_model.id）
 * @param providerId     提供商 id（llm_provider.id）
 * @param modelName      实际调用名（如 text-embedding-3-small）
 * @param baseUrl        服务地址（含 /v1）
 * @param apiKey         明文 Key（服务端调用上游用；严禁入日志/出参）
 * @param inputUnitPrice 输入单价快照（元/token；embedding 只有输入计费）
 */
public record LlmEmbeddingEndpoint(Long modelId, Long providerId, String modelName, String baseUrl,
                                   String apiKey, BigDecimal inputUnitPrice) {
}
