package com.hify.knowledge.service;

import java.util.List;

/**
 * 知识检索（pgvector 余弦相似度）。
 *
 * <p>下一轮 chat 接入 RAG 时直接调用本接口：检索结果字段与
 * {@code chat_message_reference} 引用快照一一对应。</p>
 */
public interface RetrievalService {

    /**
     * 检索。
     *
     * <p>流程（tech-solutions §3.7）：query 向量化 → 召回 2×topK → 阈值过滤 → 同文档去重 → 取 topK。</p>
     *
     * @param kbIds            检索范围（非空）
     * @param query            检索问题
     * @param topK             返回块数（null 用知识库配置）
     * @param threshold        相似度阈值（null 用知识库配置）
     * @param perDocumentLimit 同文档最多保留块数（null 用默认 2；0 表示不去重）
     * @return 命中列表（按相似度降序；无命中返回空列表，不抛异常）
     */
    List<RetrievalHit> retrieve(List<Long> kbIds, String query, Integer topK, Double threshold,
                                Integer perDocumentLimit);
}
