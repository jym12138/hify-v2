package com.hify.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hify.chat.enums.ChatErrorCode;
import com.hify.chat.exception.ChatException;
import com.hify.system.dto.response.AppDetailVO;
import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.service.WorkflowDefinitionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link WorkflowChatResolver}：绑定校验（只放行已发布）、入参三别名、输出提取。
 *
 * <p>纯单测（Mockito 假 WorkflowDefinitionService），不起 Spring 上下文。</p>
 */
class WorkflowChatResolverTest {

    private final WorkflowDefinitionService definitionService = mock(WorkflowDefinitionService.class);
    private final WorkflowChatResolver resolver =
            new WorkflowChatResolver(definitionService, new ObjectMapper());

    // ---------------- 绑定校验 ----------------

    @Test
    @DisplayName("未绑定工作流：6007")
    void rejectsUnboundApp() {
        assertThatThrownBy(() -> resolver.requirePublished(appWith(null)))
                .isInstanceOf(ChatException.class)
                .satisfies(e -> assertThat(((ChatException) e).getErrorCode())
                        .isEqualTo(ChatErrorCode.WORKFLOW_NOT_BOUND.getCode()));
    }

    @Test
    @DisplayName("绑定的定义已被删除（弱关联的代价）：仍报 6007 而不是把 5001 透出去")
    void mapsMissingDefinitionToNotBound() {
        // workflow 模块对不存在的定义抛 WorkflowException(5001)，它是 BizException 的子类
        when(definitionService.getDetail(anyLong())).thenThrow(new BizExceptionStub(5001, "工作流不存在"));

        assertThatThrownBy(() -> resolver.requirePublished(appWith(7L)))
                .isInstanceOf(ChatException.class)
                .satisfies(e -> assertThat(((ChatException) e).getErrorCode())
                        .isEqualTo(ChatErrorCode.WORKFLOW_NOT_BOUND.getCode()));
    }

    @Test
    @DisplayName("草稿不可用于对话：6008（画布上的调试运行不受影响，门槛只在对话入口）")
    void rejectsDraft() {
        when(definitionService.getDetail(7L)).thenReturn(definition("我的工作流", "DRAFT", 3));

        assertThatThrownBy(() -> resolver.requirePublished(appWith(7L)))
                .isInstanceOf(ChatException.class)
                .satisfies(e -> assertThat(((ChatException) e).getErrorCode())
                        .isEqualTo(ChatErrorCode.WORKFLOW_NOT_PUBLISHED.getCode()));
    }

    @Test
    @DisplayName("已发布：返回 id/名称/修订号（对话只放行 PUBLISHED）")
    void acceptsPublished() {
        when(definitionService.getDetail(7L)).thenReturn(definition("我的工作流", "PUBLISHED", 3));

        WorkflowChatResolver.PublishedWorkflow workflow = resolver.requirePublished(appWith(7L));

        assertThat(workflow.definitionId()).isEqualTo(7L);
        assertThat(workflow.name()).isEqualTo("我的工作流");
        assertThat(workflow.version()).isEqualTo(3);
    }

    // ---------------- 入参 ----------------

    @Test
    @DisplayName("入参三别名同值：画布上写 message / question / query 都能取到用户消息")
    void buildsInputAliases() {
        Map<String, Object> inputs = resolver.buildInputs("今天天气怎么样");

        assertThat(inputs).containsOnlyKeys("message", "question", "query")
                .containsValue("今天天气怎么样");
        assertThat(inputs.values()).containsOnly("今天天气怎么样");
    }

    // ---------------- 输出提取 ----------------

    @Test
    @DisplayName("输出提取：优先 text")
    void extractAnswerPrefersText() {
        assertThat(resolver.extractAnswer(Map.of("text", "答案", "other", "x"))).isEqualTo("答案");
    }

    @Test
    @DisplayName("输出提取：没有 text 但只有一个字符串值时用它（结束节点直连 LLM 之外的形态）")
    void extractAnswerFallsBackToSoleString() {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("content", "只有这一路");

        assertThat(resolver.extractAnswer(output)).isEqualTo("只有这一路");
    }

    @Test
    @DisplayName("输出提取：结构化输出 JSON 化兜底，而不是显示空白")
    void extractAnswerSerializesStructuredOutput() {
        String answer = resolver.extractAnswer(Map.of("status", 200, "body", Map.of("ok", true)));

        assertThat(answer).contains("\"status\":200").contains("\"ok\":true");
    }

    @Test
    @DisplayName("输出提取：null / 空对象 / 空白 text 都算「没产出文本」")
    void extractAnswerReturnsBlankForEmptyOutput() {
        assertThat(resolver.extractAnswer(null)).isEmpty();
        assertThat(resolver.extractAnswer(Map.of())).isEmpty();
        assertThat(resolver.extractAnswer(Map.of("text", "   "))).isEmpty();
    }

    @Test
    @DisplayName("用量提取：LLM 节点输出带 usage 时取到，否则全 0（纯 HTTP/代码编排没有用量可报）")
    void extractUsage() {
        WorkflowChatResolver.WorkflowUsage usage = resolver.extractUsage(Map.of(
                "text", "答案",
                "usage", Map.of("promptTokens", 12, "completionTokens", 34, "totalTokens", 46)));

        assertThat(usage.promptTokens()).isEqualTo(12L);
        assertThat(usage.completionTokens()).isEqualTo(34L);
        assertThat(usage.totalTokens()).isEqualTo(46L);

        assertThat(resolver.extractUsage(Map.of("text", "答案")).totalTokens()).isZero();
        assertThat(resolver.extractUsage(null).totalTokens()).isZero();
    }

    // ---------------- 夹具 ----------------

    private static AppDetailVO appWith(Long wfDefinitionId) {
        AppDetailVO app = new AppDetailVO();
        app.setId(1L);
        app.setAppType("WORKFLOW");
        app.setWfDefinitionId(wfDefinitionId);
        return app;
    }

    private static WorkflowDefinitionDetailVO definition(String name, String status, int version) {
        WorkflowDefinitionDetailVO vo = new WorkflowDefinitionDetailVO();
        vo.setId(7L);
        vo.setName(name);
        vo.setStatus(status);
        vo.setVersion(version);
        return vo;
    }

    /**
     * workflow 模块的 {@code WorkflowException} 的替身：本测试只需「一个带数字错误码的
     * {@code BizException} 子类」，不必让 chat 的测试依赖 workflow 的 exception 包
     * （跨模块只允许 import service + dto 的约定，测试也照办）。
     */
    private static class BizExceptionStub extends com.hify.common.exception.BizException {
        BizExceptionStub(Integer errorCode, String message) {
            super(errorCode, message);
        }
    }
}
