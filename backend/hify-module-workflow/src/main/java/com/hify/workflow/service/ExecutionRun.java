package com.hify.workflow.service;

import com.hify.framework.sse.SseEvent;
import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowNodeEventVO;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowInstanceStatusEnum;
import com.hify.workflow.enums.WorkflowNodeExecStatusEnum;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.exception.WorkflowNodeRetryableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 一次运行的调度器（引擎核心）。
 *
 * <h3>协调器模型</h3>
 * 一次运行 = 1 个协调器循环 + N 个节点任务，两者都跑在 {@code asyncExecutor} 上：
 * <ul>
 *   <li><b>协调器</b>：从完成队列取事件、裁决边、提交下一个节点。只做 poll / execute，从不阻塞等待某个节点。</li>
 *   <li><b>节点任务</b>：执行节点、写自己的 outputs、把完成事件 offer 进队列，<b>从不提交别的节点</b>。</li>
 * </ul>
 * <p><b>不会栈溢出</b>：提交动作全在协调器的 while 循环里，是迭代不是嵌套；节点任务只入队。</p>
 * <p><b>不会死锁</b>：节点任务不等待任何其他节点（只 put + offer）；池满时 CallerRunsPolicy 是
 * <b>内联执行</b>而不是阻塞排队，因此不存在「持线程等另一个任务释放线程」的环。全程没有
 * {@code future.get()}。</p>
 *
 * <h3>边裁决计数（为什么不用静态入度）</h3>
 * 分支汇合节点的静态入度是 2，但两条腿只会跑一条，按「入度减到 0 才执行」永远等不到归零 → 死锁。
 * 改为：<b>每条入边在其源节点终结时恰好被裁决一次</b>（ACTIVATE 或 SKIP），节点的入边全部裁决完
 * 再拍板——只要有一条 ACTIVATE 就执行，全 SKIP 就跳过。没走的分支也必须发出 SKIP 信号，
 * 这正是汇合节点能归零的原因。
 *
 * <h3>失败与取消语义</h3>
 * 任一节点失败即 {@code aborted}；用户点「停止运行」即 {@code cancelRequested}。两者行为一致：
 * <ul>
 *   <li><b>不打断在途节点</b>——一次阻塞中的 LLM HTTP 调用没法安全中断，硬中断会把 {@code wf_node_exec}
 *       留在 RUNNING。让它们跑完并各自写真实终态。</li>
 *   <li><b>不再提交新节点</b>——见 {@link #decideEdge}。没有这条，在途节点一成功就会顺着出边把下游
 *       重新拉起来，中止/取消形同虚设，还会继续烧 token。</li>
 * </ul>
 * 两者差别只在实例终态：中止 → {@code FAILED}（带首个失败原因），取消 → {@code CANCELLED}。
 * 记录行是在节点真正开始时才插入的，所以「没跑到的节点」本来就没有行。
 */
@Slf4j
public class ExecutionRun {

    /** 完成队列轮询超时：没有事件时周期性醒来核对 inFlight，避免漏判「全部跑完」 */
    private static final long POLL_TIMEOUT_MILLIS = 200L;

    /** 节点失败原因落库/上报的长度上限 */
    private static final int ERROR_MESSAGE_LIMIT = 500;

    private static final String NO_END_NODE_MESSAGE = "工作流未到达结束节点";

    private final Long instanceId;
    private final Long appId;
    private final Map<String, Object> inputs;
    private final WorkflowGraph graph;
    private final ExecutionState state;
    private final NodeRetryPolicy retryPolicy;

    private final WorkflowNodeRegistry nodeRegistry;
    private final VariableResolver variableResolver;
    private final WorkflowNodeExecService nodeExecService;
    private final WorkflowInstanceService instanceService;
    private final WorkflowSseRegistry sseRegistry;
    private final ThreadPoolTaskExecutor executor;

    /** 进程内监听器（可空）：与 SSE 广播同源同序，供对话链路等调用方实时跟随运行进度 */
    private final WorkflowRunListener listener;

    /** 节点完成事件队列（节点线程 offer，协调器 poll） */
    private final BlockingQueue<NodeCompletion> completions = new LinkedBlockingQueue<>();

    /** 已裁决的边 id，保证每条边只裁决一次（重复裁决会把入边计数减穿，让节点永远等不到归零） */
    private final Set<String> decidedEdges = ConcurrentHashMap.newKeySet();

    /**
     * 用户是否请求了取消。Tomcat 线程写、协调器/节点线程读，故 volatile。
     *
     * <p>刻意做成「只置位、不回退」的一次性信号：取消是不可撤销的。</p>
     */
    private volatile boolean cancelRequested;

    public ExecutionRun(Long instanceId, Long appId, WorkflowGraph graph, Map<String, Object> inputs,
                        WorkflowNodeRegistry nodeRegistry, VariableResolver variableResolver,
                        WorkflowNodeExecService nodeExecService, WorkflowInstanceService instanceService,
                        WorkflowSseRegistry sseRegistry, WorkflowRunListener listener,
                        ThreadPoolTaskExecutor executor, NodeRetryPolicy retryPolicy) {
        this.instanceId = instanceId;
        this.appId = appId;
        this.graph = graph;
        this.inputs = inputs == null ? Map.of() : inputs;
        this.state = new ExecutionState(graph);
        this.nodeRegistry = nodeRegistry;
        this.variableResolver = variableResolver;
        this.nodeExecService = nodeExecService;
        this.instanceService = instanceService;
        this.sseRegistry = sseRegistry;
        this.listener = listener;
        this.executor = executor;
        this.retryPolicy = retryPolicy == null ? NodeRetryPolicy.DEFAULT : retryPolicy;
    }

    /** 请求取消（由 {@link WorkflowRunRegistry} 从 HTTP 线程调用）。只置位，实际收尾在协调器里做。 */
    public void requestCancel() {
        cancelRequested = true;
    }

    /** 本次运行对应的实例 id（{@link WorkflowExecutor} 注销注册表时用） */
    Long instanceId() {
        return instanceId;
    }

    // ---------------- 协调器循环 ----------------

    public void run() {
        String startNodeId = graph.startNodeId();
        state.markActivated(startNodeId);
        // 开始节点的输出就是运行入参：下游既能写 {{inputs.xxx}}，也能写 {{outputs['start_1'].xxx}}
        state.putOutput(startNodeId, inputs);
        submitNode(startNodeId);

        try {
            while (true) {
                NodeCompletion completion;
                try {
                    completion = completions.poll(POLL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    // 应用关停：不等待在途节点，遗留的 RUNNING 记录由下次启动的孤儿清理收尾
                    Thread.currentThread().interrupt();
                    state.abort("执行线程被中断");
                    break;
                }
                if (completion == null) {
                    if (state.inFlight() == 0) {
                        break;      // 队列已空且无在途节点 → 本次运行结束
                    }
                    continue;
                }
                handleCompletion(completion);
                // 取消与中止同口径：在途节点跑完（inFlight 归零）就收尾，不再等新节点
                if ((state.isAborted() || cancelRequested) && state.inFlight() == 0) {
                    break;
                }
            }
        } catch (Exception e) {
            // 协调器自身出错（如分支节点输出缺 caseIndex）：不能把实例烂在 RUNNING——画布上表现为
            // 「转圈转到天荒地老」，对话链路上则是一个永不结束的 HTTP 响应。按失败收尾，让订阅者与
            // 监听器都收到终态。Error 不吞：finally 仍会把实例收尾，随后异常继续往上抛。
            log.error("工作流协调器异常，按失败收尾: instanceId={}", instanceId, e);
            state.abort("调度异常：" + describeError(e));
        } finally {
            // 终态收尾必须在 finally 里：对话链路靠 onInstanceFinished 收尾，
            // 漏掉一次就意味着一个无超时的 SseEmitter 永远挂着
            finalizeInstance();
        }
    }

    private void handleCompletion(NodeCompletion completion) {
        state.leaveInFlight();
        String nodeId = completion.nodeId();
        if (completion.cancelled()) {
            // 入队后、开跑前就被取消：这个节点压根没执行（没有 exec 行），既不算成功也不算失败。
            // 记 CANCELLED 而不是 SKIPPED——它本来是该跑的（有激活入边），是人喊停才没跑。
            propagateNotRun(new NotRun(nodeId, NodeRuntimeStatus.CANCELLED));
            return;
        }
        if (completion.success()) {
            state.markSuccess(nodeId);
            activateOutEdges(nodeId, completion.output());
            return;
        }
        state.markFailed(nodeId);
        // 只记第一个失败原因：后续失败是同一个中止的余波，不该覆盖现场
        state.abort("节点 " + nodeId + " 执行失败：" + completion.errorMessage());
        skipOutEdges(nodeId);
    }

    // ---------------- 节点提交与执行 ----------------

    /** 提交节点任务；只在协调器线程调用 */
    private void submitNode(String nodeId) {
        NodeDef node = graph.node(nodeId);
        state.markRunning(nodeId);
        // 先计数再提交：CallerRunsPolicy 下任务可能在 execute() 内联跑完并立刻上报完成
        state.enterInFlight();
        try {
            // 取消检查刻意放在任务体内，而不是提交前：CallerRunsPolicy 会在池满时把任务
            // <b>内联</b>到协调器线程上执行，提交前的检查挡不住「检查完才被取消」——一次 120s 的
            // LLM 调用会在取消之后才开始，而且整个期间协调器被占住，连 200ms 的轮询都做不了。
            executor.execute(() -> {
                if (cancelRequested) {
                    completions.offer(NodeCompletion.cancelled(node.id()));
                    return;
                }
                runNode(node);
            });
        } catch (RuntimeException e) {
            // 池已关停（拒绝执行）：必须自己上报一个完成事件把在途计数还回去，
            // 否则 inFlight 永远不为 0，协调器永不收尾，实例永远停在 RUNNING。
            log.error("提交节点任务被拒绝: instanceId={}, nodeId={}", instanceId, nodeId, e);
            completions.offer(NodeCompletion.failure(nodeId, "节点任务提交失败：" + describeError(e)));
        }
    }

    /**
     * 节点任务（池线程）：执行节点并把完成事件入队。
     *
     * <p>{@code finally} 里无条件入队是关键——哪怕上面逃逸的是 {@link Error}，协调器也必须收到这个节点的
     * 终结信号，否则 {@code inFlight} 永不归零，整个运行会挂死。</p>
     */
    private void runNode(NodeDef node) {
        Long execId = null;
        Map<String, Object> resolvedConfig = null;
        Map<String, Object> output = null;
        String errorMessage = null;
        try {
            execId = nodeExecService.startExec(instanceId, node.id(), node.type());
            broadcastNodeStarted(node);

            resolvedConfig = resolveConfig(node);
            output = executeHandlerWithRetry(node, resolvedConfig);
            state.putOutput(node.id(), output);
        } catch (Exception e) {
            errorMessage = describeError(e);
            log.warn("工作流节点执行失败: instanceId={}, nodeId={}, type={}", instanceId, node.id(), node.type(), e);
        } finally {
            finishNode(node, execId, resolvedConfig, output, errorMessage);
            completions.offer(errorMessage == null
                    ? NodeCompletion.success(node.id(), output)
                    : NodeCompletion.failure(node.id(), errorMessage));
        }
    }

    /** 变量解析 + 交给处理器执行；返回的输出统一非 null（null 视为空输出） */
    private Map<String, Object> executeHandler(NodeDef node, Map<String, Object> resolvedConfig) {
        Map<String, Object> output = nodeRegistry.get(node.type()).execute(buildContext(node, resolvedConfig));
        return output == null ? Map.of() : output;
    }

    /**
     * 带重试地执行节点。
     *
     * <p><b>只重试 {@link WorkflowNodeRetryableException}</b>——见该类注释：{@code WorkflowException}
     * 同时覆盖确定性错误（未选择模型、SpEL 求值失败）和瞬时传输错误，按类型分不开，所以不能反过来
     * 做「默认重试 + 黑名单」。确定性错误一次就抛出去，不做无谓等待。</p>
     *
     * <p><b>退避用 sleep，会占住池线程</b>：池是 core 4 / max 8 / queue 200 / CallerRunsPolicy，
     * 最坏情况下节点会被内联到协调器线程上跑，退避期间连 200ms 的轮询都做不了。所以退避有上限
     * （默认封顶 4s）、次数保持小（默认 3 次），把最坏占用压在秒级。</p>
     *
     * <p><b>落库只有一行</b>：重试是同一个节点执行的一部分，不新增 {@code wf_node_exec} 行。
     * 重试次数只体现在最终失败原因的「（已重试 N 次）」后缀上。</p>
     */
    private Map<String, Object> executeHandlerWithRetry(NodeDef node, Map<String, Object> resolvedConfig) {
        NodeRetryPolicy policy = NodeRetryPolicy.fromNodeConfig(node.config().get(NodeRetryPolicy.CONFIG_KEY));
        for (int attempt = 1; ; attempt++) {
            try {
                Map<String, Object> output = executeHandler(node, resolvedConfig);
                if (attempt > 1) {
                    log.warn("工作流节点重试后成功: instanceId={}, nodeId={}, 尝试次数={}", instanceId, node.id(), attempt);
                }
                return output;
            } catch (WorkflowNodeRetryableException e) {
                if (attempt >= policy.maxAttempts()) {
                    if (attempt == 1) {
                        throw e;
                    }
                    throw new WorkflowNodeRetryableException(e.getErrorCode(),
                            e.getMessage() + "（已重试 " + (attempt - 1) + " 次）", e);
                }
                long delay = policy.backoffForAttempt(attempt);
                log.warn("工作流节点执行失败，准备第 {} 次重试: instanceId={}, nodeId={}, {}ms 后重试, 原因={}",
                        attempt + 1, instanceId, node.id(), delay, e.getMessage());
                backoff(delay);
            }
        }
    }

    /** 退避等待；被中断则把中断标志还回去再抛出，不吞掉中断 */
    private void backoff(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "节点重试等待被中断");
        }
    }

    /** 回写节点终态记录并广播结束事件；本方法自身不抛异常（否则会吞掉完成事件） */
    private void finishNode(NodeDef node, Long execId, Map<String, Object> resolvedConfig,
                            Map<String, Object> output, String errorMessage) {
        WorkflowNodeExecStatusEnum status = errorMessage == null
                ? WorkflowNodeExecStatusEnum.SUCCESS
                : WorkflowNodeExecStatusEnum.FAILED;
        if (execId != null) {
            try {
                nodeExecService.finishExec(execId, status, resolvedConfig, output, errorMessage);
            } catch (Exception e) {
                log.error("节点执行记录回写失败: instanceId={}, nodeId={}, execId={}", instanceId, node.id(), execId, e);
            }
        }
        WorkflowNodeEventVO event = WorkflowNodeEventVO.finished(instanceId, node.id(), node.type(),
                status, output, errorMessage);
        try {
            sseRegistry.broadcast(instanceId, SseEvent.of(WorkflowSseRegistry.EVENT_NODE_FINISHED, event));
        } catch (Exception e) {
            log.warn("节点结束事件广播失败: instanceId={}, nodeId={}", instanceId, node.id(), e);
        }
        notifyQuietly(() -> listener.onNodeFinished(event));
    }

    private Map<String, Object> resolveConfig(NodeDef node) {
        Object resolved = variableResolver.resolveValue(node.config(), inputs, state.outputs());
        // 拷一份：解析结果可能是不可变 Map（空配置），后面还要按 raw 键回填
        Map<String, Object> config = new LinkedHashMap<>();
        if (resolved instanceof Map<?, ?> map) {
            config.putAll(castMap(map));
        }
        // 声明为 raw 的键原样透传（见 WorkflowNodeHandler#rawConfigKeys）
        for (String key : nodeRegistry.get(node.type()).rawConfigKeys()) {
            if (node.config().containsKey(key)) {
                config.put(key, node.config().get(key));
            }
        }
        return config;
    }

    private NodeExecutionContext buildContext(NodeDef node, Map<String, Object> resolvedConfig) {
        // 逐路视图与合并视图在同一趟里产出，避免两处各自遍历 inEdges 后顺序/过滤条件走偏
        Map<String, Map<String, Object>> upstreamByNode = new LinkedHashMap<>();
        Map<String, Object> upstreamOutputs = new LinkedHashMap<>();
        for (EdgeDef edge : graph.inEdges(node.id())) {
            if (state.output(edge.source()) instanceof Map<?, ?> map) {
                Map<String, Object> upstream = castMap(map);
                upstreamByNode.put(edge.source(), upstream);
                upstreamOutputs.putAll(upstream);
            }
        }
        return new NodeExecutionContext(instanceId, appId, node.id(), node.type(), resolvedConfig,
                inputs, new LinkedHashMap<>(state.outputs()), upstreamOutputs, upstreamByNode);
    }

    // ---------------- 边裁决 ----------------

    /** 节点成功：出边全部激活；分支节点只激活选中下标对应的那条 */
    private void activateOutEdges(String nodeId, Map<String, Object> output) {
        Integer activatedCase = branchCaseIndex(nodeId, output);
        for (EdgeDef edge : graph.outEdges(nodeId)) {
            boolean activated = activatedCase == null || activatedCase.equals(edge.branchCaseIndex());
            settleDecidedEdge(decideEdge(edge, activated));
        }
    }

    /** 节点失败：出边全部跳过（下游随之整体跳过） */
    private void skipOutEdges(String nodeId) {
        for (EdgeDef edge : graph.outEdges(nodeId)) {
            settleDecidedEdge(decideEdge(edge, false));
        }
    }

    /**
     * 裁决一条边（ACTIVATE / SKIP）。
     *
     * @return 若该裁决让目标节点的入边全部裁决完、但目标节点不该跑，返回它的归宿（需要标记为
     *         跳过或取消）；目标该跑、还没裁决完、或这条边已经裁决过，返回 null
     */
    private NotRun decideEdge(EdgeDef edge, boolean activated) {
        if (!decidedEdges.add(edge.id())) {
            return null;
        }
        String target = edge.target();
        if (activated) {
            state.markActivated(target);
        }
        if (state.decrementUndecidedIn(target) > 0) {
            return null;
        }
        if (state.isActivated(target)) {
            // 已中止或已取消：不再启动新节点。没有这道闸，在途的兄弟节点一成功就会顺着出边
            // 把下游重新拉起来——一次注定失败的运行会继续发起 LLM 调用、继续烧 token，
            // 「停止运行」也会形同虚设（点完停止，在途节点一成功又拉起一批）。
            //
            // 这里依赖一条不变量：能走到这儿的 target 一定「还没提交过」。节点只在它最后一条入边
            // 被裁决的那一刻才可能 submitNode，而每条边只裁决一次（decidedEdges 按 edge.id() 去重），
            // 此后不会再有针对该节点的裁决——所以不会把在途节点误标成 CANCELLED。
            if (cancelRequested || state.isAborted()) {
                // 取消优先于失败，与 finalizeInstance 的口径一致
                return new NotRun(target, cancelRequested ? NodeRuntimeStatus.CANCELLED : NodeRuntimeStatus.SKIPPED);
            }
            submitNode(target);
            return null;
        }
        // 入边全部 SKIP：本来就不该跑（条件分支未选中的路径），与「被喊停」区分开
        return new NotRun(target, NodeRuntimeStatus.SKIPPED);
    }

    /** 决定一个刚归零的节点是提交、跳过还是取消（统一收口，避免多处写重复逻辑） */
    private void settleDecidedEdge(NotRun notRun) {
        if (notRun != null) {
            propagateNotRun(notRun);
        }
    }

    /**
     * 迭代式向下游传播「没跑」；不用递归，长图会爆栈。
     *
     * <p><b>状态不继承上游</b>：起始节点可能是 CANCELLED（有激活入边，被喊停），但它的下游若没有
     * 别的激活入边，仍然该记 SKIPPED（本来就不该跑）。所以每个节点的归宿由 {@link #decideEdge}
     * 自己算，而不是把起始状态一路传下去。</p>
     */
    private void propagateNotRun(NotRun start) {
        Deque<NotRun> pending = new ArrayDeque<>();
        pending.push(start);
        while (!pending.isEmpty()) {
            NotRun current = pending.pop();
            String nodeId = current.nodeId();
            if (state.isTerminal(nodeId)) {
                continue;
            }
            if (state.status(nodeId) == NodeRuntimeStatus.RUNNING) {
                // 不该发生：一个节点只在最后一条入边被裁决时才提交，此后不会再有针对它的裁决，
                // 所以传播走不到在途节点。真到了这里说明不变量被破坏——宁可漏标也不能覆盖在途节点。
                log.error("跳过/取消传播撞上在途节点，已放弃标记: instanceId={}, nodeId={}", instanceId, nodeId);
                continue;
            }
            markNotRun(nodeId, current.status());
            persistNotRun(nodeId, current.status());
            broadcastNodeNotRun(graph.node(nodeId), current.status());
            for (EdgeDef edge : graph.outEdges(nodeId)) {
                NotRun next = decideEdge(edge, false);
                if (next != null) {
                    pending.push(next);
                }
            }
        }
    }

    /** 一个刚归零但不会执行的节点的归宿 */
    private record NotRun(String nodeId, NodeRuntimeStatus status) {
    }

    /** 分支节点选中了第几个分支；非分支节点返回 null */
    private Integer branchCaseIndex(String nodeId, Map<String, Object> output) {
        if (!WorkflowNodeTypeEnum.BRANCH.type().equals(graph.node(nodeId).type())) {
            return null;
        }
        Object value = output == null ? null : output.get(WorkflowNodeHandler.BRANCH_CASE_INDEX);
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                "分支节点 " + nodeId + " 的输出缺少 " + WorkflowNodeHandler.BRANCH_CASE_INDEX + "，无法确定走哪条分支");
    }

    // ---------------- 终态 ----------------

    private void finalizeInstance() {
        // 取消优先于失败：用户点了停止，就该看到「已取消」，而不是「失败：节点 llm_1 超时」。
        // 代价是并发的失败原因会被盖掉，所以把它附在后面保留现场。
        if (cancelRequested) {
            finishInstance(WorkflowInstanceStatusEnum.CANCELLED, null, cancelReason());
            return;
        }
        if (state.isAborted()) {
            finishInstance(WorkflowInstanceStatusEnum.FAILED, null, state.abortReason());
            return;
        }
        // 以「结束节点是否跑到 SUCCESS」判定成败，而不是看输出是否为空：
        // start→end 这种直连图、入参为空对象时输出就是空的，但工作流确实跑完了
        List<String> reachedEnds = graph.endNodeIds().stream()
                .filter(endNodeId -> state.status(endNodeId) == NodeRuntimeStatus.SUCCESS)
                .toList();
        if (reachedEnds.isEmpty()) {
            finishInstance(WorkflowInstanceStatusEnum.FAILED, null, NO_END_NODE_MESSAGE);
            return;
        }
        finishInstance(WorkflowInstanceStatusEnum.SUCCESS, collectEndOutput(reachedEnds), null);
    }

    /** 结束节点输出：一个就直接用（保类型），多个则合并 */
    private Map<String, Object> collectEndOutput(List<String> endNodeIds) {
        List<Map<String, Object>> produced = new ArrayList<>();
        for (String endNodeId : endNodeIds) {
            if (state.output(endNodeId) instanceof Map<?, ?> map) {
                produced.add(castMap(map));
            }
        }
        if (produced.isEmpty()) {
            return Map.of();
        }
        if (produced.size() == 1) {
            return produced.get(0);
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        produced.forEach(merged::putAll);
        return merged;
    }

    /** 取消原因；若同时有节点失败，把失败原因附上，避免「取消」把现场盖得一干二净 */
    private String cancelReason() {
        return state.isAborted()
                ? WorkflowRunService.CANCEL_REASON + "（同时有节点失败：" + state.abortReason() + "）"
                : WorkflowRunService.CANCEL_REASON;
    }

    private void finishInstance(WorkflowInstanceStatusEnum status, Object output, String errorMsg) {
        boolean applied = true;
        try {
            applied = instanceService.markFinished(instanceId, status, output, errorMsg);
        } catch (Exception e) {
            // 落库失败也要继续广播：否则订阅者一直挂着等，前端永远停在「运行中」
            log.error("写入工作流运行终态失败: instanceId={}", instanceId, e);
        }
        if (!applied) {
            // 终态已被别的路径写走（取消兜底抢先）：那份才是权威的，事件也已由它广播过。
            // 这里再广播一次会把前端看到的状态改回去（CANCELLED 变 FAILED），不如什么都不做。
            log.warn("实例终态已被其他路径写入，跳过本次广播: instanceId={}, 本次状态={}", instanceId, status.name());
            return;
        }
        WorkflowInstanceEventVO terminal = new WorkflowInstanceEventVO(instanceId, status.name(), output,
                errorMsg, LocalDateTime.now());
        sseRegistry.finish(instanceId, terminal);
        log.info("工作流运行结束: instanceId={}, status={}, errorMsg={}", instanceId, status.name(), errorMsg);
        // 监听器放在广播之后：监听器常要拿实例最终状态去查库（此时终态已提交），顺序反了会读到 RUNNING
        notifyQuietly(() -> listener.onInstanceFinished(terminal));
    }

    // ---------------- 事件广播与落库 ----------------

    private void broadcastNodeStarted(NodeDef node) {
        WorkflowNodeEventVO event = WorkflowNodeEventVO.started(instanceId, node.id(), node.type());
        sseRegistry.broadcast(instanceId, SseEvent.of(WorkflowSseRegistry.EVENT_NODE_STARTED, event));
        notifyQuietly(() -> listener.onNodeStarted(event));
    }

    private void broadcastNodeNotRun(NodeDef node, NodeRuntimeStatus status) {
        WorkflowNodeEventVO event = WorkflowNodeEventVO.finished(instanceId, node.id(), node.type(),
                toExecStatus(status), null, null);
        sseRegistry.broadcast(instanceId, SseEvent.of(WorkflowSseRegistry.EVENT_NODE_FINISHED, event));
        notifyQuietly(() -> listener.onNodeFinished(event));
    }

    /**
     * 回调监听器并吞掉它的异常：监听器是「旁路观察者」，它出错不能反过来把一次成功的运行判死
     * （SSE 广播那边同理，只是各自兜各自的）。出错会打 WARN 带堆栈，不是静默吞。
     */
    private void notifyQuietly(Runnable callback) {
        if (listener == null) {
            return;
        }
        try {
            callback.run();
        } catch (Exception e) {
            log.warn("运行事件监听器回调失败: instanceId={}", instanceId, e);
        }
    }

    private void persistNotRun(String nodeId, NodeRuntimeStatus status) {
        NodeDef node = graph.node(nodeId);
        try {
            nodeExecService.recordNotRun(instanceId, node.id(), node.type(), toExecStatus(status));
        } catch (Exception e) {
            log.error("写入未执行节点记录失败: instanceId={}, nodeId={}, status={}", instanceId, nodeId, status, e);
        }
    }

    /** 调度期的「没跑」状态 → 落库/上报状态：只有 SKIPPED 与 CANCELLED 两种可能 */
    private static WorkflowNodeExecStatusEnum toExecStatus(NodeRuntimeStatus status) {
        return status == NodeRuntimeStatus.CANCELLED
                ? WorkflowNodeExecStatusEnum.CANCELLED
                : WorkflowNodeExecStatusEnum.SKIPPED;
    }

    private void markNotRun(String nodeId, NodeRuntimeStatus status) {
        if (status == NodeRuntimeStatus.CANCELLED) {
            state.markCancelled(nodeId);
        } else {
            state.markSkipped(nodeId);
        }
    }

    // ---------------- 小工具 ----------------

    private String describeError(Throwable throwable) {
        String message = throwable.getMessage();
        if (message == null || message.isBlank()) {
            message = throwable.getClass().getSimpleName();
        }
        int newline = message.indexOf('\n');
        if (newline > 0) {
            message = message.substring(0, newline);
        }
        return message.length() <= ERROR_MESSAGE_LIMIT ? message : message.substring(0, ERROR_MESSAGE_LIMIT);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
