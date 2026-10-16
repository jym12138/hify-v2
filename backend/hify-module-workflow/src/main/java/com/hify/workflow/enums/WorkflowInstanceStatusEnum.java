package com.hify.workflow.enums;

/**
 * 工作流运行实例状态（存 {@link #name()} 字符串）。
 *
 * <p>由执行引擎写入：创建实例即 RUNNING，结束节点执行完置 SUCCESS，任一节点失败置 FAILED，
 * 用户主动取消置 CANCELLED。</p>
 */
public enum WorkflowInstanceStatusEnum {

    /** 执行中 */
    RUNNING,

    /** 执行成功（结束节点已完成） */
    SUCCESS,

    /** 执行失败（任一节点失败即中止：在途节点跑完，未跑到的节点没有执行记录） */
    FAILED,

    /**
     * 已取消（用户主动停止）。
     *
     * <p>与 {@link #FAILED} 的区别：FAILED 是「跑挂了」，CANCELLED 是「人让停的」。两者对在途节点的
     * 处理一致（都跑完并各自写真实终态），差别只在实例终态与前端提示口径。</p>
     */
    CANCELLED;
}
