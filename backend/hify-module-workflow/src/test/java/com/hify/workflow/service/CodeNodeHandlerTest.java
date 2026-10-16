package com.hify.workflow.service;

import com.hify.workflow.exception.WorkflowException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 代码执行节点：把画布糖 {@code {{X}}} 改写成 SpEL 的 {@code (X)} 再整体求值。
 *
 * <p>这里用真实的 {@link SpelEvaluator}——安全边界（禁 {@code T()} 等）是它保证的，
 * mock 掉就等于没测。</p>
 */
class CodeNodeHandlerTest {

    private final CodeNodeHandler handler = new CodeNodeHandler(new SpelEvaluator());

    @Test
    @DisplayName("expression 声明为 raw 键（引擎不得预解析，否则表达式会被内插成普通文本）")
    void declaresExpressionAsRaw() {
        assertThat(handler.rawConfigKeys()).containsExactly("expression");
    }

    @Test
    @DisplayName("{{X}}.substring(...)：变量引用改写成 SpEL 分组后能调用方法")
    void evaluatesMethodCallOnVariableReference() {
        Map<String, Object> output = execute("{{outputs['llm_1'].text}}.substring(0, 2)",
                Map.of("llm_1", Map.of("text", "你好世界")));

        assertThat(output).containsEntry("text", "你好");
    }

    @Test
    @DisplayName("多个变量引用参与运算")
    void evaluatesArithmeticAcrossReferences() {
        Map<String, Object> output = execute("{{inputs.a}} + {{inputs.b}}",
                Map.of(), Map.of("a", 1, "b", 2));

        assertThat(output).containsEntry("text", "3");
    }

    @Test
    @DisplayName("纯 SpEL（不含变量引用）也能直接求值")
    void evaluatesPlainExpression() {
        Map<String, Object> output = execute("inputs.name + '！'", Map.of(), Map.of("name", "你好"));

        assertThat(output).containsEntry("text", "你好！");
    }

    @Test
    @DisplayName("结果为 null 时落成空字符串，下游拼接不会出现 null 字样")
    void stringifiesNullAsEmpty() {
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("maybe", null);

        assertThat(execute("{{inputs.maybe}}", Map.of(), inputs)).containsEntry("text", "");
    }

    @Test
    @DisplayName("引用不存在的键会失败（刻意的快速失败，拼错变量名不会静默变成空）")
    void failsOnMissingKey() {
        assertThatThrownBy(() -> execute("{{inputs.missing}}", Map.of()))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("变量表达式求值失败");
    }

    @Test
    @DisplayName("空表达式报错")
    void rejectsEmptyExpression() {
        assertThatThrownBy(() -> execute("", Map.of()))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("表达式为空");
    }

    @Test
    @DisplayName("空的变量引用 {{}} 报错，而不是被求值成空")
    void rejectsEmptyReference() {
        assertThatThrownBy(() -> execute("{{}}", Map.of()))
                .isInstanceOf(WorkflowException.class)
                .hasMessageContaining("空的变量引用");
    }

    @Test
    @DisplayName("恶意表达式仍被 SpEL 沙箱拦下（改写逻辑不能成为绕过口）")
    void blocksMaliciousExpression() {
        assertThatThrownBy(() -> execute("T(java.lang.Runtime).getRuntime()", Map.of()))
                .isInstanceOf(WorkflowException.class);
        assertThatThrownBy(() -> execute("{{inputs.a}}.getClass().forName('java.lang.Runtime')", Map.of("a", "x")))
                .isInstanceOf(WorkflowException.class);
    }

    // ---------------- 构造 ----------------

    private Map<String, Object> execute(String expression, Map<String, Object> outputs) {
        return execute(expression, outputs, Map.of());
    }

    private Map<String, Object> execute(String expression, Map<String, Object> outputs, Map<String, Object> inputs) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("expression", expression);
        return handler.execute(new NodeExecutionContext(1L, 100L, "code_1", "code", config,
                inputs, outputs, Map.of(), Map.of()));
    }
}
