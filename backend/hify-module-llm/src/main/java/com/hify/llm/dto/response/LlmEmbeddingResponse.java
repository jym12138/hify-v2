package com.hify.llm.dto.response;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Embedding 结果。
 */
@Data
@Builder
public class LlmEmbeddingResponse {

    /** 每个输入文本对应的向量（float[]，维度随模型） */
    private List<float[]> embeddings;

    /** 实际使用模型 */
    private String model;

    /** 总 token 数 */
    private Integer totalTokens;
}
