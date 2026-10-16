package com.hify.chat.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话出参。
 */
@Data
public class ConversationVO {

    /** 会话 id */
    private Long id;

    /** 归属应用 id */
    private Long appId;

    /** 会话标题 */
    private String title;

    /** 创建时间 */
    private LocalDateTime createTime;

    /** 最近活跃时间 */
    private LocalDateTime updateTime;
}
