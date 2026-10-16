package com.hify.knowledge.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分段列表出参（不含完整 content 大字段，只带前 200 字预览，见 db-standards）。
 */
@Data
public class DocumentSegmentVO {

    private Long id;
    private Long documentId;
    private Integer chunkIndex;
    private String titlePath;
    private Integer tokenCount;
    private Integer charOffset;
    private String contentPreview;
    private LocalDateTime createTime;
}
