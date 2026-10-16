package com.hify.chat.enums;

import lombok.Getter;

/**
 * 对话模块错误码（6000-6999 段，见 code-organization §8.5）。
 */
@Getter
public enum ChatErrorCode {

    /** 会话不存在或不属于当前用户 */
    CONVERSATION_NOT_FOUND(6001, "会话不存在"),

    /** 应用不存在、已删除或已停用 */
    APP_UNAVAILABLE(6002, "应用不存在或已停用"),

    /** 应用未配置对话模型 */
    APP_MODEL_NOT_CONFIGURED(6003, "应用未配置对话模型，请到应用管理绑定模型"),

    /** LLM 流式线程池已满，请稍后重试 */
    STREAM_BUSY(6004, "对话服务繁忙，请稍后重试"),

    /** 开放接口：API Key 未绑定应用（无法确定用哪个应用的模型/提示词/知识库） */
    OPEN_API_KEY_NO_APP(6005, "该 API Key 未绑定应用，无法调用对话接口"),

    /** 开放接口：模型调用失败（非流式；流式走 SSE error 帧，同 6009） */
    OPEN_API_CHAT_ERROR(6006, "模型调用失败"),

    /** 流式输出过程中出错（LLM 调用失败/中断） */
    STREAM_ERROR(6009, "模型流式输出出错"),

    /** 工作流型应用未绑定工作流（或绑定的定义已被删除） */
    WORKFLOW_NOT_BOUND(6007, "该应用未绑定工作流，请到应用管理绑定"),

    /** 绑定的工作流未发布（对话只允许运行已发布的工作流） */
    WORKFLOW_NOT_PUBLISHED(6008, "绑定的工作流未发布，请先在工作流画布中发布"),

    /** 工作流运行失败（含提交失败、实例 FAILED/CANCELLED、并发上限等） */
    WORKFLOW_RUN_FAILED(6010, "工作流运行失败"),

    /** 工作流跑完了但没产出可展示的文本（例如输出为空对象） */
    WORKFLOW_EMPTY_OUTPUT(6011, "工作流未产出文本输出，请检查结束节点的上游"),

    /** 开放接口（/v1/open/chat/completions）不支持工作流型应用 */
    WORKFLOW_OPEN_API_UNSUPPORTED(6012, "开放接口暂不支持工作流型应用");

    private final int code;
    private final String message;

    ChatErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
