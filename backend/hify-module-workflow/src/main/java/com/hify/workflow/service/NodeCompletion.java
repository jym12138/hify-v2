package com.hify.workflow.service;

import java.util.Map;

/**
 * 节点执行完成事件（节点线程 → 协调器）。
 *
 * <p>节点线程只做两件事：把输出写进 {@code outputs}、把本对象 {@code offer} 进完成队列。
 * 所有「提交下一个节点」的动作都留在协调器循环里做，因此不会形成调用栈嵌套
 * （见 {@link ExecutionRun} 的调度模型说明）。</p>
 *
 * <p>三种结局：成功、失败、<b>开跑前就被取消</b>。第三种不是「失败」——节点压根没执行，没有
 * exec 记录，不该记失败原因；也不是「成功」——它没有输出可供下游取值。</p>
 *
 * @param nodeId       完成的节点 id
 * @param outcome      结局
 * @param output       节点输出；非成功时为 null
 * @param errorMessage 失败原因；非失败时为 null
 */
public record NodeCompletion(String nodeId, NodeOutcome outcome, Map<String, Object> output, String errorMessage) {

    /** 节点完成结局 */
    public enum NodeOutcome {
        /** 执行成功 */
        SUCCESS,
        /** 执行失败 */
        FAILURE,
        /** 已提交但尚未开跑就被取消（用户点了「停止运行」） */
        CANCELLED
    }

    public static NodeCompletion success(String nodeId, Map<String, Object> output) {
        return new NodeCompletion(nodeId, NodeOutcome.SUCCESS, output, null);
    }

    public static NodeCompletion failure(String nodeId, String errorMessage) {
        return new NodeCompletion(nodeId, NodeOutcome.FAILURE, null, errorMessage);
    }

    public static NodeCompletion cancelled(String nodeId) {
        return new NodeCompletion(nodeId, NodeOutcome.CANCELLED, null, null);
    }

    public boolean success() {
        return outcome == NodeOutcome.SUCCESS;
    }

    public boolean cancelled() {
        return outcome == NodeOutcome.CANCELLED;
    }
}
