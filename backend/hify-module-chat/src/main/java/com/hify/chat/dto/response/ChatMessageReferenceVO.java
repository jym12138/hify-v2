package com.hify.chat.dto.response;

import lombok.Data;

/**
 * 消息引用出参（引用溯源快照回显；回答正文里的 {@code [n]} 按 {@link #refIndex} 匹配本列表）。
 */
@Data
public class ChatMessageReferenceVO {

    /** 引用编号 [n]，与回答正文中的编号一致 */
    private Integer refIndex;

    /** 命中分段 id */
    private Long segmentId;

    /** 所属知识库 id */
    private Long kbId;

    /** 所属文档 id */
    private Long documentId;

    /** 文档名（快照） */
    private String documentName;

    /** 标题路径（快照） */
    private String titlePath;

    /** 块序号 */
    private Integer chunkIndex;

    /** 检索相似度（1 - 余弦距离，越大越相关） */
    private Double score;

    /** 块正文（快照，前端展开引用时展示） */
    private String content;
}
