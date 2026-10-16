package com.hify.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.common.exception.BizException;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.service.WorkflowDefinitionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工作流型应用在对话入口的解析：绑定校验 → 运行入参 → 输出提取。
 *
 * <p>与 {@link ChatAppResolver} / {@link ChatRagResolver} 同级，是「工作流型应用怎么接进对话」
 * 的唯一一处口径，{@code ChatServiceImpl} 与 {@code WorkflowChatStreamer} 共用。</p>
 *
 * <h3>为什么「只允许运行已发布」这道闸在 chat 侧</h3>
 * 画布上的「运行」按钮必须能跑草稿（调试），所以 {@code WorkflowRunService#run} 不设发布门槛；
 * 终端用户的对话入口是另一回事——半成品工作流不该被真实用户触发。门槛只加在这一条入口上。</p>
 *
 * <h3>为什么错误码要映射</h3>
 * 跨模块只允许 import service 接口与 dto（docs/code-organization.md §3），本类不引 workflow 的
 * exception / enums，改为捕 {@link BizException} 按数字码映射到 chat 段：定义不存在（5001）
 * 对用户而言就是「没绑工作流」（6007），其余（并发上限 5011、图不合法 5007 等）统一 6010
 * 并把原始文案透传——裸 6010 会丢掉「已达上限 20，请稍后重试」这种有用信息。</p>
 */
@Slf4j
@Component
public class WorkflowChatResolver {

    /** workflow 段错误码：定义不存在（workflow 模块 WorkflowErrorCode.DEFINITION_NOT_FOUND） */
    private static final int WORKFLOW_DEFINITION_NOT_FOUND = 5001;

    /** 工作流状态串：只有已发布的允许从对话入口运行（写字面量，不 import workflow 的 enums） */
    private static final String STATUS_PUBLISHED = "PUBLISHED";

    /** 入参三别名：画布上 {{inputs.message}} / {{inputs.question}} / {{inputs.query}} 都常见，同值都给 */
    private static final String[] INPUT_ALIASES = {"message", "question", "query"};

    private final WorkflowDefinitionService definitionService;
    private final ObjectMapper objectMapper;

    public WorkflowChatResolver(WorkflowDefinitionService definitionService, ObjectMapper objectMapper) {
        this.definitionService = definitionService;
        this.objectMapper = objectMapper;
    }

    /**
     * 校验应用已绑定一个「已发布」的工作流。
     *
     * <p>未绑定、或绑定的定义已被删除 → 6007；绑定的是草稿 → 6008。</p>
     *
     * @throws ChatException 6007 / 6008
     */
    public PublishedWorkflow requirePublished(AppDetailVO app) {
        if (app.getWfDefinitionId() == null) {
            throw new ChatException(ChatErrorCode.WORKFLOW_NOT_BOUND);
        }
        WorkflowDefinitionDetailVO definition;
        try {
            definition = definitionService.getDetail(app.getWfDefinitionId());
        } catch (BizException e) {
            if (e.getErrorCode() != null && e.getErrorCode() == WORKFLOW_DEFINITION_NOT_FOUND) {
                // 弱关联的代价：应用还指着它，定义已被删掉。对用户就是「没绑工作流」
                log.warn("应用绑定的工作流已不存在: appId={}, wfDefinitionId={}", app.getId(), app.getWfDefinitionId());
                throw new ChatException(ChatErrorCode.WORKFLOW_NOT_BOUND, "该应用绑定的工作流已不存在，请重新绑定");
            }
            throw e;
        }
        if (!STATUS_PUBLISHED.equals(definition.getStatus())) {
            throw new ChatException(ChatErrorCode.WORKFLOW_NOT_PUBLISHED,
                    "绑定的工作流「" + definition.getName() + "」尚未发布，请先在工作流画布中发布");
        }
        return new PublishedWorkflow(definition.getId(), definition.getName(), definition.getVersion());
    }

    /**
     * 运行入参：同一条用户消息挂三个别名（{@code message} / {@code question} / {@code query}）。
     *
     * <p>不传会话历史——工作流保持无状态（决策）。要让工作流用上历史，应在画布上自己加节点去取，
     * 而不是由对话入口隐式注入一个「历史」变量：那样画布作者看不到数据从哪来。</p>
     */
    public Map<String, Object> buildInputs(String message) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        for (String alias : INPUT_ALIASES) {
            inputs.put(alias, message);
        }
        return inputs;
    }

    /**
     * 从运行输出里提取要展示给用户的回答。
     *
     * <p>优先 {@code output.text}（结束节点合并上游输出的默认形态，LLM/知识检索/聚合/代码节点
     * 都产出 text）；否则若输出只有一个值且是字符串，就用它；再否则 JSON 化整个输出——
     * 宁可把结构化结果原样摆出来，也不要显示空白。</p>
     *
     * <p>{@code text} 存在但是空白视为「没产出文本」（返回空串），调用方据此报 6011；
     * 此时不做 JSON 兜底——把 {@code {"text":"","sources":[...]}} 摆给用户看毫无意义。</p>
     */
    public String extractAnswer(Object output) {
        if (output == null) {
            return "";
        }
        if (output instanceof Map<?, ?> map) {
            Object text = map.get("text");
            if (text instanceof String s) {
                // text 存在但是空白 = 这一路确实没产出文本（如只连了知识检索、没接 LLM）。
                // 此时返回空串让调用方报 6011，而不是把 {"text":"","sources":[...]} 原样摆给用户看
                return s.isBlank() ? "" : s;
            }
            if (map.size() == 1) {
                Object only = map.values().iterator().next();
                if (only instanceof String s) {
                    return s.isBlank() ? "" : s;
                }
            }
            if (map.isEmpty()) {
                return "";
            }
            return toJson(output);
        }
        if (output instanceof String s) {
            return s;
        }
        return toJson(output);
    }

    /** JSON 化兜底；序列化失败（理论上不会）返回空串而不是抛异常——展示不该把一次成功的运行判死 */
    private String toJson(Object output) {
        try {
            return objectMapper.writeValueAsString(output);
        } catch (Exception e) {
            log.warn("工作流输出 JSON 化失败，按空回答处理", e);
            return "";
        }
    }

    /**
     * 尽力从运行输出里取 token 用量（LLM 节点输出带 {@code usage} 时才有）。
     *
     * <p>取不到返回全 0——工作流可能一个 LLM 节点都没有（纯 HTTP/代码编排），
     * 这不是错误，只是没有用量可报。口径：只统计结束节点带出来的那一路，不做全图累加。</p>
     */
    public WorkflowUsage extractUsage(Object output) {
        if (output instanceof Map<?, ?> map && map.get("usage") instanceof Map<?, ?> usage) {
            return new WorkflowUsage(toLong(usage.get("promptTokens")),
                    toLong(usage.get("completionTokens")), toLong(usage.get("totalTokens")));
        }
        return new WorkflowUsage(0L, 0L, 0L);
    }

    private static long toLong(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    /**
     * 已发布且可运行的工作流（对话侧只需这三个字段：id 用来跑，name/version 用来展示）。
     */
    public record PublishedWorkflow(Long definitionId, String name, Integer version) {
    }

    /**
     * 从运行输出里尽力取到的 token 用量。
     */
    public record WorkflowUsage(Long promptTokens, Long completionTokens, Long totalTokens) {
    }
}
