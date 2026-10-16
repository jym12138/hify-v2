package com.hify.chat.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 流式对话入参（SSE 接口，返回 SseEmitter，不走 Result 包装）。
 */
@Data
public class ChatStreamRequest {

    /** 应用 id（sys_app.id） */
    @NotNull(message = "应用 id 不能为空")
    private Long appId;

    /** 会话 id（可空：服务端按首条消息自动创建会话） */
    private Long conversationId;

    /** 用户输入 */
    @NotBlank(message = "消息不能为空")
    @Size(max = 4000, message = "消息最长 4000 字符")
    private String message;
}
