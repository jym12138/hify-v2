package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 代码执行节点：<b>只求值一条 SpEL 表达式</b>，不执行任意代码（tech-solutions §2.10）。
 *
 * <p>配置（画布 {@code properties.config}）：{@code expression}，形如
 * {@code {{outputs['llm_1'].text}}.substring(0, 100)}。</p>
 *
 * <p>输出：{@code {text}}。</p>
 *
 * <p><b>为什么 {@code expression} 声明为 raw 键</b>：画布上 {@code {{ }}} 在这里是「变量引用」的书写糖，
 * 整条表达式仍是要交给 SpEL 求值的代码。若让引擎预解析，{@code {{outputs['llm_1'].text}}.substring(0, 100)}
 * 会被内插成 {@code 回答：你好.substring(0, 100)} 这样一段普通文本，表达式就废了。
 * 所以这里先原样拿到表达式，把 {@code {{X}}} 改写成 SpEL 的 {@code (X)}，再整体求值——
 * 改写后 {@code (outputs['llm_1'].text).substring(0, 100)} 正是合法 SpEL。</p>
 *
 * <p>安全性由 {@link SpelEvaluator} 保证：{@code SimpleEvaluationContext} + 只读属性访问 +
 * 禁 {@code T()} / {@code .class} / {@code getClass} 等逃逸口。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CodeNodeHandler implements WorkflowNodeHandler {

    /** 匹配一个 {@code {{ ... }}} 变量引用（非贪婪，取到最近的收尾） */
    private static final Pattern VALUE_REF = Pattern.compile("\\{\\{(.*?)}}", Pattern.DOTALL);

    private final SpelEvaluator spelEvaluator;

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.CODE.type();
    }

    @Override
    public Set<String> rawConfigKeys() {
        return Set.of("expression");
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        String expression = context.config().get("expression") == null
                ? null : String.valueOf(context.config().get("expression"));
        if (!StringUtils.hasText(expression)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "代码执行节点 " + context.nodeId() + " 的表达式为空");
        }

        Object result = spelEvaluator.evaluate(toSpel(expression), context.inputs(), context.outputs());
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("text", stringify(result));
        return output;
    }

    /** {@code {{X}}} → {@code (X)}：把画布糖变成合法 SpEL 的分组表达式 */
    private String toSpel(String expression) {
        Matcher matcher = VALUE_REF.matcher(expression);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String inner = matcher.group(1).trim();
            if (inner.isEmpty()) {
                throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                        "代码执行节点的表达式里有空的变量引用: " + expression);
            }
            // 用 quoteReplacement 避免内层含 $ / \ 时被当作替换语法
            matcher.appendReplacement(builder, Matcher.quoteReplacement("(" + inner + ")"));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }

    /** 结果落成文本：字符串原样，其余走 String.valueOf（Map/List 也会是可读的 toString） */
    private String stringify(Object result) {
        return result == null ? "" : String.valueOf(result);
    }
}
