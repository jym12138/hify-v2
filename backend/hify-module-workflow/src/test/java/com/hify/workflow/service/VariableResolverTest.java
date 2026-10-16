package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * {@link VariableResolver}：{@code {{ }}} 内插语义与 {@code #{ }} 条件求值。
 *
 * <p>核心契约是「整串单个占位符保留原始类型」——节点配置里的 {@code topK}、{@code kbIds}
 * 靠它才能从字符串占位符还原成数字和数组。</p>
 */
class VariableResolverTest {

    private VariableResolver resolver;
    private Map<String, Object> inputs;
    private Map<String, Object> outputs;

    @BeforeEach
    void setUp() {
        resolver = new VariableResolver(new SpelEvaluator());

        inputs = new LinkedHashMap<>();
        inputs.put("question", "什么是 RAG");
        inputs.put("score", 75);
        inputs.put("topK", 5);
        inputs.put("kbIds", List.of(1, 2));
        inputs.put("meta", Map.of("tenant", "dept-a"));

        Map<String, Object> llmOutput = new LinkedHashMap<>();
        llmOutput.put("text", "abcdef");
        outputs = new LinkedHashMap<>();
        outputs.put("llm_1", llmOutput);
    }

    // ---------------- {{ }} 取值内插 ----------------

    @Test
    @DisplayName("整串单个占位符：保留原始类型，不拍成字符串")
    void preservesTypeForWholeStringExpression() {
        assertThat(resolver.resolveString("{{inputs.topK}}", inputs, outputs)).isEqualTo(5);
        assertThat(resolver.resolveString("{{inputs.score > 60}}", inputs, outputs)).isEqualTo(true);
        assertThat(resolver.resolveString("{{inputs.kbIds}}", inputs, outputs)).isSameAs(inputs.get("kbIds"));
        assertThat(resolver.resolveString("{{inputs.meta}}", inputs, outputs)).isSameAs(inputs.get("meta"));
        assertThat(resolver.resolveString("  {{inputs.topK}}  ", inputs, outputs)).isEqualTo(5);
    }

    @Test
    @DisplayName("拼接场景：全部渲染成字符串")
    void interpolatesIntoSingleString() {
        assertThat(resolver.resolveString("问题：{{inputs.question}}", inputs, outputs))
                .isEqualTo("问题：什么是 RAG");
        assertThat(resolver.resolveString("共 {{inputs.topK}} 条，分数 {{inputs.score}}", inputs, outputs))
                .isEqualTo("共 5 条，分数 75");
        assertThat(resolver.resolveString("前三位：{{outputs['llm_1'].text.substring(0, 3)}}", inputs, outputs))
                .isEqualTo("前三位：abc");
    }

    @Test
    @DisplayName("相邻两个占位符不被误判为「整串单个」")
    void doesNotMistakeAdjacentPlaceholdersForSingleExpression() {
        assertThat(resolver.resolveString("{{inputs.topK}}{{inputs.score}}", inputs, outputs)).isEqualTo("575");
    }

    @Test
    @DisplayName("无占位符原样返回，普通大括号不受影响")
    void leavesPlainTextUntouched() {
        assertThat(resolver.resolveString("请用 JSON 回答：{\"a\": 1}", inputs, outputs))
                .isEqualTo("请用 JSON 回答：{\"a\": 1}");
        assertThat(resolver.resolveString("", inputs, outputs)).isEqualTo("");
    }

    @Test
    @DisplayName("null 值内插成空串，Map/List 内插成 JSON")
    void stringifiesNullAndCollections() {
        inputs.put("empty", null);
        assertThat(resolver.resolveString("值=[{{inputs.empty}}]", inputs, outputs)).isEqualTo("值=[]");
        assertThat(resolver.resolveString("标签={{inputs.kbIds}}", inputs, outputs)).isEqualTo("标签=[1,2]");
        assertThat(resolver.resolveString("来源={{outputs['llm_1']}}", inputs, outputs))
                .isEqualTo("来源={\"text\":\"abcdef\"}");
    }

    @Test
    @DisplayName("缺失的上游用安全导航 + Elvis 兜底")
    void fallsBackForMissingUpstream() {
        assertThat(resolver.resolveString("{{outputs['kb_1']?.text ?: '（未检索）'}}", inputs, outputs))
                .isEqualTo("（未检索）");
    }

    @Test
    @DisplayName("占位符缺少结尾 }} 报 5009")
    void rejectsUnclosedPlaceholder() {
        assertResolveError(() -> resolver.resolveString("问题：{{inputs.question", inputs, outputs));
    }

    // ---------------- 递归解析配置 ----------------

    @Test
    @DisplayName("resolveValue 逐层下钻 Map/List，非字符串原样保留")
    void resolvesNestedConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("prompt", "回答：{{inputs.question}}");
        config.put("topK", "{{inputs.topK}}");
        config.put("temperature", 0.7);
        config.put("kbIds", List.of("{{inputs.topK}}", 9));
        config.put("nested", Map.of("model", "{{inputs.meta.tenant}}"));

        @SuppressWarnings("unchecked")
        Map<String, Object> resolved = (Map<String, Object>) resolver.resolveValue(config, inputs, outputs);

        assertThat(resolved.get("prompt")).isEqualTo("回答：什么是 RAG");
        assertThat(resolved.get("topK")).isEqualTo(5);
        assertThat(resolved.get("temperature")).isEqualTo(0.7);
        assertThat(resolved.get("kbIds")).isEqualTo(List.of(5, 9));

        @SuppressWarnings("unchecked")
        Map<String, Object> nested = (Map<String, Object>) resolved.get("nested");
        assertThat(nested.get("model")).isEqualTo("dept-a");
    }

    @Test
    @DisplayName("配置里的 #{ } 条件不被内插吞掉，原样留给分支节点求值")
    void leavesConditionUntouched() {
        assertThat(resolver.resolveValue("#{inputs.score > 60}", inputs, outputs))
                .isEqualTo("#{inputs.score > 60}");
    }

    // ---------------- #{ } 条件求值 ----------------

    @Test
    @DisplayName("条件：带/不带 #{ } 定界符都能求值")
    void evaluatesCondition() {
        assertThat(resolver.evaluateCondition("#{inputs.score > 60}", inputs, outputs)).isTrue();
        assertThat(resolver.evaluateCondition("inputs.score > 60", inputs, outputs)).isTrue();
        assertThat(resolver.evaluateCondition("#{inputs.score > 100}", inputs, outputs)).isFalse();
        assertThat(resolver.evaluateCondition("#{inputs.question == '什么是 RAG'}", inputs, outputs)).isTrue();
    }

    @Test
    @DisplayName("条件结果不是布尔值、或表达式为空，报 5009")
    void rejectsNonBooleanCondition() {
        assertResolveError(() -> resolver.evaluateCondition("#{inputs.score}", inputs, outputs));
        assertResolveError(() -> resolver.evaluateCondition("#{inputs.question}", inputs, outputs));
        assertResolveError(() -> resolver.evaluateCondition(null, inputs, outputs));
        assertResolveError(() -> resolver.evaluateCondition("   ", inputs, outputs));
    }

    @Test
    @DisplayName("条件里的恶意表达式同样被拦")
    void rejectsMaliciousCondition() {
        assertResolveError(() -> resolver.evaluateCondition("#{T(java.lang.Runtime).getRuntime()}", inputs, outputs));
    }

    private static void assertResolveError(ThrowingCallable callable) {
        WorkflowException exception = catchThrowableOfType(callable, WorkflowException.class);
        assertThat(exception).as("期望抛出 WorkflowException").isNotNull();
        assertThat(exception.getErrorCode()).isEqualTo(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR.getCode());
    }
}
