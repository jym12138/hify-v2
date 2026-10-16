package com.hify.workflow.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 节点执行记录列表出参（画布染色用，刻意不含 inputJson / outputJson 大字段）。
 *
 * <p>展开单个节点看输入输出时走详情接口（{@code GET /api/v1/workflow/node-execs/{id}}）。</p>
 */
@Data
public class WorkflowNodeExecVO {

    private Long id;
    private Long instanceId;
    private String nodeId;
    private String nodeType;
    private String status;
    private String errorMsg;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private LocalDateTime createTime;
}
