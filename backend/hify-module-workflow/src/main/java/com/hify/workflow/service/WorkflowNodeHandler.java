package com.hify.workflow.service;

import java.util.Map;
import java.util.Set;

/**
 * 工作流节点处理器：一种节点类型一个实现，由 {@link WorkflowNodeRegistry} 按 {@link #type()} 装配。
 *
 * <p><b>输出契约</b>（会作为 {@code outputs[节点id]} 供下游 {@code {{outputs['x'].y}}} 引用）：</p>
 * <ul>
 *   <li>{@code start} → 运行入参本身</li>
 *   <li>{@code llm} → {@code {text, finishReason, usage}}</li>
 *   <li>{@code knowledge_retrieval} → {@code {text, sources}}</li>
 *   <li>{@code branch} → {@code {caseIndex, caseName}}，{@code caseIndex} 是引擎路由的依据（见下）</li>
 *   <li>{@code aggregate} → {@code {text}}</li>
 *   <li>{@code http} → {@code {status, body}}</li>
 *   <li>{@code code} → {@code {text}}</li>
 *   <li>{@code end} → 上游输出合并</li>
 * </ul>
 */
public interface WorkflowNodeHandler {

    /**
     * 分支节点输出里的「选中分支下标」键。
     *
     * <p>条件分支是本接口唯一的<b>路由型</b>节点：它必须知道自己选中了第几个分支，引擎据此只激活
     * 锚点序号匹配的那条出边（{@code {节点id}-out-{下标}}），其余出边一律发 SKIP 信号。
     * 这一步是分支汇合不死锁的关键——没走的分支也必须发出裁决信号，汇合节点的入边计数才能归零。</p>
     */
    String BRANCH_CASE_INDEX = "caseIndex";

    /** 该实现负责的节点类型，取值见 {@code WorkflowNodeTypeEnum.type()} */
    String type();

    /**
     * 本节点<b>不希望被引擎预解析</b>的配置键（默认无）。
     *
     * <p>引擎在执行前会对整个 config 做 {@code {{ }}} 内插。对绝大多数配置项这是对的（它们就是「值」），
     * 但代码执行节点的 {@code expression} 本身就是一段待求值的表达式——预解析会把
     * {@code {{outputs['llm_1'].text}}.substring(0, 100)} 直接内插成一段普通文本，表达式就废了。
     * 声明为 raw 的键会原样透传给处理器，由处理器自己求值。</p>
     */
    default Set<String> rawConfigKeys() {
        return Set.of();
    }

    /**
     * 执行节点。
     *
     * @param context 节点上下文（配置里的变量已解析）
     * @return 节点输出，供下游变量引用；返回 null 视为空输出
     * @throws RuntimeException 业务失败。引擎会捕获并把节点置 FAILED、中止本次运行
     */
    Map<String, Object> execute(NodeExecutionContext context);
}
