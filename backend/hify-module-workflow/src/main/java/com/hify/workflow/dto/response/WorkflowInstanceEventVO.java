package com.hify.workflow.dto.response;

import java.time.LocalDateTime;

/**
 * 实例终态事件（SSE {@code instance_finished} 的载荷）。
 *
 * @param instanceId 运行实例 id
 * @param status     终态：SUCCESS / FAILED
 * @param output     运行输出（结束节点输出）；失败时为 null
 * @param errorMsg   失败原因；成功时为 null
 * @param endTime    结束时间
 */
public record WorkflowInstanceEventVO(
        Long instanceId,
        String status,
        Object output,
        String errorMsg,
        LocalDateTime endTime) {
}
