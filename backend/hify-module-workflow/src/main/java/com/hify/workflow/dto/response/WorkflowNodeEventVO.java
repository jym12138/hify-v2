package com.hify.workflow.dto.response;

import com.hify.workflow.enums.WorkflowNodeExecStatusEnum;

import java.time.LocalDateTime;

/**
 * 节点事件（SSE {@code node_started} / {@code node_finished} 的载荷）：画布按它实时染色。
 *
 * @param instanceId 运行实例 id
 * @param nodeId     图内节点 id
 * @param nodeType   节点类型
 * @param status     节点状态：RUNNING / SUCCESS / FAILED / SKIPPED
 * @param output     节点输出；开始与失败时为 null
 * @param errorMsg   失败原因；成功时为 null
 * @param endTime    结束时间；开始事件为 null
 */
public record WorkflowNodeEventVO(
        Long instanceId,
        String nodeId,
        String nodeType,
        String status,
        Object output,
        String errorMsg,
        LocalDateTime endTime) {

    public static WorkflowNodeEventVO started(Long instanceId, String nodeId, String nodeType) {
        return new WorkflowNodeEventVO(instanceId, nodeId, nodeType,
                WorkflowNodeExecStatusEnum.RUNNING.name(), null, null, null);
    }

    public static WorkflowNodeEventVO finished(Long instanceId, String nodeId, String nodeType,
                                               WorkflowNodeExecStatusEnum status, Object output, String errorMsg) {
        return new WorkflowNodeEventVO(instanceId, nodeId, nodeType, status.name(), output, errorMsg,
                LocalDateTime.now());
    }
}
