package com.hify.workflow.service;

import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.exception.WorkflowException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.PropertyAccessor;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.DataBindingPropertyAccessor;
import org.springframework.expression.spel.support.SimpleEvaluationContext;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 受限 SpEL 求值器：解析（带缓存）+ 黑名单拦截 + 沙箱执行。工作流里所有 {@code {{ }}} 内插与
 * {@code #{ }} 条件的求值都收口到这里。
 *
 * <p><b>沙箱</b>：只用 {@link SimpleEvaluationContext}，<b>绝不用 {@code StandardEvaluationContext}</b>。
 * 它从根上不提供类型引用、构造器调用与 bean 解析，因此 {@code T(java.lang.Runtime)}、
 * {@code new java.io.File(..)}、{@code @someBean} 一律在解析/求值阶段被拒（已实测）。</p>
 *
 * <p><b>黑名单</b>：只拦「在任何合法表达式里都不可能出现」的片段，目的是把沙箱的
 * {@code EL1005E: Type cannot be found} 换成中文可读报错。<b>刻意保持精简</b>——像 {@code new}、
 * {@code @} 这类若写进黑名单，会误伤字符串字面量（{@code #{inputs.q == 'new product'}}、
 * {@code #{inputs.email == 'a@b.com'}}），而它们本就被沙箱拦住，不值得用误报换。</p>
 *
 * <p><b>变量绑定</b>：用 {@code withRootObject} 而非 {@code setVariable}——根对象是
 * {@code {inputs: .., outputs: ..}}，这样前端契约里的裸写 {@code inputs.question} /
 * {@code outputs['llm_1'].text} 才能解析（{@code setVariable} 只认 {@code #inputs} 前缀写法）。</p>
 */
@Slf4j
@Component
public class SpelEvaluator {

    /** 单个表达式长度上限（防解析期资源耗尽） */
    private static final int MAX_EXPRESSION_LENGTH = 2000;

    /** 表达式缓存条数上限，超出整体清空（工作流表达式基数极小，不会频繁触发） */
    private static final int MAX_CACHE_SIZE = 512;

    /** 报错信息里表达式截断长度 */
    private static final int ABBREVIATE_LENGTH = 80;

    private static final String INPUTS = "inputs";
    private static final String OUTPUTS = "outputs";

    /**
     * {@link MapAccessor} 让 {@code outputs['llm_1']} 这类 Map 能按属性访问（{@code .text}）；
     * {@link DataBindingPropertyAccessor} 只读访问 POJO 属性，并顺带禁掉 {@code getClass()} 之类的取值器。
     * 两者都无状态，构造一次复用。
     */
    private static final PropertyAccessor[] PROPERTY_ACCESSORS = {
            new MapAccessor(),
            DataBindingPropertyAccessor.forReadOnlyAccess()
    };

    /** 「绝不可能合法」的片段；沙箱已挡住这些能力，这里只为给出更清楚的中文报错 */
    private static final Pattern[] FORBIDDEN_PATTERNS = {
            Pattern.compile("\\bT\\s*\\("),        // 类型引用：T(java.lang.Runtime)
            Pattern.compile("\\.class\\b"),        // Class 对象
            Pattern.compile("\\bgetClass\\s*\\("),
            Pattern.compile("\\bgetClassLoader\\b"),
            Pattern.compile("\\bforName\\s*\\("),
            Pattern.compile("\\bClassLoader\\b"),
            Pattern.compile("\\bScriptEngine\\b")
    };

    private final ExpressionParser parser = new SpelExpressionParser();
    private final Map<String, Expression> expressionCache = new ConcurrentHashMap<>();

    /**
     * 求值单个表达式。
     *
     * @param expression 表达式源码（不含 {@code {{ }}} / {@code #{ }} 定界符）
     * @param inputs     运行入参，表达式里以 {@code inputs} 访问
     * @param outputs    各节点输出，表达式里以 {@code outputs['节点id']} 访问
     * @return 求值结果，可能是任意类型（整串内插时靠它保留原始类型）
     * @throws WorkflowException 5009 语法错误 / 命中黑名单 / 求值失败
     */
    public Object evaluate(String expression, Map<String, Object> inputs, Map<String, Object> outputs) {
        Expression parsed = parse(expression);

        Map<String, Object> root = new LinkedHashMap<>(4);
        root.put(INPUTS, inputs == null ? Map.of() : inputs);
        root.put(OUTPUTS, outputs == null ? Map.of() : outputs);

        SimpleEvaluationContext context = SimpleEvaluationContext
                .forPropertyAccessors(PROPERTY_ACCESSORS)
                .withInstanceMethods()
                .withRootObject(root)
                .build();
        try {
            return parsed.getValue(context);
        } catch (Exception e) {
            throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                    "变量表达式求值失败：" + abbreviate(expression) + "（" + rootCauseMessage(e) + "）", e);
        }
    }

    /** 解析 + 校验 + 缓存；命中缓存时黑名单不再重复扫（同一个串只扫一次） */
    private Expression parse(String expression) {
        String source = expression == null ? "" : expression.trim();
        if (source.isEmpty()) {
            throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR, "变量表达式为空");
        }
        if (source.length() > MAX_EXPRESSION_LENGTH) {
            throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                    "变量表达式过长（上限 " + MAX_EXPRESSION_LENGTH + " 字符）：" + abbreviate(source));
        }

        Expression cached = expressionCache.get(source);
        if (cached != null) {
            return cached;
        }

        for (Pattern forbidden : FORBIDDEN_PATTERNS) {
            if (forbidden.matcher(source).find()) {
                log.warn("拦截工作流变量表达式，命中黑名单 [{}]：{}", forbidden.pattern(), abbreviate(source));
                throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                        "变量表达式包含不允许的内容：" + abbreviate(source));
            }
        }

        if (expressionCache.size() >= MAX_CACHE_SIZE) {
            expressionCache.clear();
        }
        Expression parsed;
        try {
            parsed = parser.parseExpression(source);
        } catch (Exception e) {
            throw new WorkflowException(WorkflowErrorCode.VARIABLE_RESOLVE_ERROR,
                    "变量表达式语法错误：" + abbreviate(source) + "（" + rootCauseMessage(e) + "）", e);
        }
        expressionCache.put(source, parsed);
        return parsed;
    }

    /** 取最内层异常的消息首行：SpEL 的异常链外层信息量低，真正的病因在最里层 */
    private String rootCauseMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        int newline = message.indexOf('\n');
        return newline > 0 ? message.substring(0, newline) : message;
    }

    /** 截断长表达式，避免报错信息被整段提示词撑爆 */
    static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= ABBREVIATE_LENGTH
                ? text
                : text.substring(0, ABBREVIATE_LENGTH) + "...";
    }
}
