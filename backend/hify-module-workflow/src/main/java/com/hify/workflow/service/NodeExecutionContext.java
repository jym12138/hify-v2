package com.hify.workflow.service;

import java.util.Map;

/**
 * 节点执行上下文（引擎 → 节点处理器）。
 *
 * <p>{@code config} 里的变量（{@code {{ }}}）已由引擎解析完毕，处理器直接取值即可，
 * 不需要（也不应该）自己去碰表达式。</p>
 *
 * @param instanceId      本次运行实例 id
 * @param appId           所属应用 id（LLM 节点记 llm_call_log 要用）
 * @param nodeId          节点 id（变量引用键、日志用）
 * @param nodeType        节点类型
 * @param config          节点配置，变量已解析
 * @param inputs          运行入参
 * @param outputs         全部节点输出快照（已完成的所有节点，不含自己）
 * @param upstreamOutputs 直接上游节点的输出合并；分支未走的那条腿没有输出，自然缺席
 * @param upstreamByNode  直接上游节点的输出，按<b>入边顺序</b>排列（nodeId → 该上游的输出）。
 *                        合并视图 {@code upstreamOutputs} 同名 key 会互相覆盖（两路都是 {@code text} 时只剩一个），
 *                        需要「逐路都要」的节点（变量聚合）必须用本字段，不能用合并视图。
 */
public record NodeExecutionContext(
        Long instanceId,
        Long appId,
        String nodeId,
        String nodeType,
        Map<String, Object> config,
        Map<String, Object> inputs,
        Map<String, Object> outputs,
        Map<String, Object> upstreamOutputs,
        Map<String, Map<String, Object>> upstreamByNode) {
}
