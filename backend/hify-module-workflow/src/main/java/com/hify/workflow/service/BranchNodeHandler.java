package com.hify.workflow.service;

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
import java.util.Set;

/**
 * 条件分支节点：按顺序求值各分支表达式，取第一个为真的分支。
 *
 * <p>配置（画布 {@code properties.config}）：{@code cases} = {@code [{label, expression}]}；
 * 兜底分支的 {@code expression} 固定为字面量 {@code default}（画布上不可编辑、不可删除）。</p>
 *
 * <p><b>{@code expression} 支持两种写法</b>，按下列顺序判定：</p>
 * <ol>
 *   <li><b>{@code #{ SpEL }}</b>：完整表达式，如 {@code #{inputs.score > 60}}。
 *       能力最强，写复杂条件用它。</li>
 *   <li><b>{@code <左值> (= | == | !=) <右值>}</b>：文本等值比较，两侧都可含 {@code {{ }}} 取值，
 *       如 {@code {{outputs['llm_1'].text}} = code}。这是「模型输出是不是某个词」这类最高频分支的简写。</li>
 *   <li>其余一律当裸 SpEL（如 {@code inputs.score > 60}），补上 {@code #{ }} 外壳后求值。</li>
 * </ol>
 *
 * <p><b>第 2 条的识别条件刻意收紧为「比较符左侧必须含 {@code {{ }}}」</b>：这样
 * {@code inputs.score == 60} 不会被误判成「文本 {@code inputs.score} 等于文本 {@code 60}」而静默返回 false。
 * 结果是任何写法要么给出正确结果、要么抛错，不存在悄悄判错的路径。</p>
 *
 * <p>输出：{@code {caseIndex, caseName}}。<b>{@code caseIndex} 是引擎唯一的路由依据</b>——引擎只激活
 * 锚点 {@code {节点id}-out-{caseIndex}} 的那条出边，其余出边全部发 SKIP 信号（这是分支汇合不死锁的关键）。</p>
 *
 * <p>分支序号即 {@code cases} 数组下标，与画布右侧锚点「从上到下」的顺序一致。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BranchNodeHandler implements WorkflowNodeHandler {

    /** 兜底分支的表达式字面量（画布约定） */
    private static final String DEFAULT_CASE = "default";

    private final VariableResolver variableResolver;

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.BRANCH.type();
    }

    /**
     * {@code cases} 必须拿到<b>未经内插</b>的原始文本：文本等值形式要在 {@code {{ }}} 被替换<b>之前</b>
     * 切出「左值 / 右值」的边界。否则模型若输出含 {@code =} 的内容（如 {@code a=b}），
     * 内插后的 {@code a=b = code} 切分就会错位。边界只有原始文本里才存在。
     */
    @Override
    public Set<String> rawConfigKeys() {
        return Set.of("cases");
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        List<?> cases = asCaseList(context);
        int defaultIndex = -1;

        for (int index = 0; index < cases.size(); index++) {
            Map<?, ?> item = asCase(cases.get(index), context);
            String expression = asText(item.get("expression"));
            if (!StringUtils.hasText(expression)) {
                continue;
            }
            if (DEFAULT_CASE.equals(expression.trim())) {
                // 兜底分支只登记下标，留到最后再用（它是「前面都不成立」才走）
                if (defaultIndex < 0) {
                    defaultIndex = index;
                }
                continue;
            }
            if (evaluateCase(expression, context)) {
                log.info("工作流分支命中: nodeId={}, caseIndex={}, caseName={}",
                        context.nodeId(), index, item.get("label"));
                return output(index, item.get("label"));
            }
        }

        if (defaultIndex < 0) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "分支节点 " + context.nodeId() + " 没有表达式成立，且没有兜底分支");
        }
        log.info("工作流分支走兜底: nodeId={}, caseIndex={}", context.nodeId(), defaultIndex);
        Map<?, ?> fallback = asCase(cases.get(defaultIndex), context);
        return output(defaultIndex, fallback.get("label"));
    }

    private Map<String, Object> output(int caseIndex, Object caseName) {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put(BRANCH_CASE_INDEX, caseIndex);
        output.put("caseName", caseName == null ? null : String.valueOf(caseName));
        return output;
    }

    /** 按 {@link #type()} 上的三种写法依次判定 */
    private boolean evaluateCase(String rawExpression, NodeExecutionContext context) {
        String expression = rawExpression.trim();

        if (expression.startsWith(VariableResolver.CONDITION_OPEN)) {
            return variableResolver.evaluateCondition(expression, context.inputs(), context.outputs());
        }

        int at = indexOfComparison(expression);
        // 左侧含 {{ }} 才算文本等值：见类注释，这条限制是为了不让裸 SpEL 被误判成文本比较。
        // at == 0（如 "= code"）不是合法 SpEL，也交给 compareText，好报出「缺少左值」而不是 SpEL 的 EL1032E
        if (at == 0 || (at > 0 && expression.substring(0, at).contains(VariableResolver.VALUE_OPEN))) {
            return compareText(expression, at, context);
        }

        // 裸 SpEL：先做 {{ }} 内插（支持 "{{inputs.score}} > 60" 这种混写），再补 #{ } 求值
        return variableResolver.evaluateCondition(
                render(variableResolver.resolveString(expression, context.inputs(), context.outputs())),
                context.inputs(), context.outputs());
    }

    /**
     * 文本等值比较：两侧各自内插后按<b>字符串</b>比。返回的是「是否成立」，
     * 所以 {@code !=} 要取反。
     */
    private boolean compareText(String expression, int at, NodeExecutionContext context) {
        boolean negated = expression.charAt(at) == '!';
        int operatorLength = negated ? 2
                : (at + 1 < expression.length() && expression.charAt(at + 1) == '=' ? 2 : 1);

        String left = expression.substring(0, at).trim();
        if (left.isEmpty()) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "分支节点 " + context.nodeId() + " 的条件缺少左值：" + SpelEvaluator.abbreviate(expression));
        }
        String leftValue = render(variableResolver.resolveString(left, context.inputs(), context.outputs()));
        String rightValue = render(variableResolver.resolveString(
                expression.substring(at + operatorLength).trim(), context.inputs(), context.outputs()));

        return negated != leftValue.equals(rightValue);
    }

    /**
     * 找文本等值形式的比较符位置，找不到返回 -1。
     *
     * <p>{@code >=} / {@code <=} 是 SpEL 的大小比较，不算；{@code !=} 只有紧跟 {@code =} 时才算。</p>
     */
    private static int indexOfComparison(String expression) {
        for (int i = 0; i < expression.length(); i++) {
            char current = expression.charAt(i);
            if (current == '>' || current == '<') {
                if (i + 1 < expression.length() && expression.charAt(i + 1) == '=') {
                    i++;
                }
                continue;
            }
            if (current == '!') {
                if (i + 1 < expression.length() && expression.charAt(i + 1) == '=') {
                    return i;
                }
                continue;
            }
            if (current == '=') {
                return i;
            }
        }
        return -1;
    }

    /** 内插结果渲染成文本：null → 空串（与 VariableResolver 的拼接规则一致），其余 toString */
    private String render(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private List<?> asCaseList(NodeExecutionContext context) {
        Object raw = context.config().get("cases");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "分支节点 " + context.nodeId() + " 未配置分支条件");
        }
        return list;
    }

    private Map<?, ?> asCase(Object item, NodeExecutionContext context) {
        if (item instanceof Map<?, ?> map) {
            return map;
        }
        throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                "分支节点 " + context.nodeId() + " 的分支条件结构非法");
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
