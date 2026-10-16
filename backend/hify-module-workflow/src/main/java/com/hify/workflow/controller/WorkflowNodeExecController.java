package com.hify.workflow.controller;

import com.hify.common.result.Result;
import com.hify.workflow.dto.response.WorkflowNodeExecDetailVO;
import com.hify.workflow.service.WorkflowNodeExecService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工作流节点执行记录接口：/api/v1/workflow/node-execs（只读，只增日志表）。
 */
@RestController
@RequestMapping("/api/v1/workflow/node-execs")
@RequiredArgsConstructor
public class WorkflowNodeExecController {

    private final WorkflowNodeExecService workflowNodeExecService;

    /** 单节点执行详情（含节点输入/输出，排查执行现场用） */
    @GetMapping("/{id}")
    public Result<WorkflowNodeExecDetailVO> detail(@PathVariable Long id) {
        return Result.ok(workflowNodeExecService.getDetail(id));
    }
}
