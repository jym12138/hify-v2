package com.hify.chat.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 消息实体（表 chat_message，只增：不更新、不逻辑删除）。
 */
@Data
@TableName("chat_message")
public class ChatMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 归属会话（chat_conversation.id） */
    private Long conversationId;

    /** 角色：system / user / assistant */
    private String role;

    /** 内容 */
    private String content;

    /** 提示 token 数（assistant 消息填：本次调用用量快照） */
    private Long promptTokens;

    /** 补全 token 数（assistant 消息填） */
    private Long completionTokens;

    /** 工作流型应用的回答对应的运行实例 id（wf_instance.id 弱关联）；对话型应用为 NULL */
    private Long wfInstanceId;

    /** 创建时间 */
    private LocalDateTime createTime;
}
