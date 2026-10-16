package com.hify.workflow.enums;

import lombok.Getter;

/**
 * 工作流模块错误码（5000-5999 段，见 code-organization §8.5）。
 */
@Getter
public enum WorkflowErrorCode {

    /** 工作流定义不存在 */
    DEFINITION_NOT_FOUND(5001, "工作流不存在"),

    /** 画布结构非法：graph_json 必须是对象且含 nodes / edges 两个数组 */
    GRAPH_INVALID(5002, "工作流图结构非法：需包含 nodes 与 edges 数组"),

    /** 定义状态非法（仅 DRAFT / PUBLISHED） */
    DEFINITION_STATUS_INVALID(5003, "工作流状态非法"),

    /** 运行实例不存在 */
    INSTANCE_NOT_FOUND(5004, "运行实例不存在"),

    /** 节点执行记录不存在 */
    NODE_EXEC_NOT_FOUND(5005, "节点执行记录不存在"),

    /** 工作流定义不可运行（画布为空、已删除等） */
    DEFINITION_NOT_RUNNABLE(5006, "工作流不可运行"),

    /** 图结构不满足运行条件：无开始节点、无结束节点、边悬空、节点类型不支持等 */
    GRAPH_NOT_RUNNABLE(5007, "工作流图不满足运行条件"),

    /** 图存在环（MVP 只支持无环图，循环留待迭代容器节点） */
    GRAPH_HAS_CYCLE(5008, "工作流图存在循环"),

    /** 变量表达式解析/求值失败 */
    VARIABLE_RESOLVE_ERROR(5009, "变量表达式求值失败"),

    /** HTTP 节点目标地址被安全策略拒绝（SSRF 防护） */
    HTTP_URL_BLOCKED(5010, "目标地址不允许访问"),

    /** 运行中的实例数达到上限 */
    RUN_CONCURRENCY_LIMIT(5011, "运行中的工作流过多，请稍后重试"),

    /** 运行任务提交到线程池失败（池已关停，通常是应用正在关闭） */
    RUN_SUBMIT_FAILED(5012, "运行任务提交失败，请稍后重试");

    private final int code;
    private final String message;

    WorkflowErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
