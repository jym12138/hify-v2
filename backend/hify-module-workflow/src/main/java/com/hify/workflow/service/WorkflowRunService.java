package com.hify.workflow.service;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

/**
 * 工作流运行业务：触发运行 + 订阅运行事件 + 主动取消。
 */
public interface WorkflowRunService {

    /** 用户主动取消时写入实例 errorMsg 的原因文案（{@code ExecutionRun} 收尾时也用它） */
    String CANCEL_REASON = "用户取消运行";

    /**
     * 触发一次运行：校验画布 → 建 RUNNING 实例 → 异步执行。
     *
     * <p><b>同步返回实例 id，不等待执行完成</b>：调用方拿 id 去订阅事件流看进度。
     * 画布有问题在<b>建实例之前</b>就抛错，不会留下一条永远 RUNNING 的脏实例。</p>
     *
     * <p>草稿（DRAFT）也可运行，不要求先发布——这是画布调试入口的口径；要求「只能跑已发布」的
     * 是对话入口，那道闸在 {@code hify-module-chat} 里（见 {@code WorkflowChatResolver}）。</p>
     *
     * @param definitionId 工作流定义 id
     * @param inputs       运行入参（自由 JSON，可为 null）
     * @return 运行实例 id
     */
    Long run(Long definitionId, Map<String, Object> inputs);

    /**
     * 触发一次运行，并把运行事件实时回调给进程内监听器（对话链路用）。
     *
     * <p>与 2 参版本唯一差别是多了 {@code listener}；监听器在<b>提交异步任务之前</b>就挂在运行上，
     * 所以不会有「跑起来了才注册、早期事件已丢」的窗口。事件与 SSE 广播同源同序。</p>
     *
     * <p><b>注意事务</b>：本方法不自带事务，{@code wf_instance} 的插入会加入调用方的事务。
     * 因此调用方<b>必须在自己写库的事务提交之后</b>再调它——否则引擎线程看不到未提交的实例行，
     * 收尾时的 CAS 会失败，终态事件与监听器回调都不会发生。</p>
     *
     * @param listener 运行事件监听器（可空 = 等同 2 参版本）
     */
    Long run(Long definitionId, Map<String, Object> inputs, WorkflowRunListener listener);

    /**
     * 订阅某次运行的事件流（SSE）。
     *
     * <p>订阅瞬间先推一条 {@code snapshot} 全量状态，之后推增量事件。若订阅时运行已结束，
     * 则推 {@code snapshot} + {@code instance_finished} 后立即关闭——「跑完才点进来」也能看到完整结果。</p>
     *
     * @param instanceId 运行实例 id
     */
    SseEmitter subscribe(Long instanceId);

    /**
     * 主动取消一次运行（用户点「停止运行」）。
     *
     * <p><b>语义</b>：只停止调度，<b>不打断在途节点</b>——一次阻塞中的 LLM HTTP 调用没法安全中断，
     * 硬中断会把 {@code wf_node_exec} 留在 RUNNING。在途节点会跑完并各自写真实终态，之后实例置
     * CANCELLED（若同时有节点失败，失败原因会附在 errorMsg 里保留现场）。</p>
     *
     * <p><b>幂等</b>：实例已是终态时直接返回成功——用户点两次、或点的时候刚好跑完，都不该看到报错。</p>
     *
     * @param instanceId 运行实例 id
     */
    void cancel(Long instanceId);
}
