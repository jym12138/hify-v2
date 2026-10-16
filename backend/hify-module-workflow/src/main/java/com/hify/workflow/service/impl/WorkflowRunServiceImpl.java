package com.hify.workflow.service.impl;

import com.hify.workflow.dto.response.WorkflowDefinitionDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowNodeExecVO;
import com.hify.workflow.dto.response.WorkflowSnapshotVO;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowInstanceStatusEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.service.ExecutionRun;
import com.hify.workflow.service.NodeRetryPolicy;
import com.hify.workflow.service.WorkflowDefinitionService;
import com.hify.workflow.service.WorkflowExecutor;
import com.hify.workflow.service.WorkflowGraph;
import com.hify.workflow.service.WorkflowGraphParser;
import com.hify.workflow.service.WorkflowInstanceService;
import com.hify.workflow.service.WorkflowNodeExecService;
import com.hify.workflow.service.WorkflowRunListener;
import com.hify.workflow.service.WorkflowRunRegistry;
import com.hify.workflow.service.WorkflowRunService;
import com.hify.workflow.service.WorkflowSseRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 工作流运行编排。
 *
 * <p>线程模型：本类只做「校验 + 落库 + 提交」，真正的执行在 {@code asyncExecutor} 上由
 * {@link WorkflowExecutor} 驱动。所以 {@code POST /run} 立刻返回，不占 Tomcat 线程等整张图跑完。</p>
 */
@Slf4j
@Service
public class WorkflowRunServiceImpl implements WorkflowRunService {

    private final WorkflowDefinitionService definitionService;
    private final WorkflowInstanceService instanceService;
    private final WorkflowNodeExecService nodeExecService;
    private final WorkflowGraphParser graphParser;
    private final WorkflowExecutor workflowExecutor;
    private final WorkflowSseRegistry sseRegistry;
    private final WorkflowRunRegistry runRegistry;
    private final ThreadPoolTaskExecutor asyncExecutor;
    private final int maxConcurrentInstances;
    private final NodeRetryPolicy retryPolicy;

    public WorkflowRunServiceImpl(WorkflowDefinitionService definitionService,
                                  WorkflowInstanceService instanceService,
                                  WorkflowNodeExecService nodeExecService,
                                  WorkflowGraphParser graphParser,
                                  WorkflowExecutor workflowExecutor,
                                  WorkflowSseRegistry sseRegistry,
                                  WorkflowRunRegistry runRegistry,
                                  ThreadPoolTaskExecutor asyncExecutor,
                                  @Value("${hify.workflow.max-concurrent-instances:20}") int maxConcurrentInstances,
                                  @Value("${hify.workflow.retry.max-attempts:3}") int retryMaxAttempts,
                                  @Value("${hify.workflow.retry.backoff-ms:500}") long retryBackoffMs,
                                  @Value("${hify.workflow.retry.max-backoff-ms:4000}") long retryMaxBackoffMs) {
        this.definitionService = definitionService;
        this.instanceService = instanceService;
        this.nodeExecService = nodeExecService;
        this.graphParser = graphParser;
        this.workflowExecutor = workflowExecutor;
        this.sseRegistry = sseRegistry;
        this.runRegistry = runRegistry;
        this.asyncExecutor = asyncExecutor;
        this.maxConcurrentInstances = maxConcurrentInstances;
        this.retryPolicy = new NodeRetryPolicy(retryMaxAttempts, retryBackoffMs, retryMaxBackoffMs);
    }

    @Override
    public Long run(Long definitionId, Map<String, Object> inputs) {
        return run(definitionId, inputs, null);
    }

