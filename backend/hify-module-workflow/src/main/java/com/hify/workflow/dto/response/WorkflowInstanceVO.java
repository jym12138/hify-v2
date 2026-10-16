package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工作流运行实例列表出参（刻意不含 inputJson / outputJson：大字段，db-standards §4.1）。
 */
@Data
public class WorkflowInstanceVO {

    private Long id;
    private Long definitionId;
    private String status;
    private String errorMsg;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long createBy;
    private LocalDateTime createTime;
}
