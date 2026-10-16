package com.hify.workflow.dto.response;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 运行快照（SSE {@code snapshot} 的载荷）：订阅那一刻的完整状态。
 *
 * <p>前端订阅后先拿它把画布与日志区渲染成当前状态，之后再用增量事件覆盖。这样「跑完才点进来」
 * 与「中途重连」都能立刻看到正确画面，不依赖是否收到了历史事件。</p>
 *
 * @param instanceId   运行实例 id
 * @param definitionId 归属工作流定义 id
 * @param status       实例状态：RUNNING / SUCCESS / FAILED / CANCELLED
 * @param input        运行入参
 * @param output       运行输出；未结束或失败时为 null
 * @param errorMsg     失败原因；成功时为 null
 * @param startTime    开始时间
 * @param endTime      结束时间；未结束为 null
 * @param nodes        各节点当前状态（只含已有执行记录的节点）
 */
public record WorkflowSnapshotVO(
        Long instanceId,
        Long definitionId,
        String status,
        Object input,
        Object output,
        String errorMsg,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<NodeState> nodes) {

    /**
     * 单个节点的状态快照。
     *
     * @param nodeId    图内节点 id
     * @param nodeType  节点类型
     * @param status    节点状态：RUNNING / SUCCESS / FAILED / SKIPPED / CANCELLED
     * @param errorMsg  失败原因；成功时为 null
     * @param startTime 开始时间
     * @param endTime   结束时间；未结束为 null
     */
    public record NodeState(
            String nodeId,
            String nodeType,
            String status,
            String errorMsg,
            LocalDateTime startTime,
            LocalDateTime endTime) {
    }
}
