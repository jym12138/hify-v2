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
 * {@link SpelEvaluator}：变量绑定、类型保留、沙箱与黑名单边界。
 *
 * <p>安全断言是本类的重点：{@code T(...)} / {@code new ...} / {@code @bean} 必须全部被拒。</p>
 */
class SpelEvaluatorTest {

    private SpelEvaluator evaluator;
    private Map<String, Object> inputs;
    private Map<String, Object> outputs;

    @BeforeEach
    void setUp() {
        evaluator = new SpelEvaluator();

        inputs = new LinkedHashMap<>();
        inputs.put("question", "什么是 RAG");
        inputs.put("score", 75);
        inputs.put("tags", List.of("a", "b"));

        Map<String, Object> llmOutput = new LinkedHashMap<>();
        llmOutput.put("text", "abcdef");
        outputs = new LinkedHashMap<>();
        outputs.put("llm_1", llmOutput);
    }

    // ---------------- 正常求值 ----------------

    @Test
    @DisplayName("裸写 inputs.xxx 与 outputs['节点id'].xxx 都能解析（根对象绑定）")
    void bindsVariablesAsRootObject() {
        assertThat(evaluator.evaluate("inputs.question", inputs, outputs)).isEqualTo("什么是 RAG");
        assertThat(evaluator.evaluate("outputs['llm_1'].text", inputs, outputs)).isEqualTo("abcdef");
        assertThat(evaluator.evaluate("outputs['llm_1']['text']", inputs, outputs)).isEqualTo("abcdef");
    }

    @Test
    @DisplayName("算术、比较、三元、实例方法都可用")
    void supportsOperatorsAndInstanceMethods() {
        assertThat(evaluator.evaluate("inputs.score + 1", inputs, outputs)).isEqualTo(76);
        assertThat(evaluator.evaluate("inputs.score > 60", inputs, outputs)).isEqualTo(true);
        assertThat(evaluator.evaluate("inputs.score > 60 ? 'high' : 'low'", inputs, outputs)).isEqualTo("high");
        assertThat(evaluator.evaluate("outputs['llm_1'].text.substring(0, 3)", inputs, outputs)).isEqualTo("abc");
        assertThat(evaluator.evaluate("inputs.tags[0]", inputs, outputs)).isEqualTo("a");
    }

    @Test
    @DisplayName("整对象求值返回原引用，供整串内插保留类型")
    void returnsRawObjectForWholeReference() {
        assertThat(evaluator.evaluate("inputs.tags", inputs, outputs)).isSameAs(inputs.get("tags"));
        assertThat(evaluator.evaluate("inputs", inputs, outputs)).isSameAs(inputs);
    }

    @Test
    @DisplayName("安全导航遇缺失上游返回 null，配 Elvis 可兜底")
    void supportsSafeNavigationAndElvis() {
        assertThat(evaluator.evaluate("outputs['missing']?.text", inputs, outputs)).isNull();
        assertThat(evaluator.evaluate("outputs['missing']?.text ?: 'N/A'", inputs, outputs)).isEqualTo("N/A");
        assertThat(evaluator.evaluate("outputs['llm_1']?.text ?: 'N/A'", inputs, outputs)).isEqualTo("abcdef");
    }

    @Test
    @DisplayName("inputs/outputs 为 null 时退化为空 Map，不抛 NPE")
    void toleratesNullScope() {
        assertThat(evaluator.evaluate("outputs['missing']?.text", null, null)).isNull();
    }

    @Test
    @DisplayName("同一表达式重复求值走缓存，结果一致")
    void cachesParsedExpressions() {
        for (int i = 0; i < 3; i++) {
            assertThat(evaluator.evaluate("inputs.question", inputs, outputs)).isEqualTo("什么是 RAG");
        }
    }

    // ---------------- 沙箱：类型引用 / 构造器 / bean ----------------

    @Test
    @DisplayName("T(java.lang.Runtime) 被拦（黑名单给出可读报错）")
    void blocksTypeReference() {
        assertResolveError(() -> evaluator.evaluate("T(java.lang.Runtime).getRuntime()", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("T(java.lang.System).exit(0)", inputs, outputs));
    }

    @Test
    @DisplayName("new 构造器调用被沙箱拦（非黑名单，是 SimpleEvaluationContext 本身不提供）")
    void blocksConstructorCall() {
        assertResolveError(() -> evaluator.evaluate("new java.io.File('/etc/passwd')", inputs, outputs));
    }

    @Test
    @DisplayName("bean 引用 @xxx 被沙箱拦（无 bean resolver）")
    void blocksBeanReference() {
        assertResolveError(() -> evaluator.evaluate("@someBean.doThing()", inputs, outputs));
    }

    @Test
    @DisplayName(".class / getClass() / getClassLoader() / forName() 被黑名单拦")
    void blocksClassEscapeHatches() {
        assertResolveError(() -> evaluator.evaluate("inputs.question.class", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("inputs.question.getClass()", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("inputs.question.getClassLoader()", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("java.lang.Class.forName('java.lang.Runtime')", inputs, outputs));
    }

    @Test
    @DisplayName("字符串字面量里的 new / @ 不应被误判（黑名单刻意不含这两项）")
    void doesNotFalsePositiveOnStringLiterals() {
        inputs.put("q", "new product");
        inputs.put("email", "a@b.com");

        assertThat(evaluator.evaluate("inputs.q == 'new product'", inputs, outputs)).isEqualTo(true);
        assertThat(evaluator.evaluate("inputs.email == 'a@b.com'", inputs, outputs)).isEqualTo(true);
    }

    // ---------------- 解析期校验 ----------------

    @Test
    @DisplayName("空表达式、超长表达式、语法错误、缺失 key 都报 5009")
    void rejectsInvalidExpressions() {
        assertResolveError(() -> evaluator.evaluate(null, inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("   ", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("a".repeat(2001), inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("inputs.score >", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("inputs.qustion", inputs, outputs));
        assertResolveError(() -> evaluator.evaluate("outputs['llm_1'].missing", inputs, outputs));
    }

    private static void assertResolveError(ThrowingCallable callable) {
        WorkflowException exception = catchThrowableOfType(callable, WorkflowException.class);
        assertThat(exception).as("期望抛出 WorkflowException").isNotNull();
        assertThat(exception.getErrorCode()).isEqualTo(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR.getCode());
    }
}
