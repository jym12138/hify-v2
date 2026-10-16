package com.hify.knowledge.service;

import java.util.List;

/**
 * 文本向量化（封装 llm 模块的 OpenAI 兼容适配器：批量、重试、维度校验）。
 */
public interface EmbeddingService {

    /** 单条文本向量化（检索 query 用） */
    float[] embedOne(Long embeddingModelId, String text);

    /**
     * 批量向量化（顺序与入参一一对应）。
     *
     * <p>内部分批（默认 32/批）+ 失败重试（默认 3 次，指数退避）；维度与库表不符直接报错。</p>
     */
    List<float[]> embedBatch(Long embeddingModelId, List<String> texts);
}
