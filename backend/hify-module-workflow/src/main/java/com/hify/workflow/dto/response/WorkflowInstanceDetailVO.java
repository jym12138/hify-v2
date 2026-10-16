package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工作流运行实例详情出参（含运行入参/输出大字段）。
 */
@Data
public class WorkflowInstanceDetailVO {

    private Long id;
    private Long definitionId;
    private String status;

    /** 运行入参 */
    private Object inputJson;

    /** 运行输出（结束节点的输出） */
    private Object outputJson;

    private String errorMsg;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long createBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
