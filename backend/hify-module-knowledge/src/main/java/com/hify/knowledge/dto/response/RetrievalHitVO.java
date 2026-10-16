package com.hify.knowledge.dto.response;

import lombok.Data;

/**
 * 检索命中出参（字段与 chat_message_reference 引用快照一一对应，下一轮 chat 直接复用）。
 */
@Data
public class RetrievalHitVO {

    private Long segmentId;
    private Long kbId;
    private Long documentId;
    private String documentName;
    private Integer chunkIndex;
    private String titlePath;
    private String content;
    private Double score;
}
