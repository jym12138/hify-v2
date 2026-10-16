package com.hify.chat.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 引用溯源快照实体（表 chat_message_reference，只增：不更新、不逻辑删除）。
 *
 * <p>回答落库时把「当时的检索命中」存快照，避免文档后续更新/删除影响历史回答的引用展示
 * （tech-solutions §3.8）。字段与 knowledge 模块的 {@code RetrievalHit} 一一对应。</p>
 */
@Data
@TableName("chat_message_reference")
public class ChatMessageReference implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 归属消息（chat_message.id，assistant 消息） */
    private Long messageId;

    /** 引用编号 [n]，与 prompt 中资料块的编号一致 */
    private Integer refIndex;

    /** 命中分段 id（kb_segment.id，弱关联） */
    private Long segmentId;

    /** 所属知识库 id */
    private Long kbId;

    /** 所属文档 id（kb_document.id，弱关联） */
    private Long documentId;

    /** 文档名快照 */
    private String documentName;

    /** 标题路径快照 */
    private String titlePath;

    /** 块序号 */
    private Integer chunkIndex;

    /** 检索相似度快照 */
    private Double score;

    /** 块正文快照 */
    private String chunkContentSnapshot;

    /** 创建时间 */
    private LocalDateTime createTime;
}
