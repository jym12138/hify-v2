package com.hify.workflow.service;

import com.hify.common.result.PageResult;
import com.hify.workflow.dto.request.WorkflowDefinitionCreateRequest;
import com.hify.workflow.dto.request.WorkflowDefinitionQuery;
import com.hify.workflow.dto.request.WorkflowDefinitionUpdateRequest;
import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.dto.response.WorkflowDefinitionVO;

/**
 * 工作流定义管理业务。
 */
public interface WorkflowDefinitionService {

    /** 分页查询（列表不返回 graphJson 大字段） */
    PageResult<WorkflowDefinitionVO> pageDefinitions(WorkflowDefinitionQuery query);

    /** 详情（含 graphJson 画布） */
    WorkflowDefinitionDetailVO getDetail(Long id);

    /** 创建（新建为 DRAFT、修订号 1） */
    WorkflowDefinitionDetailVO create(WorkflowDefinitionCreateRequest request);

    /** 更新（graphJson 变更时修订号 +1） */
    WorkflowDefinitionDetailVO update(Long id, WorkflowDefinitionUpdateRequest request);

    /** 删除（逻辑删定义，并逻辑删其下运行实例；节点执行记录保留） */
    void delete(Long id);
}
