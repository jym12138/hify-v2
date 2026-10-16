package com.hify.workflow.service;

import com.hify.knowledge.service.RetrievalHit;
import com.hify.knowledge.service.RetrievalService;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识检索节点：在指定知识库内做一次向量检索，把命中内容拼成文本供下游拼 prompt。
 *
 * <p>配置（画布 {@code properties.config}）：{@code kbIds}（知识库 id 列表，前端为字符串数组）、
 * {@code query}（检索问题；<b>留空则回落到运行入参 {@code inputs.question}</b>，与画布提示一致）、
 * {@code topK}、{@code threshold}（可空，用知识库默认值）。</p>
 *
 * <p>输出：{@code {text, sources}}。{@code text} 是命中内容按序拼接（带序号，便于提示词引用）；
 * {@code sources} 是引用快照列表，字段与 {@code chat_message_reference} 一致。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeRetrievalNodeHandler implements WorkflowNodeHandler {

    /** 无命中时返回的空文本（下游拼 prompt 时不会因为 null 崩） */
    private static final String EMPTY_TEXT = "";

    private final RetrievalService retrievalService;

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.KNOWLEDGE_RETRIEVAL.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        List<Long> kbIds = parseKbIds(context);
        String query = resolveQuery(context);
        Integer topK = asInteger(context.config().get("topK"));
        Double threshold = asDouble(context.config().get("threshold"));

        List<RetrievalHit> hits;
        try {
            hits = retrievalService.retrieve(kbIds, query, topK, threshold, null);
        } catch (RuntimeException e) {
            // 检索失败多半是 embedding 调用挂了（向量库是本地 PG，不存在「暂时连不上」），
            // 瞬时故障值得重试；知识库不存在之类的确定性错误 wrap 会原样放行。
            throw LlmRetryClassifier.wrap(e);
        }
        log.info("工作流知识检索: nodeId={}, kbIds={}, 命中={}条", context.nodeId(), kbIds, hits.size());

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("text", joinContent(hits));
        output.put("sources", toSourceList(hits));
        return output;
    }

    /** 检索问题：配置留空则用运行入参的 question */
    private String resolveQuery(NodeExecutionContext context) {
        String query = asText(context.config().get("query"));
        if (StringUtils.hasText(query)) {
            return query;
        }
        String fallback = asText(context.inputs().get("question"));
        if (StringUtils.hasText(fallback)) {
            return fallback;
        }
        throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                "知识检索节点 " + context.nodeId() + " 未填写检索内容，且运行入参里没有 question 可回落");
    }

    private List<Long> parseKbIds(NodeExecutionContext context) {
        Object raw = context.config().get("kbIds");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "知识检索节点 " + context.nodeId() + " 未选择知识库");
        }
        List<Long> kbIds = new ArrayList<>(list.size());
        for (Object item : list) {
            try {
                kbIds.add(Long.valueOf(String.valueOf(item)));
            } catch (NumberFormatException e) {
                throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                        "知识检索节点 " + context.nodeId() + " 的知识库 id 非法: " + item, e);
            }
        }
        return kbIds;
    }

    /** 命中内容按序拼接：带序号与来源，便于模型在回答里标注引用 */
    private String joinContent(List<RetrievalHit> hits) {
        if (hits.isEmpty()) {
            return EMPTY_TEXT;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            RetrievalHit hit = hits.get(i);
            if (i > 0) {
                builder.append("\n\n");
            }
            builder.append('[').append(i + 1).append("] ");
            if (StringUtils.hasText(hit.documentName())) {
                builder.append(hit.documentName());
                if (StringUtils.hasText(hit.titlePath())) {
                    builder.append(" / ").append(hit.titlePath());
                }
                builder.append("：");
            }
            builder.append(hit.content() == null ? "" : hit.content());
        }
        return builder.toString();
    }

    private List<Map<String, Object>> toSourceList(List<RetrievalHit> hits) {
        List<Map<String, Object>> sources = new ArrayList<>(hits.size());
        for (RetrievalHit hit : hits) {
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("segmentId", hit.segmentId());
            source.put("kbId", hit.kbId());
            source.put("documentId", hit.documentId());
            source.put("documentName", hit.documentName());
            source.put("chunkIndex", hit.chunkIndex());
            source.put("titlePath", hit.titlePath());
            source.put("content", hit.content());
            source.put("score", hit.score());
            sources.add(source);
        }
        return sources;
    }

    private Integer asInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private Double asDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
