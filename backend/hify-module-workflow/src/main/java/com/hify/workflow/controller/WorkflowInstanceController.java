package com.hify.workflow.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.workflow.dto.request.WorkflowInstanceQuery;
import com.hify.workflow.dto.response.WorkflowInstanceDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceVO;
import com.hify.workflow.dto.response.WorkflowNodeExecVO;
import com.hify.workflow.service.WorkflowInstanceService;
import com.hify.workflow.service.WorkflowNodeExecService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 工作流运行实例查询接口：/api/v1/workflow/instances。
 *
 * <p>只读：实例由执行引擎在运行时写入（触发运行的接口属执行引擎，见 tech-solutions §2.9）。</p>
 */
@RestController
@RequestMapping("/api/v1/workflow/instances")
@RequiredArgsConstructor
public class WorkflowInstanceController {

    private final WorkflowInstanceService workflowInstanceService;
    private final WorkflowNodeExecService workflowNodeExecService;

    @GetMapping
    public Result<PageResult<WorkflowInstanceVO>> page(WorkflowInstanceQuery query) {
        return Result.ok(workflowInstanceService.pageInstances(query));
    }

    @GetMapping("/{id}")
    public Result<WorkflowInstanceDetailVO> detail(@PathVariable Long id) {
        return Result.ok(workflowInstanceService.getDetail(id));
    }

    /** 某次运行下各节点的执行记录（画布染色用；不含节点输入/输出，展开单节点走 node-execs 详情） */
    @GetMapping("/{instanceId}/nodes")
    public Result<List<WorkflowNodeExecVO>> nodes(@PathVariable Long instanceId) {
        return Result.ok(workflowNodeExecService.listByInstance(instanceId));
    }
}
