package com.hify.workflow.service;

import com.hify.workflow.exception.WorkflowException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 条件分支节点：表达式求值 + 兜底分支 + caseIndex 路由契约。
 *
 * <p>用真实的 {@link VariableResolver}（条件求值就是这个类的职责），不 mock。</p>
 */
class BranchNodeHandlerTest {

    private final BranchNodeHandler handler = new BranchNodeHandler(new VariableResolver(new SpelEvaluator()));

    @Test
    @DisplayName("条件成立时返回该分支下标")
    void picksMatchingCase() {
        Map<String, Object> output = execute(cases(condition("高", "#{inputs.score > 60}"), fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0)
                .containsEntry("caseName", "高");
    }

    @Test
    @DisplayName("条件都不成立时走兜底分支（expression 为字面量 default）")
    void fallsBackToDefaultCase() {
        Map<String, Object> output = execute(cases(condition("高", "#{inputs.score > 60}"), fallback()), 10);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 1)
                .containsEntry("caseName", "默认");
    }

    @Test
    @DisplayName("按顺序取第一个成立的分支，而不是最后一个")
    void picksFirstMatchingCase() {
        Map<String, Object> output = execute(cases(
                condition("大", "#{inputs.score > 60}"),
                condition("也不小", "#{inputs.score > 50}"),
                fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("裸表达式（没写 #{ }）也能求值")
    void acceptsBareExpression() {
        Map<String, Object> output = execute(cases(condition("高", "inputs.score > 60"), fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("兜底分支不在末尾时也按兜底处理（它只在前面都不成立时才走）")
    void defaultCaseWinsOnlyWhenNothingElseMatches() {
        Map<String, Object> output = execute(cases(
                fallback(),
                condition("高", "#{inputs.score > 60}")), 80);

        // 条件成立 → 走下标 1 的条件分支，而不是排在前面的兜底
        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 1)
                .containsEntry("caseName", "高");
    }

    @Test
    @DisplayName("没有兜底分支且条件都不成立：报错而不是静默什么都不走")
    void rejectsWhenNoCaseMatchesAndNoDefault() {
        Map<String, Object> config = cases(condition("高", "#{inputs.score > 60}"));

        assertThatThrownBy(() -> execute(config, 10))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("没有兜底分支");
    }

    @Test
    @DisplayName("未配置分支条件时报错")
    void rejectsEmptyCases() {
        assertThatThrownBy(() -> execute(new LinkedHashMap<>(), 80))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("未配置分支条件");
    }

    @Test
    @DisplayName("条件求值结果不是布尔时报错（拼错成 #{inputs.score} 会被发现）")
    void rejectsNonBooleanExpression() {
        Map<String, Object> config = cases(condition("坏", "#{inputs.score}"), fallback());

        assertThatThrownBy(() -> execute(config, 80))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("布尔");
    }

    // ---------------- 文本等值形式（{{ }} = 字面量） ----------------

    @Test
    @DisplayName("文本等值：{{取值}} = 字面量，命中即成立（模型分类分支的主用法）")
    void textEqualityMatches() {
        Map<String, Object> output = executeWithText(cases(
                condition("知识库问答", "{{outputs['llm_1'].text}} = code"), fallback()), "code");

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0)
                .containsEntry("caseName", "知识库问答");
    }

    @Test
    @DisplayName("文本等值：不相等则不成立，落到兜底分支")
    void textEqualityFallsThroughWhenNotEqual() {
        Map<String, Object> output = executeWithText(cases(
                condition("知识库问答", "{{outputs['llm_1'].text}} = code"), fallback()), "other");

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 1);
    }

    @Test
    @DisplayName("文本等值支持 != 取反，以及 == 作为 = 的同义词")
    void textInequalityAndDoubleEquals() {
        assertThat(executeWithText(cases(
                condition("非知识库", "{{outputs['llm_1'].text}} != code"), fallback()), "other"))
                .containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);

        assertThat(executeWithText(cases(
                condition("知识库问答", "{{outputs['llm_1'].text}} == code"), fallback()), "code"))
                .containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("文本等值两侧都能取值：右侧也可以来自 inputs")
    void textEqualityResolvesBothSides() {
        Map<String, Object> config = cases(condition("相等", "{{outputs['llm_1'].text}} = {{inputs.expected}}"));
        Map<String, Object> output = handler.execute(new NodeExecutionContext(1L, 100L, "branch_1", "branch",
                config, Map.of("expected", "code"),
                Map.of("llm_1", Map.of("text", "code")), Map.of(), Map.of()));

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("取值内容本身含 = 时切分不错位（这是 cases 必须拿原始文本的原因）")
    void textEqualitySurvivesValueContainingOperator() {
        // 先内插再切分会得到 "a=b = a=b"，按第一个 = 切成 "a" 与 "b = a=b" → 误判为 false
        Map<String, Object> output = executeWithText(cases(
                condition("相等", "{{outputs['llm_1'].text}} = a=b"), fallback()), "a=b");

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("比较符左侧没有 {{ }} 时仍按 SpEL 走，不会被误判成文本比较而静默判 false")
    void bareSpelComparisonIsNotMistakenForTextEquality() {
        Map<String, Object> output = execute(cases(
                condition("高", "inputs.score == 80"), fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName(">= 属于 SpEL 比较，不当文本等值处理")
    void greaterOrEqualStaysSpel() {
        Map<String, Object> output = execute(cases(
                condition("达标", "inputs.score >= 80"), fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("裸 SpEL 里混写 {{ }} 取值也能求值")
    void bareSpelWithInterpolation() {
        Map<String, Object> output = execute(cases(
                condition("高", "{{inputs.score}} > 60"), fallback()), 80);

        assertThat(output).containsEntry(WorkflowNodeHandler.BRANCH_CASE_INDEX, 0);
    }

    @Test
    @DisplayName("文本等值缺左值时报错，而不是当成空串比较")
    void rejectsTextEqualityWithoutLeftValue() {
        Map<String, Object> config = cases(condition("坏", "= code"), fallback());

        assertThatThrownBy(() -> executeWithText(config, "code"))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("缺少左值");
    }

    // ---------------- 构造 ----------------

    private Map<String, Object> execute(Map<String, Object> config, int score) {
        return handler.execute(new NodeExecutionContext(1L, 100L, "branch_1", "branch", config,
                Map.of("score", score), Map.of(), Map.of(), Map.of()));
    }

    /** 造一个 llm_1 输出了 {@code text} 的运行上下文 */
    private Map<String, Object> executeWithText(Map<String, Object> config, String text) {
        return handler.execute(new NodeExecutionContext(1L, 100L, "branch_1", "branch", config,
                Map.of(), Map.of("llm_1", Map.of("text", text)), Map.of(), Map.of()));
    }

    private static Map<String, Object> cases(Map<String, Object>... items) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("cases", List.of(items));
        return config;
    }

    private static Map<String, Object> condition(String label, String expression) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("label", label);
        item.put("expression", expression);
        return item;
    }

    private static Map<String, Object> fallback() {
        return condition("默认", "default");
    }
}
