package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 工作流定义详情出参（含 graphJson 画布大字段，供前端 LogicFlow 渲染）。
 */
@Data
public class WorkflowDefinitionDetailVO {

    private Long id;
    private Long appId;
    private String name;

    /** 画布定义：{"nodes":[...],"edges":[...]} */
    private Map<String, Object> graphJson;

    private Integer version;
    private String status;
    private Long createBy;
    private Long updateBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
