package com.hify.knowledge.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分段详情出参（含完整内容；向量不回传）。
 */
@Data
public class DocumentSegmentDetailVO {

    private Long id;
    private Long kbId;
    private Long documentId;
    private String documentName;
    private Integer chunkIndex;
    private String titlePath;
    private Integer tokenCount;
    private Integer charOffset;
    private String content;
    private LocalDateTime createTime;
}
