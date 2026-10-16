package com.hify.workflow.service;

import com.hify.knowledge.service.RetrievalHit;
import com.hify.knowledge.service.RetrievalService;
import com.hify.workflow.exception.WorkflowException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识检索节点：参数透传、query 回落、命中拼接与引用快照。
 */
class KnowledgeRetrievalNodeHandlerTest {

    private final RetrievalService retrievalService = mock(RetrievalService.class);

    private final KnowledgeRetrievalNodeHandler handler = new KnowledgeRetrievalNodeHandler(retrievalService);

    @Test
    @DisplayName("命中内容按序拼接（带序号与来源），并给出引用快照")
    void joinsHitsAndBuildsSources() {
        when(retrievalService.retrieve(any(), any(), any(), any(), any())).thenReturn(List.of(
                hit(11L, "手册.pdf", "第一章", "内容甲", 0.9),
                hit(12L, "手册.pdf", "第二章", "内容乙", 0.8)));

        Map<String, Object> output = handler.execute(context(config(List.of("5", "6"), "怎么用", 5, 0.5), Map.of()));

        assertThat(output.get("text")).isEqualTo("[1] 手册.pdf / 第一章：内容甲\n\n[2] 手册.pdf / 第二章：内容乙");
        List<Map<String, Object>> sources = sourcesOf(output);
        assertThat(sources).hasSize(2);
        assertThat(sources.get(0))
                .containsEntry("segmentId", 11L)
                .containsEntry("documentName", "手册.pdf")
                .containsEntry("content", "内容甲")
                .containsEntry("score", 0.9);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> sourcesOf(Map<String, Object> output) {
        return (List<Map<String, Object>>) output.get("sources");
    }

    @Test
    @DisplayName("无命中时 text 为空串（不是 null，下游拼接不会崩）")
    void returnsEmptyTextWhenNothingHit() {
        when(retrievalService.retrieve(any(), any(), any(), any(), any())).thenReturn(List.of());

        Map<String, Object> output = handler.execute(context(config(List.of("5"), "查不到", 5, 0.5), Map.of()));

        assertThat(output).containsEntry("text", "");
        assertThat(sourcesOf(output)).isEmpty();
    }

    @Test
    @DisplayName("query 留空时回落到运行入参的 question（与画布提示一致）")
    void fallsBackToInputQuestion() {
        when(retrievalService.retrieve(any(), any(), any(), any(), any())).thenReturn(List.of());

        handler.execute(context(config(List.of("5"), "", 5, 0.5), Map.of("question", "入参里的问题")));

        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(retrievalService).retrieve(any(), query.capture(), any(), any(), any());
        assertThat(query.getValue()).isEqualTo("入参里的问题");
    }

    @Test
    @DisplayName("query 留空且入参没有 question 时报错")
    void rejectsWhenQueryCannotBeResolved() {
        assertThatThrownBy(() -> handler.execute(context(config(List.of("5"), "", 5, 0.5), Map.of())))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("没有 question");
    }

    @Test
    @DisplayName("kbIds 为空时报错")
    void rejectsEmptyKbIds() {
        assertThatThrownBy(() -> handler.execute(context(config(List.of(), "问题", 5, 0.5), Map.of())))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("未选择知识库");
    }

    @Test
    @DisplayName("kbIds 是字符串数组（前端 Long 序列化），还原成 Long 并原样透传 topK/threshold")
    void passesKbIdsAsLongs() {
        when(retrievalService.retrieve(any(), any(), any(), any(), any())).thenReturn(List.of());

        handler.execute(context(config(List.of("5", "6"), "问题", 3, 0.7), Map.of()));

        verify(retrievalService).retrieve(eq(List.of(5L, 6L)), eq("问题"), eq(3), eq(0.7), any());
    }

    @Test
    @DisplayName("topK / threshold 未配置时传 null，交给知识库默认值")
    void passesNullForUnsetTuning() {
        when(retrievalService.retrieve(any(), any(), any(), any(), any())).thenReturn(List.of());

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("kbIds", List.of("5"));
        config.put("query", "问题");
        handler.execute(context(config, Map.of()));

        verify(retrievalService).retrieve(any(), any(), eq(null), eq(null), any());
    }

    // ---------------- 构造 ----------------

    private static RetrievalHit hit(Long segmentId, String documentName, String titlePath, String content, double score) {
        return new RetrievalHit(segmentId, 5L, 9L, documentName, 0, titlePath, content, score);
    }

    private static Map<String, Object> config(List<Object> kbIds, String query, Integer topK, Double threshold) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("kbIds", kbIds);
        config.put("query", query);
        config.put("topK", topK);
        config.put("threshold", threshold);
        return config;
    }

    private static NodeExecutionContext context(Map<String, Object> config, Map<String, Object> inputs) {
        return new NodeExecutionContext(1L, 100L, "kb_1", "knowledge_retrieval", config,
                inputs, Map.of(), Map.of(), Map.of());
    }
}
