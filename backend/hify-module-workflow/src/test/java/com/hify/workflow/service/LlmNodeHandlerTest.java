package com.hify.workflow.service;

import com.hify.llm.dto.request.LlmCallLogRequest;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.response.LlmChatResponse;
import com.hify.llm.dto.response.LlmUsage;
import com.hify.llm.service.LlmCallLogService;
import com.hify.llm.service.LlmChatEndpoint;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.ModelService;
import com.hify.workflow.exception.WorkflowException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 大模型节点：调用参数拼装 + <b>成功与失败两条路径都落 llm_call_log</b>。
 */
class LlmNodeHandlerTest {

    private static final LlmChatEndpoint ENDPOINT = new LlmChatEndpoint(7L, 3L, "deepseek-chat",
            "https://api.deepseek.com/v1", "sk-secret", new BigDecimal("0.000001"), new BigDecimal("0.000002"));

    private final ModelService modelService = mock(ModelService.class);
    private final LlmClient llmClient = mock(LlmClient.class);
    private final LlmCallLogService callLogService = mock(LlmCallLogService.class);

    private final LlmNodeHandler handler = new LlmNodeHandler(modelService, llmClient, callLogService);

    @BeforeEach
    void setUp() {
        when(modelService.resolveChatEndpoint(7L)).thenReturn(ENDPOINT);
    }

    @Test
    @DisplayName("成功：返回 text/finishReason/usage，并按价格快照落库")
    void returnsTextAndRecordsSuccess() {
        when(llmClient.chat(any())).thenReturn(response("你好", "stop", 12L, 34L));

        Map<String, Object> output = handler.execute(context(config("7", "问：{{inputs.q}}")));

        assertThat(output).containsEntry("text", "你好").containsEntry("finishReason", "stop");
        assertThat(output.get("usage")).isEqualTo(Map.of("promptTokens", 12L, "completionTokens", 34L, "totalTokens", 46L));

        LlmCallLogRequest logged = captureLog();
        assertThat(logged.getStatus()).isEqualTo("SUCCESS");
        assertThat(logged.getAppId()).isEqualTo(100L);
        assertThat(logged.getProviderId()).isEqualTo(3L);
        assertThat(logged.getModelId()).isEqualTo(7L);
        assertThat(logged.getModelName()).isEqualTo("deepseek-chat");
        assertThat(logged.getPromptTokens()).isEqualTo(12L);
        assertThat(logged.getCompletionTokens()).isEqualTo(34L);
        assertThat(logged.getInputUnitPrice()).isEqualByComparingTo("0.000001");
        assertThat(logged.getOutputUnitPrice()).isEqualByComparingTo("0.000002");
        assertThat(logged.getErrorMsg()).isNull();
    }

    @Test
    @DisplayName("失败：异常照常抛出，但 llm_call_log 仍然落一条 FAILED（否则失败调用在用量报表里消失）")
    void recordsFailureAndRethrows() {
        when(llmClient.chat(any())).thenThrow(new RuntimeException("上游 429"));

        assertThatThrownBy(() -> handler.execute(context(config("7", "hi"))))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("429");

        LlmCallLogRequest logged = captureLog();
        assertThat(logged.getStatus()).isEqualTo("FAILED");
        assertThat(logged.getErrorMsg()).contains("429");
        assertThat(logged.getPromptTokens()).isZero();
    }

    @Test
    @DisplayName("记日志本身失败不能把一次成功的调用判成失败")
    void logFailureDoesNotBreakCall() {
        when(llmClient.chat(any())).thenReturn(response("你好", "stop", 1L, 1L));
        org.mockito.Mockito.doThrow(new RuntimeException("库挂了")).when(callLogService).record(any());

        assertThat(handler.execute(context(config("7", "hi")))).containsEntry("text", "你好");
    }

    @Test
    @DisplayName("提示词与模型按配置传给上游，且只发一条 user 消息（画布没有 system 字段）")
    void sendsResolvedPromptAsUserMessage() {
        when(llmClient.chat(any())).thenReturn(response("ok", "stop", 0L, 0L));

        handler.execute(context(config("7", "问：天气怎么样")));

        ArgumentCaptor<LlmChatRequest> captor = ArgumentCaptor.forClass(LlmChatRequest.class);
        verify(llmClient).chat(captor.capture());
        LlmChatRequest request = captor.getValue();
        assertThat(request.getBaseUrl()).isEqualTo(ENDPOINT.baseUrl());
        assertThat(request.getApiKey()).isEqualTo("sk-secret");
        assertThat(request.getModel()).isEqualTo("deepseek-chat");
        assertThat(request.getMessages()).singleElement()
                .satisfies(message -> {
                    assertThat(message.role()).isEqualTo("user");
                    assertThat(message.content()).isEqualTo("问：天气怎么样");
                });
    }

    @Test
    @DisplayName("未选择模型时报错")
    void rejectsBlankModelId() {
        assertThatThrownBy(() -> handler.execute(context(config("", "hi"))))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("未选择模型");
    }

    @Test
    @DisplayName("模型 id 非法时报错（前端把 Long 序列化成字符串，可能被改坏）")
    void rejectsMalformedModelId() {
        assertThatThrownBy(() -> handler.execute(context(config("abc", "hi"))))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("模型 id 非法");
    }

    @Test
    @DisplayName("提示词为空时报错")
    void rejectsBlankPrompt() {
        assertThatThrownBy(() -> handler.execute(context(config("7", ""))))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("提示词为空");
    }

    // ---------------- 构造 ----------------

    private LlmCallLogRequest captureLog() {
        ArgumentCaptor<LlmCallLogRequest> captor = ArgumentCaptor.forClass(LlmCallLogRequest.class);
        verify(callLogService).record(captor.capture());
        return captor.getValue();
    }

    private LlmChatResponse response(String content, String finishReason, long promptTokens, long completionTokens) {
        LlmUsage usage = new LlmUsage();
        usage.setPromptTokens(promptTokens);
        usage.setCompletionTokens(completionTokens);
        usage.setTotalTokens(promptTokens + completionTokens);
        return LlmChatResponse.builder().content(content).finishReason(finishReason).usage(usage).build();
    }

    private Map<String, Object> config(String modelId, String prompt) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("modelId", modelId);
        config.put("prompt", prompt);
        return config;
    }

    private NodeExecutionContext context(Map<String, Object> config) {
        return new NodeExecutionContext(1L, 100L, "llm_1", "llm", config,
                Map.of(), Map.of(), Map.of(), Map.of());
    }
}
