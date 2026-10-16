package com.hify.llm.dto.request;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Embedding 调用入参（OpenAI 兼容 /embeddings）。
 */
@Data
@Builder
public class LlmEmbeddingRequest {

    /** 服务地址 */
    private String baseUrl;

    /** API Key */
    private String apiKey;

    /** 模型名（如 text-embedding-3-small） */
    private String model;

    /** 待向量化文本列表 */
    private List<String> input;
}