    @Override
    public Long run(Long definitionId, Map<String, Object> inputs, WorkflowRunListener listener) {
        // 1. 定义必须存在且画布非空（草稿也允许运行）；不存在由 getDetail 抛 DEFINITION_NOT_FOUND
        WorkflowDefinitionDetailVO definition = definitionService.getDetail(definitionId);
        if (definition.getGraphJson() == null) {
            throw new WorkflowException(WorkflowErrorCode.DEFINITION_NOT_RUNNABLE, "工作流画布为空");
        }

        // 2. 并发上限：既是资源保护，也避免 CallerRunsPolicy 把整张图内联到 Tomcat 线程上
        long running = instanceService.countRunning();
        if (running >= maxConcurrentInstances) {
            throw new WorkflowException(WorkflowErrorCode.RUN_CONCURRENCY_LIMIT,
                    "当前运行中的工作流实例已达上限 " + maxConcurrentInstances + "，请稍后重试");
        }

        // 3. 解析校验必须在建实例之前：画布有问题就报错，不留一条永远 RUNNING 的脏实例
        WorkflowGraph graph = graphParser.parse(definition.getGraphJson());

        Map<String, Object> runInputs = inputs == null ? Map.of() : inputs;
        Long instanceId = instanceService.createRunning(definitionId, runInputs);
        Long appId = definition.getAppId();
        log.info("触发工作流运行: definitionId={}, instanceId={}, appId={}, 运行中={}",
                definitionId, instanceId, appId, running + 1);

        // 4. 建 run 与注册都必须赶在提交异步任务之前：异步任务随时可能开跑，而取消请求走的是另一条
        //    Tomcat 线程。若注册放在任务体内，则「run() 已返回、任务还没开跑」这个窗口里到达的取消
        //    会找不到 run，接口只能兜底把实例置 CANCELLED，而任务随后照跑不误。
        ExecutionRun run = workflowExecutor.createRun(instanceId, appId, graph, runInputs, retryPolicy, listener);
        runRegistry.register(instanceId, run);
        try {
            asyncExecutor.execute(() -> workflowExecutor.execute(run));
        } catch (RuntimeException e) {
            // 池已关停（应用正在关闭）：不能让实例烂在 RUNNING，也不能把 run 留在注册表里
            log.error("提交工作流运行任务失败: instanceId={}", instanceId, e);
            runRegistry.unregister(instanceId, run);
            instanceService.markFinished(instanceId, WorkflowInstanceStatusEnum.FAILED, null,
                    "运行任务提交失败：" + e.getClass().getSimpleName());
            throw new WorkflowException(WorkflowErrorCode.RUN_SUBMIT_FAILED);
        }
        return instanceId;
    }

    @Override
    public void cancel(Long instanceId) {
        // 实例不存在由 getDetail 抛 INSTANCE_NOT_FOUND
        WorkflowInstanceDetailVO detail = instanceService.getDetail(instanceId);
        if (!WorkflowInstanceStatusEnum.RUNNING.name().equals(detail.getStatus())) {
            // 幂等：已经是终态（可能刚跑完，也可能用户点了两次）直接返回，不该报错
            log.info("实例已不是运行中，取消请求忽略: instanceId={}, status={}", instanceId, detail.getStatus());
            return;
        }
        if (runRegistry.requestCancel(instanceId)) {
            // 在途节点跑完后由协调器收尾：置 CANCELLED 并广播 instance_finished
            return;
        }
        // 进程里没有在跑的 run。单机单应用下理论上不该发生（重启遗留的孤儿在启动时已置 FAILED），
        // 兜底直接置终态，免得出现「永远取消不掉」的实例。
        log.warn("取消时未找到在跑的运行，直接置终态: instanceId={}", instanceId);
        if (instanceService.markFinished(instanceId, WorkflowInstanceStatusEnum.CANCELLED, null, CANCEL_REASON)) {
            sseRegistry.finish(instanceId, new WorkflowInstanceEventVO(instanceId,
                    WorkflowInstanceStatusEnum.CANCELLED.name(), null, CANCEL_REASON, LocalDateTime.now()));
        }
    }

    @Override
    public SseEmitter subscribe(Long instanceId) {
        // 实例不存在由 getDetail 抛 INSTANCE_NOT_FOUND
        WorkflowInstanceDetailVO detail = instanceService.getDetail(instanceId);
        return sseRegistry.subscribe(instanceId, buildSnapshot(detail));
    }

    /** 组装订阅那一刻的全量状态：实例 + 已有执行记录的节点 */
    private WorkflowSnapshotVO buildSnapshot(WorkflowInstanceDetailVO detail) {
        List<WorkflowSnapshotVO.NodeState> nodes = new ArrayList<>();
        for (WorkflowNodeExecVO exec : nodeExecService.listByInstance(detail.getId())) {
            nodes.add(new WorkflowSnapshotVO.NodeState(exec.getNodeId(), exec.getNodeType(), exec.getStatus(),
                    exec.getErrorMsg(), exec.getStartTime(), exec.getEndTime()));
        }
        return new WorkflowSnapshotVO(detail.getId(), detail.getDefinitionId(), detail.getStatus(),
                detail.getInputJson(), detail.getOutputJson(), detail.getErrorMsg(),
                detail.getStartTime(), detail.getEndTime(), nodes);
    }
}
