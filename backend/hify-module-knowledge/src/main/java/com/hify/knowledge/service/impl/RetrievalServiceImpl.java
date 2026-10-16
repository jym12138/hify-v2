package com.hify.knowledge.service.impl;

import com.hify.knowledge.domain.Document;
import com.hify.knowledge.domain.DocumentSegment;
import com.hify.knowledge.domain.KnowledgeBase;
import com.hify.knowledge.enums.KnowledgeBaseStatusEnum;
import com.hify.knowledge.enums.KnowledgeErrorCode;
import com.hify.knowledge.exception.KnowledgeException;
import com.hify.knowledge.mapper.DocumentMapper;
import com.hify.knowledge.mapper.DocumentSegmentMapper;
import com.hify.knowledge.mapper.KnowledgeBaseMapper;
import com.hify.knowledge.service.EmbeddingService;
import com.hify.knowledge.service.RetrievalHit;
import com.hify.knowledge.service.RetrievalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 检索实现（tech-solutions §3.7：query 向量化 → 召回 2×topK → 阈值过滤 → 同文档去重 → 取 topK）。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>召回放大</b>：先去阈值再截断会把「勉强过线」的块挤掉，故召回 {@code 2 × topK}（上限 100）留出过滤余量；</li>
 *   <li><b>同文档去重</b>：相邻块内容高度重叠，同一文档默认只留 2 块，避免引用列表被单篇文档刷屏；</li>
 *   <li><b>空结果不报错</b>：无命中或全被阈值过滤都返回空列表，由调用方（下一轮 chat）决定是否拼 RAG 上下文。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetrievalServiceImpl implements RetrievalService {

    /** 召回条数上限（HNSW 单次扫描上限，防止大 topK 拖慢检索） */
    private static final int MAX_RECALL = 100;

    private static final int MAX_TOP_K = 20;
    private static final int DEFAULT_TOP_K = 5;
    private static final double DEFAULT_THRESHOLD = 0.5;
    private static final int DEFAULT_PER_DOCUMENT_LIMIT = 2;

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentMapper documentMapper;
    private final DocumentSegmentMapper documentSegmentMapper;
    private final EmbeddingService embeddingService;

    @Override
    public List<RetrievalHit> retrieve(List<Long> kbIds, String query, Integer topK, Double threshold,
                                       Integer perDocumentLimit) {
        if (kbIds == null || kbIds.isEmpty()) {
            throw new KnowledgeException(KnowledgeErrorCode.RETRIEVAL_PARAM_INVALID, "至少指定一个知识库");
        }
        if (!StringUtils.hasText(query)) {
            throw new KnowledgeException(KnowledgeErrorCode.RETRIEVAL_PARAM_INVALID, "检索内容不能为空");
        }

        List<KnowledgeBase> knowledgeBases = knowledgeBaseMapper.selectBatchIds(kbIds);
        if (knowledgeBases.isEmpty()) {
            throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_NOT_FOUND, "知识库不存在: " + kbIds);
        }
        List<KnowledgeBase> enabled = knowledgeBases.stream()
                .filter(kb -> KnowledgeBaseStatusEnum.ENABLED.name().equals(kb.getStatus()))
                .toList();
        if (enabled.isEmpty()) {
            throw new KnowledgeException(KnowledgeErrorCode.KNOWLEDGE_BASE_DISABLED, "知识库均已停用: " + kbIds);
        }

        // 多库检索以第一个配了模型的库为准（embedding 模型决定向量空间，混用不同模型结果不可比）
        KnowledgeBase primary = enabled.stream()
                .filter(kb -> kb.getEmbeddingModelId() != null)
                .findFirst()
                .orElseThrow(() -> new KnowledgeException(KnowledgeErrorCode.EMBEDDING_MODEL_NOT_CONFIGURED,
                        "知识库未配置向量化模型: " + kbIds));
        long mixed = enabled.stream().filter(kb -> !primary.getEmbeddingModelId().equals(kb.getEmbeddingModelId()))
                .count();
        if (mixed > 0) {
            log.warn("多知识库检索使用了不同的向量化模型，跨库分数不可比: primary={}, 不一致库数={}",
                    primary.getEmbeddingModelId(), mixed);
        }

        int effectiveTopK = clampTopK(topK == null ? primary.getTopK() : topK);
        double effectiveThreshold = threshold != null ? threshold
                : (primary.getThreshold() == null ? DEFAULT_THRESHOLD : primary.getThreshold());
        int effectivePerDocument = perDocumentLimit == null ? DEFAULT_PER_DOCUMENT_LIMIT : perDocumentLimit;

        float[] vector = embeddingService.embedOne(primary.getEmbeddingModelId(), query);
        int recall = Math.min(effectiveTopK * 2, MAX_RECALL);
        List<DocumentSegment> candidates = documentSegmentMapper.selectByVector(
                enabled.stream().map(KnowledgeBase::getId).toList(), PgVectorCodec.toLiteral(vector), recall);

        List<DocumentSegment> hits = filterByThreshold(candidates, effectiveThreshold);
        hits = dedupByDocument(hits, effectivePerDocument);
        if (hits.size() > effectiveTopK) {
            hits = hits.subList(0, effectiveTopK);
        }
        List<RetrievalHit> result = toHits(hits);
        log.info("检索完成: kbIds={}, topK={}, threshold={}, 召回={}, 命中={}",
                kbIds, effectiveTopK, effectiveThreshold, candidates.size(), result.size());
        return result;
    }

    /** 阈值过滤（分数已由 SQL 计算为 1 - 余弦距离，越大越相关） */
    private List<DocumentSegment> filterByThreshold(List<DocumentSegment> candidates, double threshold) {
        return candidates.stream()
                .filter(segment -> segment.getScore() != null && segment.getScore() >= threshold)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /**
     * 同文档去重：按分数序扫描，每文档最多保留 {@code perDocumentLimit} 块；0 表示不去重。
     *
     * <p>用 LinkedHashMap 计数以保持原有相似度顺序（下游按序编号 [1][2] 引用）。</p>
     */
    private List<DocumentSegment> dedupByDocument(List<DocumentSegment> hits, int perDocumentLimit) {
        if (perDocumentLimit <= 0) {
            return hits;
        }
        Map<Long, Integer> counters = new LinkedHashMap<>();
        List<DocumentSegment> deduped = new ArrayList<>(hits.size());
        for (DocumentSegment hit : hits) {
            int used = counters.merge(hit.getDocumentId(), 1, Integer::sum);
            if (used <= perDocumentLimit) {
                deduped.add(hit);
            }
        }
        return deduped;
    }

    /** 回填文档名（不 JOIN，保持向量 SQL 的计划简单，见 DocumentSegmentMapper.xml 注释） */
    private List<RetrievalHit> toHits(List<DocumentSegment> segments) {
        if (segments.isEmpty()) {
            return List.of();
        }
        List<Long> documentIds = segments.stream().map(DocumentSegment::getDocumentId).distinct().toList();
        Map<Long, String> names = documentMapper.selectBatchIds(documentIds).stream()
                .collect(Collectors.toMap(Document::getId, Document::getName, (a, b) -> a));

        List<RetrievalHit> hits = new ArrayList<>(segments.size());
        for (DocumentSegment segment : segments) {
            hits.add(new RetrievalHit(segment.getId(), segment.getKbId(), segment.getDocumentId(),
                    names.get(segment.getDocumentId()), segment.getChunkIndex(), segment.getTitlePath(),
                    segment.getContent(), segment.getScore()));
        }
        return hits;
    }

    private int clampTopK(Integer topK) {
        if (topK == null || topK < 1) {
            return DEFAULT_TOP_K;
        }
        return Math.min(topK, MAX_TOP_K);
    }
}
