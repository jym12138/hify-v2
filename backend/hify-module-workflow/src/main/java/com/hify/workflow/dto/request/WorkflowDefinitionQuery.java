package com.hify.workflow.dto.request;

import lombok.Data;

/**
 * 工作流定义分页查询入参。
 */
@Data
public class WorkflowDefinitionQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，最大 100） */
    private Integer pageSize = 20;

    /** 按归属应用过滤 */
    private Long appId;

    /** 名称模糊搜索 */
    private String keyword;

    /** 状态过滤：DRAFT / PUBLISHED */
    private String status;
}
