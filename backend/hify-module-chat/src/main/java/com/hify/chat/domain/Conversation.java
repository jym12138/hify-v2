package com.hify.chat.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 会话实体（表 chat_conversation，按应用 + 用户维度）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("chat_conversation")
public class Conversation extends BaseEntity {

    /** 归属应用（sys_app.id，弱关联无物理外键） */
    private Long appId;

    /** 会话归属用户（sys_user.id） */
    private Long userId;

    /** 会话标题（首条用户消息截断生成） */
    private String title;
}
