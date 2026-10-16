package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 节点执行记录详情出参（含节点输入/输出，供前端展开单个节点排查）。
 */
@Data
public class WorkflowNodeExecDetailVO {

    private Long id;
    private Long instanceId;
    private String nodeId;
    private String nodeType;
    private String status;

    /** 节点入参（变量已解析后的实际值） */
    private Object inputJson;

    /** 节点输出 */
    private Object outputJson;

    private String errorMsg;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime createTime;
}
