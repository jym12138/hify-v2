package com.hify.knowledge.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档出参。
 *
 * <p>{@code segmentCount} 仅详情接口回填，列表接口为 null（避免 N+1 查询）。</p>
 */
@Data
public class DocumentVO {

    private Long id;
    private Long kbId;
    private String name;
    private String fileType;
    private Long fileSize;
    private String status;
    private String errorMsg;
    private Long segmentCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
