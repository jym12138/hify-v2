package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工作流定义列表出参（刻意不含 graphJson：大字段，db-standards §4.1）。
 */
@Data
public class WorkflowDefinitionVO {

    private Long id;
    private Long appId;
    private String name;
    private Integer version;
    private String status;
    private Long createBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
