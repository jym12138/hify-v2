package com.hify.workflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.workflow.domain.WorkflowNodeExec;

/**
 * 工作流节点执行记录数据访问（只增表：无逻辑删除，查询一律物理读）。
 */
public interface WorkflowNodeExecMapper extends BaseMapper<WorkflowNodeExec> {
}
