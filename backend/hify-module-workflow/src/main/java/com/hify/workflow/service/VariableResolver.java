package com.hify.workflow.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 变量内插与条件求值：把节点配置里的占位符换成真实值。
 *
 * <p>两种语法，各司其职：</p>
 * <ul>
 *   <li>{@code {{ 表达式 }}} —— <b>取值内插</b>，用在提示词、URL、参数等任意字符串位置。
 *       整个字符串就是单个 {@code {{ }}} 时<b>保留原始类型</b>（数字还是数字、数组还是数组），
 *       这样才能写出 {@code "topK": "{{inputs.k}}"}；只有拼接场景（前后还有别的字符）才转成字符串。</li>
 *   <li>{@code #{ 表达式 }} —— <b>条件求值</b>，只用在分支节点的条件上，结果必须是布尔值。</li>
 * </ul>
 *
 * <p>根变量两个：{@code inputs}（运行入参）、{@code outputs}（节点 id → 节点输出）。</p>
 *
 * <p><b>取值建议</b>：Map 上取不存在的 key 会直接抛错（如 {@code inputs.qustion} 拼错即失败），
 * 这是刻意的快速失败；确实可能缺失的上游（分支跳过的节点）请用安全导航 + Elvis 兜底：
 * {@code {{outputs['llm_1']?.text ?: '（无）'}}}。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VariableResolver {

    /** 取值内插定界符；包内可见：分支节点处理器要按它判断「左值是不是取了变量」 */
    static final String VALUE_OPEN = "{{";
    private static final String VALUE_CLOSE = "}}";
    /** 条件表达式定界符；包内可见：分支节点处理器要识别这个形态 */
    static final String CONDITION_OPEN = "#{";
    static final String CONDITION_CLOSE = "}";

    /**
     * 拼接场景下把 Map/List 渲染成 JSON 文本用的 mapper。
     *
     * <p>刻意不复用全局那个：全局 mapper 把 Long 序列化成字符串（防前端 JS 丢精度），
     * 而这里是渲染进提示词的文本，数字应当保持数字形态。</p>
     */
    private static final ObjectMapper TEXT_MAPPER = new ObjectMapper();

    private final SpelEvaluator spelEvaluator;

    /**
     * 递归解析任意配置值：字符串走内插，Map / List 逐层下钻，其余（数字、布尔、null）原样返回。
     *
     * @param raw 节点配置的原始值（来自 graph_json，变量未解析）
     */
    public Object resolveValue(Object raw, Map<String, Object> inputs, Map<String, Object> outputs) {
        if (raw instanceof String text) {
            return resolveString(text, inputs, outputs);
        }
        if (raw instanceof Map<?, ?> map) {
            Map<String, Object> resolved = new LinkedHashMap<>(map.size());
            map.forEach((key, value) -> resolved.put(String.valueOf(key), resolveValue(value, inputs, outputs)));
            return resolved;
        }
        if (raw instanceof List<?> list) {
            List<Object> resolved = new ArrayList<>(list.size());
            for (Object item : list) {
                resolved.add(resolveValue(item, inputs, outputs));
            }
            return resolved;
        }
        return raw;
    }

    /**
     * 解析单个字符串里的 {@code {{ }}} 内插。
     *
     * <p>不含占位符时原样返回（提示词里的普通大括号不会被误伤）。</p>
     */
    public Object resolveString(String raw, Map<String, Object> inputs, Map<String, Object> outputs) {
        if (raw == null || raw.indexOf(VALUE_OPEN) < 0) {
            return raw;
        }
        String trimmed = raw.trim();
        if (isSingleExpression(trimmed)) {
            // 整串就是一个占位符 → 保留原始类型，别把数字/数组拍成字符串
            return spelEvaluator.evaluate(innerOf(trimmed), inputs, outputs);
        }
        return interpolate(raw, inputs, outputs);
    }

    /**
     * 求值 {@code #{ }} 条件表达式（定界符可省略），结果必须是布尔值。
     *
     * @throws WorkflowException 5009 表达式为空 / 结果不是布尔值 / 求值失败
     */
    public boolean evaluateCondition(String raw, Map<String, Object> inputs, Map<String, Object> outputs) {
        if (raw == null || raw.isBlank()) {
            throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR, "条件表达式为空");
        }
        String source = raw.trim();
        if (source.startsWith(CONDITION_OPEN) && source.endsWith(CONDITION_CLOSE)) {
            source = source.substring(CONDITION_OPEN.length(), source.length() - CONDITION_CLOSE.length());
        }
        Object value = spelEvaluator.evaluate(source, inputs, outputs);
        if (value instanceof Boolean result) {
            return result;
        }
        throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                "条件表达式必须返回布尔值，实际得到 "
                        + (value == null ? "null" : value.getClass().getSimpleName())
                        + "：" + SpelEvaluator.abbreviate(raw));
    }

    // ---------------- 内部实现 ----------------

    /** 整串是否恰好是一个 {@code {{ }}}：结尾的 {@code }} 必须紧贴串尾，否则视为拼接（如 {@code {{a}}{{b}}}） */
    private boolean isSingleExpression(String trimmed) {
        if (!trimmed.startsWith(VALUE_OPEN) || !trimmed.endsWith(VALUE_CLOSE)
                || trimmed.length() < VALUE_OPEN.length() + VALUE_CLOSE.length()) {
            return false;
        }
        return trimmed.indexOf(VALUE_CLOSE, VALUE_OPEN.length()) == trimmed.length() - VALUE_CLOSE.length();
    }

    private String innerOf(String trimmed) {
        return trimmed.substring(VALUE_OPEN.length(), trimmed.length() - VALUE_CLOSE.length());
    }

    /** 拼接场景：扫描所有 {@code {{ }}} 逐个替换，结果一律是字符串 */
    private String interpolate(String raw, Map<String, Object> inputs, Map<String, Object> outputs) {
        StringBuilder result = new StringBuilder(raw.length() + 16);
        int cursor = 0;
        while (cursor < raw.length()) {
            int start = raw.indexOf(VALUE_OPEN, cursor);
            if (start < 0) {
                result.append(raw, cursor, raw.length());
                break;
            }
            result.append(raw, cursor, start);
            int end = raw.indexOf(VALUE_CLOSE, start + VALUE_OPEN.length());
            if (end < 0) {
                throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                        "变量表达式缺少结尾 " + VALUE_CLOSE + "：" + SpelEvaluator.abbreviate(raw));
            }
            String expression = raw.substring(start + VALUE_OPEN.length(), end);
            result.append(stringify(spelEvaluator.evaluate(expression, inputs, outputs)));
            cursor = end + VALUE_CLOSE.length();
        }
        return result.toString();
    }

    /** 内插进字符串时的渲染规则：null → 空串，Map/List → JSON，其余走 toString */
    private String stringify(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Map || value instanceof Collection) {
            return toJson(value);
        }
        return String.valueOf(value);
    }

    private String toJson(Object value) {
        try {
            return TEXT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            // 渲染失败不该中断整个节点，退化成 toString 并留痕
            log.warn("变量内插渲染 JSON 失败，退化为 toString：{}", value.getClass().getName(), e);
            return String.valueOf(value);
        }
    }
}
