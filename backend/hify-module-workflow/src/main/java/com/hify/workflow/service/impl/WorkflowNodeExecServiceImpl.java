package com.hify.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.workflow.domain.WorkflowNodeExec;
import com.hify.workflow.dto.response.WorkflowNodeExecDetailVO;
import com.hify.workflow.dto.response.WorkflowNodeExecVO;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeExecStatusEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.mapper.WorkflowInstanceMapper;
import com.hify.workflow.mapper.WorkflowNodeExecMapper;
import com.hify.workflow.service.WorkflowNodeExecService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 工作流节点执行记录实现：查询 + 执行引擎的落库写入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowNodeExecServiceImpl extends ServiceImpl<WorkflowNodeExecMapper, WorkflowNodeExec>
        implements WorkflowNodeExecService {

    private final WorkflowInstanceMapper workflowInstanceMapper;

    @Override
    public List<WorkflowNodeExecVO> listByInstance(Long instanceId) {
        // 实例不存在直接 5004，避免把「实例 id 写错」误判成「该次运行没有节点记录」
        if (workflowInstanceMapper.selectById(instanceId) == null) {
            throw new WorkflowException(WorkflowErrorCode.INSTANCE_NOT_FOUND, "运行实例不存在: id=" + instanceId);
        }

        LambdaQueryWrapper<WorkflowNodeExec> wrapper = new LambdaQueryWrapper<>();
        // 列表不取 input_json / output_json 大字段（db-standards §4.1）；展开单个节点走详情接口
        wrapper.select(WorkflowNodeExec::getId, WorkflowNodeExec::getInstanceId, WorkflowNodeExec::getNodeId,
                WorkflowNodeExec::getNodeType, WorkflowNodeExec::getStatus, WorkflowNodeExec::getErrorMsg,
                WorkflowNodeExec::getStartTime, WorkflowNodeExec::getEndTime, WorkflowNodeExec::getCreateTime);
        wrapper.eq(WorkflowNodeExec::getInstanceId, instanceId);
        // 按执行先后排序；同一时刻并发启动的节点用 id 兜底，保证分页/回显顺序稳定
        wrapper.orderByAsc(WorkflowNodeExec::getCreateTime, WorkflowNodeExec::getId);

        return list(wrapper).stream().map(this::toVO).toList();
    }

    @Override
    public WorkflowNodeExecDetailVO getDetail(Long id) {
        WorkflowNodeExec nodeExec = getById(id);
        if (nodeExec == null) {
            throw new WorkflowException(WorkflowErrorCode.NODE_EXEC_NOT_FOUND, "节点执行记录不存在: id=" + id);
        }
        return toDetailVO(nodeExec);
    }

    // ---------------- 执行引擎写入 ----------------

    @Override
    public Long startExec(Long instanceId, String nodeId, String nodeType) {
        WorkflowNodeExec exec = new WorkflowNodeExec();
        exec.setInstanceId(instanceId);
        exec.setNodeId(nodeId);
        exec.setNodeType(nodeType);
        exec.setStatus(WorkflowNodeExecStatusEnum.RUNNING.name());
        exec.setStartTime(LocalDateTime.now());
        save(exec);
        return exec.getId();
    }

    @Override
    public Long recordNotRun(Long instanceId, String nodeId, String nodeType, WorkflowNodeExecStatusEnum status) {
        WorkflowNodeExec exec = new WorkflowNodeExec();
        exec.setInstanceId(instanceId);
        exec.setNodeId(nodeId);
        exec.setNodeType(nodeType);
        exec.setStatus(status.name());
        // 没有执行过程，起止时间同刻
        LocalDateTime now = LocalDateTime.now();
        exec.setStartTime(now);
        exec.setEndTime(now);
        save(exec);
        return exec.getId();
    }

    @Override
    public void finishExec(Long execId, WorkflowNodeExecStatusEnum status, Object input, Object output, String errorMsg) {
        WorkflowNodeExec exec = new WorkflowNodeExec();
        exec.setId(execId);
        exec.setStatus(status.name());
        exec.setInputJson(input);
        exec.setOutputJson(output);
        exec.setErrorMsg(errorMsg);
        exec.setEndTime(LocalDateTime.now());
        // 同 WorkflowInstanceServiceImpl.markFinished：jsonb 字段必须走 updateById 才带得上 JacksonTypeHandler
        updateById(exec);
    }

    @Override
    public int cancelRunningByInstanceIds(Collection<Long> instanceIds) {
        if (instanceIds == null || instanceIds.isEmpty()) {
            return 0;
        }
        LambdaUpdateWrapper<WorkflowNodeExec> wrapper = new LambdaUpdateWrapper<>();
        wrapper.in(WorkflowNodeExec::getInstanceId, instanceIds)
                .eq(WorkflowNodeExec::getStatus, WorkflowNodeExecStatusEnum.RUNNING.name())
                .set(WorkflowNodeExec::getStatus, WorkflowNodeExecStatusEnum.CANCELLED.name())
                .set(WorkflowNodeExec::getEndTime, LocalDateTime.now());
        return baseMapper.update(null, wrapper);
    }

    private WorkflowNodeExecVO toVO(WorkflowNodeExec nodeExec) {
        WorkflowNodeExecVO vo = new WorkflowNodeExecVO();
        vo.setId(nodeExec.getId());
        vo.setInstanceId(nodeExec.getInstanceId());
        vo.setNodeId(nodeExec.getNodeId());
        vo.setNodeType(nodeExec.getNodeType());
        vo.setStatus(nodeExec.getStatus());
        vo.setErrorMsg(nodeExec.getErrorMsg());
        vo.setStartTime(nodeExec.getStartTime());
        vo.setEndTime(nodeExec.getEndTime());
        vo.setCreateTime(nodeExec.getCreateTime());
        return vo;
    }

    private WorkflowNodeExecDetailVO toDetailVO(WorkflowNodeExec nodeExec) {
        WorkflowNodeExecDetailVO vo = new WorkflowNodeExecDetailVO();
        vo.setId(nodeExec.getId());
        vo.setInstanceId(nodeExec.getInstanceId());
        vo.setNodeId(nodeExec.getNodeId());
        vo.setNodeType(nodeExec.getNodeType());
        vo.setStatus(nodeExec.getStatus());
        vo.setInputJson(nodeExec.getInputJson());
        vo.setOutputJson(nodeExec.getOutputJson());
        vo.setErrorMsg(nodeExec.getErrorMsg());
        vo.setStartTime(nodeExec.getStartTime());
        vo.setEndTime(nodeExec.getEndTime());
        vo.setCreateTime(nodeExec.getCreateTime());
        return vo;
    }
}
