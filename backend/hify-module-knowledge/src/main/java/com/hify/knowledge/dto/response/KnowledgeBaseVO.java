package com.hify.knowledge.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库出参。
 */
@Data
public class KnowledgeBaseVO {

    private Long id;
    private String name;
    private String description;
    private Long embeddingModelId;
    private Integer chunkSize;
    private Integer chunkOverlap;
    private Integer topK;
    private Double threshold;
    private String status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
