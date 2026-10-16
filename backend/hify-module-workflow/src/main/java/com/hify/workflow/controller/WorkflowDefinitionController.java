package com.hify.workflow.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.workflow.dto.request.WorkflowDefinitionCreateRequest;
import com.hify.workflow.dto.request.WorkflowDefinitionQuery;
import com.hify.workflow.dto.request.WorkflowDefinitionUpdateRequest;
import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.dto.response.WorkflowDefinitionVO;
import com.hify.workflow.service.WorkflowDefinitionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工作流定义管理接口：/api/v1/workflow/definitions（登录态可访问，鉴权由 sa-token 拦截器统一保证）。
 */
@RestController
@RequestMapping("/api/v1/workflow/definitions")
@RequiredArgsConstructor
public class WorkflowDefinitionController {

    private final WorkflowDefinitionService workflowDefinitionService;

    @GetMapping
    public Result<PageResult<WorkflowDefinitionVO>> page(WorkflowDefinitionQuery query) {
        return Result.ok(workflowDefinitionService.pageDefinitions(query));
    }

    @GetMapping("/{id}")
    public Result<WorkflowDefinitionDetailVO> detail(@PathVariable Long id) {
        return Result.ok(workflowDefinitionService.getDetail(id));
    }

    @PostMapping
    @Log("workflow.definition.create")
    public Result<WorkflowDefinitionDetailVO> create(@Valid @RequestBody WorkflowDefinitionCreateRequest request) {
        return Result.ok(workflowDefinitionService.create(request));
    }

    @PutMapping("/{id}")
    @Log("workflow.definition.update")
    public Result<WorkflowDefinitionDetailVO> update(@PathVariable Long id,
                                                     @Valid @RequestBody WorkflowDefinitionUpdateRequest request) {
        return Result.ok(workflowDefinitionService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @Log("workflow.definition.delete")
    public Result<Void> delete(@PathVariable Long id) {
        workflowDefinitionService.delete(id);
        return Result.ok();
    }
}
