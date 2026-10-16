package com.hify.workflow.service;

import com.hify.llm.dto.request.LlmCallLogRequest;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmMessage;
import com.hify.llm.dto.response.LlmChatResponse;
import com.hify.llm.dto.response.LlmUsage;
import com.hify.llm.service.LlmCallLogService;
import com.hify.llm.service.LlmChatEndpoint;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.ModelService;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 大模型节点：按配置的模型调用一次非流式对话。
 *
 * <p>配置（画布 {@code properties.config}）：{@code modelId}（CHAT 类型模型 id，前端 Long 序列化为字符串）、
 * {@code prompt}（提示词，变量已由引擎解析）。</p>
 *
 * <p>输出：{@code {text, finishReason, usage}}。</p>
 *
 * <p><b>成本</b>：成功与失败两条路径都写 {@code llm_call_log}（价格快照），口径与 chat 一致
 * （见 {@code ChatServiceImpl#recordCallLog}）。失败时也要落库，否则失败的调用在用量报表里凭空消失。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmNodeHandler implements WorkflowNodeHandler {

    private final ModelService modelService;
    private final LlmClient llmClient;
    private final LlmCallLogService llmCallLogService;

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.LLM.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        String rawModelId = asText(context.config().get("modelId"));
        if (!StringUtils.hasText(rawModelId)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "大模型节点 " + context.nodeId() + " 未选择模型");
        }
        Long modelId = parseModelId(context.nodeId(), rawModelId);

        String prompt = asText(context.config().get("prompt"));
        if (!StringUtils.hasText(prompt)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "大模型节点 " + context.nodeId() + " 的提示词为空");
        }

        LlmChatEndpoint endpoint = modelService.resolveChatEndpoint(modelId);
        LlmChatRequest request = LlmChatRequest.builder()
                .baseUrl(endpoint.baseUrl())
                .apiKey(endpoint.apiKey())
                .model(endpoint.modelName())
                .messages(List.of(LlmMessage.user(prompt)))
                .build();

        long startMs = System.currentTimeMillis();
        LlmChatResponse response;
        try {
            response = llmClient.chat(request);
        } catch (RuntimeException e) {
            recordCallLog(context, endpoint, "FAILED", e.getMessage(), null, startMs);
            // 瞬时故障（连接失败 / 429 / 5xx）包成可重试类型，其余原样抛出。
            // 注意每次重试都会写一条 llm_call_log——这是正确的计费口径（每次都真的花了 token），
            // 所以一个重试 3 次的节点会留下 N-1 条 FAILED + 1 条 SUCCESS，不做去重。
            throw LlmRetryClassifier.wrap(e);
        }
        recordCallLog(context, endpoint, "SUCCESS", null, response.getUsage(), startMs);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("text", response.getContent());
        output.put("finishReason", response.getFinishReason());
        output.put("usage", toUsageMap(response.getUsage()));
        return output;
    }

    /** 写 llm_call_log（价格快照，只增） */
    private void recordCallLog(NodeExecutionContext context, LlmChatEndpoint endpoint, String status,
                               String errorMsg, LlmUsage usage, long startMs) {
        try {
            llmCallLogService.record(LlmCallLogRequest.builder()
                    .appId(context.appId())
                    .providerId(endpoint.providerId())
                    .modelId(endpoint.modelId())
                    .modelName(endpoint.modelName())
                    .promptTokens(usage == null ? 0L : usage.getPromptTokens())
                    .completionTokens(usage == null ? 0L : usage.getCompletionTokens())
                    .inputUnitPrice(endpoint.inputUnitPrice())
                    .outputUnitPrice(endpoint.outputUnitPrice())
                    .status(status)
                    .errorMsg(errorMsg)
                    .latencyMs((int) (System.currentTimeMillis() - startMs))
                    .build());
        } catch (RuntimeException e) {
            // 记日志失败不能反过来把一次成功的 LLM 调用判成失败
            log.error("写入 llm_call_log 失败: nodeId={}, modelId={}", context.nodeId(), endpoint.modelId(), e);
        }
    }

    private Map<String, Object> toUsageMap(LlmUsage usage) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("promptTokens", usage == null ? 0L : usage.getPromptTokens());
        map.put("completionTokens", usage == null ? 0L : usage.getCompletionTokens());
        map.put("totalTokens", usage == null ? 0L : usage.getTotalTokens());
        return map;
    }

    /** 前端把 Long 序列化成字符串（避免 JS 精度丢失），这里还原 */
    private Long parseModelId(String nodeId, String rawModelId) {
        try {
            return Long.valueOf(rawModelId);
        } catch (NumberFormatException e) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "大模型节点 " + nodeId + " 的模型 id 非法: " + rawModelId, e);
        }
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
