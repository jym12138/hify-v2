package com.hify.chat.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 消息出参。
 */
@Data
public class ChatMessageVO {

    /** 消息 id */
    private Long id;

    /** 会话 id */
    private Long conversationId;

    /** 角色：user / assistant（历史不含 system） */
    private String role;

    /** 内容 */
    private String content;

    /** 提示 token 数（assistant 消息有值） */
    private Long promptTokens;

    /** 补全 token 数（assistant 消息有值） */
    private Long completionTokens;

    /** 引用溯源列表（assistant 消息走 RAG 时有值，按 refIndex 升序；无引用为 null） */
    private List<ChatMessageReferenceVO> references;

    /** 工作流型应用的回答对应的运行实例 id（前端据此打开「运行详情」；对话型应用为 null） */
    private Long wfInstanceId;

    /** 创建时间 */
    private LocalDateTime createTime;
}
