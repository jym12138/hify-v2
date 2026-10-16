package com.hify.workflow.dto.request;

import lombok.Data;

/**
 * 工作流运行实例分页查询入参。
 */
@Data
public class WorkflowInstanceQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，最大 100） */
    private Integer pageSize = 20;

    /** 按工作流定义过滤 */
    private Long definitionId;

    /** 状态过滤：RUNNING / SUCCESS / FAILED */
    private String status;
}
