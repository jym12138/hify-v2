package com.hify.chat.service;

import com.hify.knowledge.service.RetrievalHit;
import com.hify.knowledge.service.RetrievalService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话链路共用的 RAG 检索：内部对话（/api/v1/chat/stream）与开放接口
 * （/v1/open/chat/completions）共用同一份「检索 → 预算裁剪 → 降级」语义，
 * 差异只在「怎么把引用发给调用方」（内部是 reference 事件，开放接口是分片里的 references 字段）。
 *
 * <p>两条链路都必须用本类而不是各写一份：降级语义（检索失败不中断本轮对话、但必须显式告知）
 * 很细，复制一份必然漂移。</p>
 */
@Slf4j
@Component
public class ChatRagResolver {

    /** 检索失败时的降级原因（对外可见，措辞即契约） */
    private static final String DEGRADE_REASON = "知识库检索失败";

    private final RetrievalService retrievalService;
    private final RagContextBuilder ragContextBuilder;

    public ChatRagResolver(RetrievalService retrievalService,
                           @Value("${hify.chat.rag-token-budget:1500}") int ragTokenBudget) {
        this.retrievalService = retrievalService;
        this.ragContextBuilder = new RagContextBuilder(ragTokenBudget);
    }

    /**
     * 检索 + 预算裁剪。
     *
     * <p>降级策略：应用绑了知识库但检索抛错（embedding 服务不可用、知识库全停用等）时
     * 不中断本轮对话——返回空上下文继续无 RAG 作答，但 {@link RagOutcome#degradeReason()}
     * 非空，调用方必须显式告知使用者，否则会把「无依据的回答」误当成 RAG 结果。</p>
     *
     * @param kbIds 应用绑定的知识库 id（空 = 不启用 RAG，不发起检索）
     * @param query 检索用的查询文本（通常是本次提问）
     */
    public RagOutcome resolve(List<Long> kbIds, String query) {
        if (kbIds == null || kbIds.isEmpty() || query == null) {
            return new RagOutcome(RagContextBuilder.RagContext.EMPTY, null);
        }
        try {
            // topK / threshold / 同文档去重一律用知识库自身配置
            List<RetrievalHit> hits = retrievalService.retrieve(kbIds, query, null, null, null);
            return new RagOutcome(ragContextBuilder.build(hits), null);
        } catch (Exception e) {
            log.warn("知识检索失败，本轮降级为无 RAG 对话: kbIds={}", kbIds, e);
            return new RagOutcome(RagContextBuilder.RagContext.EMPTY, DEGRADE_REASON);
        }
    }

    /**
     * 引用来源载荷（顺序即 prompt 里的 {@code [n]} 编号，两者必须同源）。
     *
     * <p>不带块正文：前端/调用方点击引用时按需取快照，避免把首帧撑大。
     * id 一律转字符串，与项目「Long 序列化为字符串」的约定一致。</p>
     */
    public List<Map<String, Object>> buildSources(List<RetrievalHit> hits) {
        List<Map<String, Object>> sources = new ArrayList<>(hits.size());
        for (int i = 0; i < hits.size(); i++) {
            RetrievalHit hit = hits.get(i);
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("index", i + 1);
            source.put("segmentId", String.valueOf(hit.segmentId()));
            source.put("kbId", hit.kbId() == null ? null : String.valueOf(hit.kbId()));
            source.put("documentId", hit.documentId() == null ? null : String.valueOf(hit.documentId()));
            source.put("documentName", hit.documentName());
            source.put("titlePath", hit.titlePath());
            source.put("chunkIndex", hit.chunkIndex());
            source.put("score", hit.score());
            sources.add(source);
        }
        return sources;
    }

    /**
     * 检索结果。
     *
     * @param context       进入 prompt 的上下文（{@code kept()} 与引用编号同源）
     * @param degradeReason 降级原因；null = 未降级
     */
    public record RagOutcome(RagContextBuilder.RagContext context, String degradeReason) {

        public boolean degraded() {
            return degradeReason != null;
        }
    }
}
