package com.hify.workflow.controller;

import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.workflow.dto.request.WorkflowRunRequest;
import com.hify.workflow.service.WorkflowRunService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 工作流运行接口：触发运行 + 订阅运行事件 + 主动取消。
 *
 * <p>{@code POST /run} 同步返回实例 id，执行在后台线程池里跑；前端拿 id 去订阅
 * {@code GET /instances/{id}/events} 看实时进度。</p>
 *
 * <p>事件流是 <b>GET</b>（SSE 的 EventSource 只支持 GET），sa-token 走请求头，
 * 所以前端不能用原生 {@code EventSource}，得走 fetch 流式读取。</p>
 */
@RestController
@RequestMapping("/api/v1/workflow")
@RequiredArgsConstructor
public class WorkflowRunController {

    private final WorkflowRunService workflowRunService;

    /** 触发运行：返回运行实例 id，不等待执行完成 */
    @PostMapping("/definitions/{definitionId}/run")
    @Log("workflow.instance.run")
    public Result<Long> run(@PathVariable Long definitionId,
                            @RequestBody(required = false) WorkflowRunRequest request) {
        return Result.ok(workflowRunService.run(definitionId, request == null ? null : request.getInputs()));
    }

    /** 订阅运行事件流（SSE）：先推 snapshot 全量，再推增量事件 */
    @GetMapping(value = "/instances/{instanceId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable Long instanceId) {
        return workflowRunService.subscribe(instanceId);
    }

    /**
     * 主动取消运行。
     *
     * <p>同步返回：只表示「停止请求已受理」。在途节点会跑完，实例置 CANCELLED 与终态事件都在这之后，
     * 前端以 SSE 的 {@code instance_finished} 或重新查询为准。实例已是终态时也返回成功（幂等）。</p>
     */
    @PostMapping("/instances/{instanceId}/cancel")
    @Log("workflow.instance.cancel")
    public Result<Void> cancel(@PathVariable Long instanceId) {
        workflowRunService.cancel(instanceId);
        return Result.ok();
    }
}
