package com.hify.system.enums;

/**
 * 应用类型枚举（存 name() 字符串）。
 *
 * <p>CHAT = 绑模型 + 知识库，消息走 RAG + LLM 流式；WORKFLOW = 绑一个工作流定义，
 * 消息触发一次运行、最终输出作为回答。类型创建后不可改（与 appCode 同口径）。</p>
 */
public enum AppTypeEnum {

    /** 对话型应用：绑对话模型（+ 可选知识库），走 RAG 流式问答 */
    CHAT,

    /** 工作流型应用：绑一个工作流定义，消息触发运行；只允许运行已发布的工作流 */
    WORKFLOW
}
