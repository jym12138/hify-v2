package com.hify.workflow.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 工作流执行入口（无状态单例）：装配依赖并驱动一次 {@link ExecutionRun}。
 *
 * <p>本类由 {@code WorkflowRunService} 提交到 {@code asyncExecutor} 上调用；{@link ExecutionRun}
 * 内部还会往<b>同一个池</b>提交节点任务——这是刻意的（决策：线程池复用），池满时 CallerRunsPolicy
 * 内联执行，不会死锁（推理见 {@link ExecutionRun} 类注释）。</p>
 *
 * <p><b>建与跑分成两步</b>（{@link #createRun} / {@link #execute}）：调用方要在提交异步任务<b>之前</b>
 * 把 run 注册进 {@link WorkflowRunRegistry}，否则「run() 已返回、异步任务还没开跑」这个窗口里到达的
 * 取消请求会找不到 run（详见 {@code WorkflowRunServiceImpl#run}）。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowExecutor {

    private final WorkflowNodeRegistry nodeRegistry;
    private final VariableResolver variableResolver;
    private final WorkflowNodeExecService nodeExecService;
    private final WorkflowInstanceService instanceService;
    private final WorkflowSseRegistry sseRegistry;
    private final WorkflowRunRegistry runRegistry;

    /** 通用异步池（{@code @Primary}，即 asyncExecutor），不新建池 */
    private final ThreadPoolTaskExecutor asyncExecutor;

    /**
     * 装配一次运行（不执行）。调用方负责注册进 {@link WorkflowRunRegistry} 再丢进 {@code asyncExecutor}。
     *
     * @param graph    已校验、无环的运行时图（解析失败的在建实例前就已经报错，不会走到这里）
     * @param listener 进程内监听器（可空）；必须在提交异步任务<b>之前</b>就位，否则早期的节点事件会丢
     */
    public ExecutionRun createRun(Long instanceId, Long appId, WorkflowGraph graph, Map<String, Object> inputs,
                                  NodeRetryPolicy retryPolicy, WorkflowRunListener listener) {
        log.info("开始执行工作流: instanceId={}, appId={}, 节点数={}, 入参键={}",
                instanceId, appId, graph.nodes().size(), inputs == null ? 0 : inputs.keySet());
        return new ExecutionRun(instanceId, appId, graph, inputs, nodeRegistry, variableResolver,
                nodeExecService, instanceService, sseRegistry, listener, asyncExecutor, retryPolicy);
    }

    /** 跑一次运行；无论正常结束还是抛异常都要注销，否则注册表会泄漏已结束的 run */
    public void execute(ExecutionRun run) {
        try {
            run.run();
        } finally {
            runRegistry.unregister(run.instanceId(), run);
        }
    }
}
