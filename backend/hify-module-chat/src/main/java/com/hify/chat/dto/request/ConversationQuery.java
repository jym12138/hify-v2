package com.hify.chat.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 会话分页查询入参（限定当前用户 + 应用维度）。
 */
@Data
public class ConversationQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20） */
    private Integer pageSize = 20;

    /** 应用 id（sys_app.id） */
    @NotNull(message = "应用 id 不能为空")
    private Long appId;
}
