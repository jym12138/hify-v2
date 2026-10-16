package com.hify.workflow.service;

/**
 * 调度期的节点状态（引擎内部，不落库）。
 *
 * <p>与落库的 {@code WorkflowNodeExecStatusEnum} 不同：这里多一个 {@link #PENDING}（尚未轮到），
 * 而落库只在节点真正开始/结束时写记录。终态四选一：{@link #SUCCESS} / {@link #FAILED} /
 * {@link #SKIPPED} / {@link #CANCELLED}。</p>
 */
public enum NodeRuntimeStatus {

    /** 尚未轮到（入边还没全部裁决） */
    PENDING,

    /** 执行中 */
    RUNNING,

    /** 执行成功 */
    SUCCESS,

    /** 执行失败 */
    FAILED,

    /** 已跳过（条件分支未选中的路径） */
    SKIPPED,

    /**
     * 已取消（用户点了「停止运行」，节点已激活但还没轮到就跑不到了）。
     *
     * <p>与 {@link #SKIPPED} 分开是为了落库口径准确：SKIPPED 是「本来就不该跑」，
     * CANCELLED 是「本来该跑，人喊停」。两者在调度上等价——都是终态、都不再往下传播激活。</p>
     */
    CANCELLED;

    /** 是否已到终态 */
    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == SKIPPED || this == CANCELLED;
    }
}
