package com.hify.workflow.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.workflow.domain.WorkflowInstance;
import com.hify.workflow.dto.request.WorkflowInstanceQuery;
import com.hify.workflow.dto.response.WorkflowInstanceDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceVO;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowInstanceStatusEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.mapper.WorkflowInstanceMapper;
import com.hify.workflow.service.WorkflowInstanceService;
import com.hify.workflow.service.WorkflowNodeExecService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 工作流运行实例实现：查询 + 执行引擎的落库写入。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowInstanceServiceImpl extends ServiceImpl<WorkflowInstanceMapper, WorkflowInstance>
        implements WorkflowInstanceService {

    /** 孤儿实例的失败原因 */
    private static final String ORPHAN_ERROR_MESSAGE = "应用重启，运行中断";

    private final WorkflowNodeExecService workflowNodeExecService;

    @Override
    public PageResult<WorkflowInstanceVO> pageInstances(WorkflowInstanceQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<WorkflowInstance> wrapper = new LambdaQueryWrapper<>();
        // 列表不取 input_json / output_json 大字段（db-standards §4.1）
        wrapper.select(WorkflowInstance::getId, WorkflowInstance::getDefinitionId, WorkflowInstance::getStatus,
                WorkflowInstance::getErrorMsg, WorkflowInstance::getStartTime, WorkflowInstance::getEndTime,
                WorkflowInstance::getCreateBy, WorkflowInstance::getCreateTime);
        wrapper.eq(query.getDefinitionId() != null, WorkflowInstance::getDefinitionId, query.getDefinitionId());
        wrapper.eq(StringUtils.hasText(query.getStatus()), WorkflowInstance::getStatus, query.getStatus());
        wrapper.orderByDesc(WorkflowInstance::getCreateTime);

        Page<WorkflowInstance> result = page(new Page<>(page, pageSize), wrapper);
        List<WorkflowInstanceVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public WorkflowInstanceDetailVO getDetail(Long id) {
        WorkflowInstance instance = getById(id);
        if (instance == null) {
            throw new WorkflowException(WorkflowErrorCode.INSTANCE_NOT_FOUND, "运行实例不存在: id=" + id);
        }
        return toDetailVO(instance);
    }

    // ---------------- 执行引擎写入 ----------------

    @Override
    public long countRunning() {
        return count(new LambdaQueryWrapper<WorkflowInstance>()
                .eq(WorkflowInstance::getStatus, WorkflowInstanceStatusEnum.RUNNING.name()));
    }

    @Override
    public Long createRunning(Long definitionId, Map<String, Object> inputs) {
        WorkflowInstance instance = new WorkflowInstance();
        instance.setDefinitionId(definitionId);
        instance.setStatus(WorkflowInstanceStatusEnum.RUNNING.name());
        instance.setInputJson(inputs == null ? Map.of() : inputs);
        instance.setStartTime(LocalDateTime.now());
        save(instance);
        log.info("创建工作流运行实例: instanceId={}, definitionId={}", instance.getId(), definitionId);
        return instance.getId();
    }

    @Override
    public boolean markFinished(Long instanceId, WorkflowInstanceStatusEnum status, Object output, String errorMsg) {
        WorkflowInstance instance = new WorkflowInstance();
        // 不设 id：update(entity, wrapper) 的 SET 来自实体字段，WHERE 来自 wrapper
        instance.setStatus(status.name());
        instance.setOutputJson(output);
        instance.setErrorMsg(errorMsg);
        instance.setEndTime(LocalDateTime.now());

        // 用 update(entity, wrapper) 而非 UpdateWrapper.set()：jsonb 字段的类型处理器挂在实体字段
        // 元数据上，UpdateWrapper.set() 走不到 JacksonTypeHandler，会把 Map 当普通字符串塞给 jsonb 列。
        // 用实体做 SET 就同时拿到了类型处理器和 CAS 条件。
        LambdaUpdateWrapper<WorkflowInstance> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(WorkflowInstance::getId, instanceId)
                .eq(WorkflowInstance::getStatus, WorkflowInstanceStatusEnum.RUNNING.name());
        boolean applied = update(instance, wrapper);
        if (applied) {
            log.info("工作流运行实例结束: instanceId={}, status={}, errorMsg={}", instanceId, status.name(), errorMsg);
        } else {
            log.info("实例已是终态，本次写入被忽略: instanceId={}, 本次状态={}", instanceId, status.name());
        }
        return applied;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recoverOrphans() {
        List<WorkflowInstance> orphans = list(new LambdaQueryWrapper<WorkflowInstance>()
                .select(WorkflowInstance::getId)
                .eq(WorkflowInstance::getStatus, WorkflowInstanceStatusEnum.RUNNING.name()));
        if (orphans.isEmpty()) {
            return;
        }
        List<Long> instanceIds = orphans.stream().map(WorkflowInstance::getId).toList();

        // 这里 set 的都是普通列（varchar / text / timestamp），可以用 UpdateWrapper 批量更新
        LambdaUpdateWrapper<WorkflowInstance> wrapper = new LambdaUpdateWrapper<>();
        wrapper.in(WorkflowInstance::getId, instanceIds)
                .eq(WorkflowInstance::getStatus, WorkflowInstanceStatusEnum.RUNNING.name())
                .set(WorkflowInstance::getStatus, WorkflowInstanceStatusEnum.FAILED.name())
                .set(WorkflowInstance::getErrorMsg, ORPHAN_ERROR_MESSAGE)
                .set(WorkflowInstance::getEndTime, LocalDateTime.now());
        update(wrapper);

        int cancelled = workflowNodeExecService.cancelRunningByInstanceIds(instanceIds);
        log.warn("启动清理孤儿实例: {} 个实例置为 FAILED，{} 条节点执行记录置为 CANCELLED", instanceIds.size(), cancelled);
    }

    private WorkflowInstanceVO toVO(WorkflowInstance instance) {
        WorkflowInstanceVO vo = new WorkflowInstanceVO();
        vo.setId(instance.getId());
        vo.setDefinitionId(instance.getDefinitionId());
        vo.setStatus(instance.getStatus());
        vo.setErrorMsg(instance.getErrorMsg());
        vo.setStartTime(instance.getStartTime());
        vo.setEndTime(instance.getEndTime());
        vo.setCreateBy(instance.getCreateBy());
        vo.setCreateTime(instance.getCreateTime());
        return vo;
    }

    private WorkflowInstanceDetailVO toDetailVO(WorkflowInstance instance) {
        WorkflowInstanceDetailVO vo = new WorkflowInstanceDetailVO();
        vo.setId(instance.getId());
        vo.setDefinitionId(instance.getDefinitionId());
        vo.setStatus(instance.getStatus());
        vo.setInputJson(instance.getInputJson());
        vo.setOutputJson(instance.getOutputJson());
        vo.setErrorMsg(instance.getErrorMsg());
        vo.setStartTime(instance.getStartTime());
        vo.setEndTime(instance.getEndTime());
        vo.setCreateBy(instance.getCreateBy());
        vo.setCreateTime(instance.getCreateTime());
        vo.setUpdateTime(instance.getUpdateTime());
        return vo;
    }
}
