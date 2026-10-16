package com.hify.workflow.service;

import com.hify.common.result.PageResult;
import com.hify.framework.sse.SseEvent;
import com.hify.workflow.dto.request.WorkflowInstanceQuery;
import com.hify.workflow.dto.response.WorkflowInstanceDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowInstanceVO;
import com.hify.workflow.dto.response.WorkflowNodeEventVO;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowInstanceStatusEnum;
import com.hify.workflow.enums.WorkflowNodeExecStatusEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.exception.WorkflowNodeRetryableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link ExecutionRun} 调度器：线性图、分支汇合、跳过传播、失败中止、池饱和。
 *
 * <p>用真实的 {@code ThreadPoolTaskExecutor}（协调器跑在测试线程上、节点任务跑在池线程上），
 * 而不是同线程直接调用——否则「协调器与节点任务互相等待」这类死锁根本压不出来。
 * 类级 {@code @Timeout} 是这些用例的核心断言手段：真死锁了就以超时失败，而不是把构建挂住。</p>
 */
@Timeout(20)
class ExecutionRunTest {

    private static final String START = "start_1";
    private static final String END = "end_1";
    private static final String BRANCH = "branch_1";

    private final RecordingNodeExecService nodeExecService = new RecordingNodeExecService();
    private final RecordingInstanceService instanceService = new RecordingInstanceService();
    private final RecordingSseRegistry sseRegistry = new RecordingSseRegistry();
    private final RecordingRunListener runListener = new RecordingRunListener();
    private final WorkflowGraphParser parser = new WorkflowGraphParser();
    private final VariableResolver variableResolver = new VariableResolver(new SpelEvaluator());

    private ThreadPoolTaskExecutor executor;

    @BeforeEach
    void setUp() {
        executor = buildExecutor(4, 8, 200);
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
    }

    // ---------------- 线性图 ----------------

    @Test
    @DisplayName("线性图 start→llm→end：终态 SUCCESS，配置变量已解析，输出经结束节点回传")
    void runsLinearGraph() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "问：{{inputs.question}}")),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", END))));

        run(graph, Map.of("question", "你好"));

        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(instanceService.output).isEqualTo(Map.of("text", "回答：问：你好"));
        assertThat(nodeExecService.statuses).containsEntry(START, "SUCCESS")
                .containsEntry("llm_1", "SUCCESS").containsEntry(END, "SUCCESS");
        // 落库的节点入参必须是「变量已解析后的实际值」，不是原始模板
        assertThat(nodeExecService.inputs.get("llm_1")).isEqualTo(Map.of("prompt", "问：你好"));
        assertThat(sseRegistry.events).contains("node_started", "node_finished", "instance_finished");
    }

    @Test
    @DisplayName("下游能同时用 inputs 与 outputs['上游节点'] 两种写法取值")
    void resolvesBothInputsAndUpstreamOutputs() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "{{inputs.question}}")),
                        node("llm_2", "llm", Map.of("prompt", "复述：{{outputs['llm_1'].text}}")),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", "llm_2"), edge("e3", "llm_2", END))));

        run(graph, Map.of("question", "你好"));

        assertThat(instanceService.output).isEqualTo(Map.of("text", "回答：复述：回答：你好"));
    }

    // ---------------- 分支汇合（不死锁） ----------------

    @Test
    @DisplayName("分支汇合：选中的腿跑 SUCCESS，未选中的腿 SKIPPED，汇合点不死锁且只跑一次")
    void runsBranchJoinWithoutDeadlock() {
        WorkflowGraph graph = branchJoinGraph();

        run(graph, Map.of("score", 80));

        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(nodeExecService.statuses).containsEntry("llm_1", "SUCCESS")
                .containsEntry("llm_2", "SKIPPED").containsEntry(END, "SUCCESS");
        assertThat(instanceService.output).isEqualTo(Map.of("text", "回答：高分路径"));
        // 结束节点是两条腿的汇合点：必须只执行一次
        assertThat(nodeExecService.startCount(END)).isEqualTo(1);
    }

    @Test
    @DisplayName("分支换一条腿：另一半 SKIPPED，结果随之改变")
    void runsOtherBranchLeg() {
        WorkflowGraph graph = branchJoinGraph();

        run(graph, Map.of("score", 10));

        assertThat(nodeExecService.statuses).containsEntry("llm_1", "SKIPPED")
                .containsEntry("llm_2", "SUCCESS");
        assertThat(instanceService.output).isEqualTo(Map.of("text", "回答：低分路径"));
        assertThat(nodeExecService.startCount(END)).isEqualTo(1);
    }

    // ---------------- 并行扇出 / 扇入 ----------------

    @Test
    @DisplayName("扇出到两个节点再扇入：两条边都激活，汇合节点只执行一次且能拿到两路输出")
    void runsParallelFanOutAndFanIn() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "甲")),
                        node("llm_2", "llm", Map.of("prompt", "乙")),
                        node("agg_1", "aggregate", Map.of()),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", START, "llm_2"),
                        edge("e3", "llm_1", "agg_1"), edge("e4", "llm_2", "agg_1"),
                        edge("e5", "agg_1", END))));

        run(graph, Map.of());

        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(nodeExecService.startCount("agg_1")).isEqualTo(1);
        assertThat(instanceService.output).isEqualTo(Map.of("text", "回答：甲+回答：乙"));
    }

    // ---------------- 失败与跳过 ----------------

    @Test
    @DisplayName("节点失败：实例 FAILED 且带失败节点，下游全部 SKIPPED")
    void abortsOnNodeFailure() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"), node("llm_1", "llm", Map.of()), node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", END))));

        run(graph, Map.of("boom", true));

        assertThat(instanceService.status).isEqualTo("FAILED");
        assertThat(instanceService.errorMsg).contains("节点 llm_1 执行失败").contains("目标地址不允许访问");
        assertThat(nodeExecService.statuses).containsEntry("llm_1", "FAILED").containsEntry(END, "SKIPPED");
    }

    @Test
    @DisplayName("分支走进死路（没连到结束节点）：实例 FAILED，原因是未到达结束节点")
    void failsWhenEndNodeNeverReached() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"), node(BRANCH, "branch", Map.of()),
                        node("llm_1", "llm", Map.of("prompt", "活路")),
                        node("llm_2", "llm", Map.of("prompt", "死路")),
                        node(END, "end")),
                List.of(edge("e1", START, BRANCH),
                        edge("e2", BRANCH, "llm_1", BRANCH + "-out-0"),
                        edge("e3", BRANCH, "llm_2", BRANCH + "-out-1"),
                        edge("e4", "llm_1", END))));

        run(graph, Map.of("score", 10));

        assertThat(instanceService.status).isEqualTo("FAILED");
        assertThat(instanceService.errorMsg).isEqualTo("工作流未到达结束节点");
        assertThat(nodeExecService.statuses).containsEntry("llm_2", "SUCCESS").containsEntry(END, "SKIPPED");
    }

    @Test
    @DisplayName("跳过会沿下游一路传播，中间节点全部落 SKIPPED 记录")
    void propagatesSkipDownstream() {
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"), node(BRANCH, "branch", Map.of()),
                        node("llm_1", "llm", Map.of("prompt", "选中")),
                        node("llm_2", "llm", Map.of("prompt", "未选中")),
                        node("llm_3", "llm", Map.of("prompt", "未选中的下游")),
                        node(END, "end")),
                List.of(edge("e1", START, BRANCH),
                        edge("e2", BRANCH, "llm_1", BRANCH + "-out-0"),
                        edge("e3", BRANCH, "llm_2", BRANCH + "-out-1"),
                        edge("e4", "llm_2", "llm_3"),
                        edge("e5", "llm_1", END))));

        run(graph, Map.of("score", 80));

        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(nodeExecService.statuses).containsEntry("llm_2", "SKIPPED").containsEntry("llm_3", "SKIPPED");
        // 未跑到的节点也要有记录，否则历史里看起来像丢了
        assertThat(nodeExecService.startCount("llm_3")).isZero();
    }

    // ---------------- 主动取消 ----------------

    @Test
    @DisplayName("取消：在途节点不被打断（照写真实终态），下游不再提交，实例置 CANCELLED")
    void cancelsRunWithoutSubmittingDownstream() {
        CountDownLatch llmStarted = new CountDownLatch(1);
        CountDownLatch releaseLlm = new CountDownLatch(1);
        WorkflowNodeRegistry registry = registry(context -> {
            llmStarted.countDown();
            awaitQuietly(releaseLlm);
            return Map.of("text", "回答：" + context.config().get("prompt"));
        });
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"), node("llm_1", "llm", Map.of("prompt", "慢")), node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", END))));

        ExecutionRun run = newRun(graph, Map.of(), registry, NodeRetryPolicy.DEFAULT);
        Thread coordinator = new Thread(run::run);
        coordinator.start();
        awaitQuietly(llmStarted);

        run.requestCancel();
        releaseLlm.countDown();
        joinQuietly(coordinator);

        assertThat(instanceService.status).isEqualTo("CANCELLED");
        assertThat(instanceService.errorMsg).isEqualTo("用户取消运行");
        assertThat(instanceService.finishCount()).isEqualTo(1);
        // 在途节点不打断：跑完并写自己的真实终态
        assertThat(nodeExecService.statuses).containsEntry("llm_1", "SUCCESS");
        // 取消后不再提交下游。end 已被 llm_1 激活却没能跑 → CANCELLED（「本该跑，人喊停」）
        assertThat(nodeExecService.startCount(END)).isZero();
        assertThat(nodeExecService.statuses).containsEntry(END, "CANCELLED");
        assertThat(sseRegistry.events).contains("instance_finished");
    }

    @Test
    @DisplayName("取消竞态：取消后另一条在途的并行腿成功，也不会拉起它已激活的下游")
    void cancelWinsOverConcurrentNodeSuccess() {
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        WorkflowNodeRegistry registry = registry(context -> {
            if ("慢".equals(context.config().get("prompt"))) {
                slowStarted.countDown();
                awaitQuietly(releaseSlow);
            }
            return Map.of("text", "回答：" + context.config().get("prompt"));
        });
        // start → llm_1(慢) → agg_1 → end ；start → llm_2(快) → end
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "慢")),
                        node("llm_2", "llm", Map.of("prompt", "快")),
                        node("agg_1", "aggregate", Map.of()),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", START, "llm_2"),
                        edge("e3", "llm_1", "agg_1"), edge("e4", "llm_2", END),
                        edge("e5", "agg_1", END))));

        ExecutionRun run = newRun(graph, Map.of(), registry, NodeRetryPolicy.DEFAULT);
        Thread coordinator = new Thread(run::run);
        coordinator.start();
        awaitQuietly(slowStarted);

        run.requestCancel();
        releaseSlow.countDown();
        joinQuietly(coordinator);

        assertThat(instanceService.status).isEqualTo("CANCELLED");
        assertThat(nodeExecService.statuses).containsEntry("llm_1", "SUCCESS");
        // 慢腿跑完后本该顺着出边提交 agg_1——取消后必须拦住
        assertThat(nodeExecService.startCount("agg_1")).isZero();
        assertThat(nodeExecService.statuses).containsEntry("agg_1", "CANCELLED");
        assertThat(nodeExecService.startCount(END)).isZero();
    }

    // ---------------- 中止后不再新提交（回归既有 bug） ----------------

    @Test
    @DisplayName("一腿失败中止后，另一腿在途成功也不得提交它的下游（否则失败运行还在烧 token）")
    void abortStopsSubmittingDownstream() {
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        WorkflowNodeRegistry registry = registry(context -> {
            String prompt = String.valueOf(context.config().get("prompt"));
            if ("失败".equals(prompt)) {
                throw new WorkflowException(WorkflowErrorCode.HTTP_URL_BLOCKED, "目标地址不允许访问: http://127.0.0.1/");
            }
            if ("慢".equals(prompt)) {
                slowStarted.countDown();
                awaitQuietly(releaseSlow);
            }
            return Map.of("text", "回答：" + prompt);
        });
        // start → llm_1(慢，会成功) → agg_1 → end ；start → llm_2(立即失败) → dead_1
        // 失败腿单独挂一个 dead_1（入度 1）：失败中止后它会立刻被标 SKIPPED，作为「协调器已消化失败」的
        // 观察点。end 的入度是 1（只来自 agg_1），不会提前被跳过，所以观察不到那个时机。
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "慢")),
                        node("llm_2", "llm", Map.of("prompt", "失败")),
                        node("agg_1", "aggregate", Map.of()),
                        node("dead_1", "llm", Map.of("prompt", "死路")),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", START, "llm_2"),
                        edge("e3", "llm_1", "agg_1"), edge("e4", "agg_1", END),
                        edge("e5", "llm_2", "dead_1"))));

        ExecutionRun run = newRun(graph, Map.of(), registry, NodeRetryPolicy.DEFAULT);
        Thread coordinator = new Thread(run::run);
        coordinator.start();
        awaitQuietly(slowStarted);
        // 必须等协调器把失败「消化掉」再放行慢腿：否则慢腿的成功可能先被处理，那时还没 aborted，
        // agg_1 就被正常提交了——这样测的就不是中止闸门而是竞态运气。
        awaitNodeStatus("dead_1", "SKIPPED");
        releaseSlow.countDown();
        joinQuietly(coordinator);

        assertThat(instanceService.status).isEqualTo("FAILED");
        assertThat(nodeExecService.statuses).containsEntry("llm_2", "FAILED");
        // 关键断言：llm_1 成功后不得提交 agg_1（修复前这里会多出一条 agg_1 的 exec 行）
        assertThat(nodeExecService.startCount("agg_1")).isZero();
        assertThat(nodeExecService.statuses).containsEntry("agg_1", "SKIPPED");
        assertThat(nodeExecService.startCount(END)).isZero();
    }

    // ---------------- 节点重试 ----------------

    @Test
    @DisplayName("可重试失败：重试到上限才失败，原因里带重试次数")
    void retriesRetryableFailureUntilExhausted() {
        AtomicInteger attempts = new AtomicInteger();
        WorkflowNodeRegistry registry = registry(context -> {
            attempts.incrementAndGet();
            throw new WorkflowNodeRetryableException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "模型连接失败");
        });
        WorkflowGraph graph = linearGraph();

        run(graph, Map.of(), registry, new NodeRetryPolicy(3, 1L, 5L));

        assertThat(attempts).hasValue(3);
        assertThat(instanceService.status).isEqualTo("FAILED");
        assertThat(instanceService.errorMsg).contains("模型连接失败").contains("已重试 2 次");
    }

    @Test
    @DisplayName("不可重试失败：只调用一次，不做无谓等待")
    void doesNotRetryDeterministicFailure() {
        AtomicInteger attempts = new AtomicInteger();
        WorkflowNodeRegistry registry = registry(context -> {
            attempts.incrementAndGet();
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "未选择模型");
        });

        run(linearGraph(), Map.of(), registry, new NodeRetryPolicy(3, 1L, 5L));

        assertThat(attempts).hasValue(1);
        // 没重试过就不追加次数后缀
        assertThat(instanceService.errorMsg).isEqualTo("节点 llm_1 执行失败：未选择模型");
    }

    @Test
    @DisplayName("重试后成功：节点 SUCCESS，输出是最后一次的结果")
    void succeedsAfterRetry() {
        AtomicInteger attempts = new AtomicInteger();
        WorkflowNodeRegistry registry = registry(context -> {
            if (attempts.incrementAndGet() < 3) {
                throw new WorkflowNodeRetryableException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "模型连接失败");
            }
            return Map.of("text", "第三次才成功");
        });

        run(linearGraph(), Map.of(), registry, new NodeRetryPolicy(3, 1L, 5L));

        assertThat(attempts).hasValue(3);
        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(instanceService.output).isEqualTo(Map.of("text", "第三次才成功"));
        assertThat(nodeExecService.statuses).containsEntry("llm_1", "SUCCESS");
    }

    @Test
    @DisplayName("节点级 retry 配置覆盖全局：maxAttempts=1 即不重试")
    void nodeConfigOverridesRetryPolicy() {
        AtomicInteger attempts = new AtomicInteger();
        WorkflowNodeRegistry registry = registry(context -> {
            attempts.incrementAndGet();
            throw new WorkflowNodeRetryableException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE, "模型连接失败");
        });
        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("retry", Map.of("maxAttempts", 1))),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", END))));

        run(graph, Map.of(), registry, new NodeRetryPolicy(3, 1L, 5L));

        assertThat(attempts).hasValue(1);
    }

    // ---------------- 池饱和：CallerRunsPolicy 内联执行 ----------------

    @Test
    @DisplayName("线程池饱和（core=1/queue=1）时节点任务内联执行，仍然跑完不死锁")
    void survivesSaturatedPool() {
        executor.shutdown();
        executor = buildExecutor(1, 1, 1);

        WorkflowGraph graph = parse(graph(
                List.of(node(START, "start"),
                        node("llm_1", "llm", Map.of("prompt", "甲")),
                        node("llm_2", "llm", Map.of("prompt", "乙")),
                        node("llm_3", "llm", Map.of("prompt", "丙")),
                        node("agg_1", "aggregate", Map.of()),
                        node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", START, "llm_2"), edge("e3", START, "llm_3"),
                        edge("e4", "llm_1", "agg_1"), edge("e5", "llm_2", "agg_1"), edge("e6", "llm_3", "agg_1"),
                        edge("e7", "agg_1", END))));

        run(graph, Map.of());

        assertThat(instanceService.status).isEqualTo("SUCCESS");
        assertThat(nodeExecService.startCount("agg_1")).isEqualTo(1);
    }

    // ---------------- 运行事件监听器（对话链路的收尾依据） ----------------

    @Test
    @DisplayName("监听器回调与 SSE 同序：每个节点 started 先于 finished，实例终态最后且恰好一次")
    void notifiesListenerInOrder() {
        WorkflowGraph graph = branchJoinGraph();

        run(graph, Map.of("score", 80));

        // 顺序断言：节点级 started 一定早于自己的 finished；instance_finished 是最后一条且只有一条
        List<String> calls = runListener.calls;
        assertThat(calls.get(calls.size() - 1)).isEqualTo("instance:SUCCESS");
        assertThat(calls.stream().filter("instance:SUCCESS"::equals)).hasSize(1);
        for (String nodeId : List.of(START, BRANCH, "llm_1", "llm_2", END)) {
            int started = calls.indexOf("started:" + nodeId);
            int finished = calls.indexOf("finished:" + nodeId);
            if (started < 0) {
                continue;   // 未选中的腿：连 started 都不会有，只有 finished(SKIPPED)
            }
            assertThat(finished).as("节点 %s 的 finished 应晚于 started", nodeId).isGreaterThan(started);
        }
        // 未选中的腿也必须回调 finished（SKIPPED），否则对话侧步骤条会静默少节点
        assertThat(calls).contains("finished:llm_2");
    }

    @Test
    @DisplayName("协调器异常（分支输出缺 caseIndex）也要走到终态并回调监听器，不能烂在 RUNNING")
    void reachesTerminalEvenWhenCoordinatorThrows() {
        WorkflowGraph graph = branchJoinGraph();
        // 分支节点返回了输出，但没带 caseIndex：路由分支时协调器会抛异常
        WorkflowNodeRegistry broken = registry(defaultLlmBehavior(),
                context -> Map.of("caseName", "没带 caseIndex 的分支"));

        run(graph, Map.of("score", 80), broken, NodeRetryPolicy.DEFAULT);

        assertThat(instanceService.status).isEqualTo("FAILED");
        assertThat(instanceService.errorMsg).contains("调度异常");
        assertThat(runListener.calls).contains("instance:FAILED");
    }

    // ---------------- 驱动 ----------------

    private void run(WorkflowGraph graph, Map<String, Object> inputs) {
        newRun(graph, inputs).run();
    }

    private void run(WorkflowGraph graph, Map<String, Object> inputs,
                     WorkflowNodeRegistry registry, NodeRetryPolicy retryPolicy) {
        newRun(graph, inputs, registry, retryPolicy).run();
    }

    /** start → llm_1 → end */
    private WorkflowGraph linearGraph() {
        return parse(graph(
                List.of(node(START, "start"), node("llm_1", "llm", Map.of()), node(END, "end")),
                List.of(edge("e1", START, "llm_1"), edge("e2", "llm_1", END))));
    }

    private ExecutionRun newRun(WorkflowGraph graph, Map<String, Object> inputs) {
        return newRun(graph, inputs, registry(), NodeRetryPolicy.DEFAULT);
    }

    private ExecutionRun newRun(WorkflowGraph graph, Map<String, Object> inputs,
                                WorkflowNodeRegistry registry, NodeRetryPolicy retryPolicy) {
        // 先建实例再跑，与真实链路一致（WorkflowRunServiceImpl 也是先 createRunning 再提交执行）；
        // 少了这一步，markFinished 的 CAS（WHERE status='RUNNING'）会因实例不是 RUNNING 而落空
        instanceService.createRunning(1L, inputs);
        return new ExecutionRun(1L, 100L, graph, inputs, registry, variableResolver,
                nodeExecService, instanceService, sseRegistry, runListener, executor, retryPolicy);
    }

    /** 8 种类型的假处理器：llm 输出固定前缀 + 提示词，branch 按 inputs.score 选腿，aggregate 合并上游 */
    private WorkflowNodeRegistry registry() {
        return registry(defaultLlmBehavior());
    }

    private WorkflowNodeRegistry registry(Function<NodeExecutionContext, Map<String, Object>> llmBehavior) {
        return registry(llmBehavior, context -> {
            int score = ((Number) context.inputs().getOrDefault("score", 0)).intValue();
            int caseIndex = score > 60 ? 0 : 1;
            return Map.of(WorkflowNodeHandler.BRANCH_CASE_INDEX, caseIndex, "caseName", "case-" + caseIndex);
        });
    }

    private WorkflowNodeRegistry registry(Function<NodeExecutionContext, Map<String, Object>> llmBehavior,
                                         Function<NodeExecutionContext, Map<String, Object>> branchBehavior) {
        List<WorkflowNodeHandler> handlers = new ArrayList<>(List.of(new StartNodeHandler(), new EndNodeHandler()));
        handlers.add(fake("llm", llmBehavior));
        handlers.add(fake("branch", branchBehavior));
        handlers.add(fake("aggregate", context -> {
            // 必须用逐路视图：合并视图同名 key 会互相覆盖，而且 outputs 是无序的 ConcurrentHashMap
            List<String> texts = new ArrayList<>();
            context.upstreamByNode().values().forEach(output -> {
                if (output.get("text") != null) {
                    texts.add(String.valueOf(output.get("text")));
                }
            });
            return Map.of("text", String.join("+", texts));
        }));
        // 其余类型在本次用例里不会出现，给个空实现即可
        handlers.add(fake("knowledge_retrieval", context -> Map.of("text", "")));
        handlers.add(fake("http", context -> Map.of("status", 200)));
        handlers.add(fake("code", context -> Map.of("text", "")));
        return new WorkflowNodeRegistry(handlers);
    }

    private static WorkflowNodeHandler fake(String type, Function<NodeExecutionContext, Map<String, Object>> behavior) {
        return new FakeHandler(type, behavior);
    }

    /** 默认 llm 行为：inputs.boom 为 true 时抛不可重试的普通异常，否则回显提示词 */
    private static Function<NodeExecutionContext, Map<String, Object>> defaultLlmBehavior() {
        return context -> {
            if (Boolean.TRUE.equals(context.inputs().get("boom"))) {
                throw new WorkflowException(WorkflowErrorCode.HTTP_URL_BLOCKED, "目标地址不允许访问: http://127.0.0.1/");
            }
            return Map.of("text", "回答：" + context.config().get("prompt"));
        };
    }

    private ThreadPoolTaskExecutor buildExecutor(int core, int max, int queue) {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
        taskExecutor.setCorePoolSize(core);
        taskExecutor.setMaxPoolSize(max);
        taskExecutor.setQueueCapacity(queue);
        taskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        taskExecutor.initialize();
        return taskExecutor;
    }

    private WorkflowGraph parse(Map<String, Object> graphJson) {
        return parser.parse(graphJson);
    }

    /** 等一个闩锁；超时/中断都抛异常（在节点任务里抛 = 该节点失败，用例断言会跟着失败） */
    private static void awaitQuietly(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待闩锁超时");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待闩锁被中断", e);
        }
    }

    private static void joinQuietly(Thread thread) {
        try {
            thread.join(TimeUnit.SECONDS.toMillis(15));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待协调器线程被中断", e);
        }
    }

    /** 轮询等某个节点落到期望状态（协调器是异步的，只能观察它的副作用，没有直接回调） */
    private void awaitNodeStatus(String nodeId, String expected) {
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
        while (System.currentTimeMillis() < deadline) {
            if (expected.equals(nodeExecService.statuses.get(nodeId))) {
                return;
            }
            sleepQuietly(5);
        }
        throw new IllegalStateException("等待节点 " + nodeId + " 变成 " + expected + " 超时");
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("轮询等待被中断", e);
        }
    }

    /** start → branch →(0: llm_1 / 1: llm_2) → end */
    private WorkflowGraph branchJoinGraph() {
        return parse(graph(
                List.of(node(START, "start"), node(BRANCH, "branch", Map.of()),
                        node("llm_1", "llm", Map.of("prompt", "高分路径")),
                        node("llm_2", "llm", Map.of("prompt", "低分路径")),
                        node(END, "end")),
                List.of(edge("e1", START, BRANCH),
                        edge("e2", BRANCH, "llm_1", BRANCH + "-out-0"),
                        edge("e3", BRANCH, "llm_2", BRANCH + "-out-1"),
                        edge("e4", "llm_1", END),
                        edge("e5", "llm_2", END))));
    }

    // ---------------- 画布 JSON 构造 ----------------

    private static Map<String, Object> node(String id, String type) {
        return node(id, type, Map.of());
    }

    private static Map<String, Object> node(String id, String type, Map<String, Object> config) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("type", type);
        node.put("properties", Map.of("config", config));
        return node;
    }

    private static Map<String, Object> edge(String id, String source, String target) {
        return edge(id, source, target, source + "_0");
    }

    private static Map<String, Object> edge(String id, String source, String target, String sourceAnchorId) {
        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("id", id);
        edge.put("sourceNodeId", source);
        edge.put("targetNodeId", target);
        edge.put("sourceAnchorId", sourceAnchorId);
        return edge;
    }

    private static Map<String, Object> graph(List<Object> nodes, List<Object> edges) {
        Map<String, Object> graph = new LinkedHashMap<>();
        graph.put("nodes", new ArrayList<>(nodes));
        graph.put("edges", new ArrayList<>(edges));
        return graph;
    }

    // ---------------- 假实现 ----------------

    private record FakeHandler(String type, Function<NodeExecutionContext, Map<String, Object>> behavior)
            implements WorkflowNodeHandler {

        @Override
        public Map<String, Object> execute(NodeExecutionContext context) {
            return behavior.apply(context);
        }
    }

    /** 记录每个节点的状态/入参，并统计「真正开始执行」的次数 */
    private static class RecordingNodeExecService implements WorkflowNodeExecService {

        private final Map<String, String> statuses = new ConcurrentHashMap<>();
        private final Map<String, Object> inputs = new ConcurrentHashMap<>();
        private final Map<String, Integer> startCounts = new ConcurrentHashMap<>();
        private final Map<Long, String> nodeByExecId = new ConcurrentHashMap<>();
        private final AtomicLong sequence = new AtomicLong();

        @Override
        public Long startExec(Long instanceId, String nodeId, String nodeType) {
            long execId = sequence.incrementAndGet();
            nodeByExecId.put(execId, nodeId);
            statuses.put(nodeId, "RUNNING");
            startCounts.merge(nodeId, 1, Integer::sum);
            return execId;
        }

        @Override
        public Long recordNotRun(Long instanceId, String nodeId, String nodeType, WorkflowNodeExecStatusEnum status) {
            statuses.put(nodeId, status.name());
            return sequence.incrementAndGet();
        }

        @Override
        public void finishExec(Long execId, WorkflowNodeExecStatusEnum status, Object input, Object output, String errorMsg) {
            String nodeId = nodeByExecId.get(execId);
            statuses.put(nodeId, status.name());
            if (input != null) {
                inputs.put(nodeId, input);
            }
        }

        int startCount(String nodeId) {
            return startCounts.getOrDefault(nodeId, 0);
        }

        @Override
        public List<com.hify.workflow.dto.response.WorkflowNodeExecVO> listByInstance(Long instanceId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.hify.workflow.dto.response.WorkflowNodeExecDetailVO getDetail(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int cancelRunningByInstanceIds(java.util.Collection<Long> instanceIds) {
            return 0;
        }
    }

    private static class RecordingInstanceService implements WorkflowInstanceService {

        private volatile String status;
        private volatile Object output;
        private volatile String errorMsg;

        /** 终态写入次数：用来验证「重复写终态被 CAS 挡掉」（真实的 impl 里是 WHERE status='RUNNING'） */
        private final AtomicLong finishCount = new AtomicLong();

        @Override
        public Long createRunning(Long definitionId, Map<String, Object> inputs) {
            status = WorkflowInstanceStatusEnum.RUNNING.name();
            return 1L;
        }

        @Override
        public boolean markFinished(Long instanceId, WorkflowInstanceStatusEnum status, Object output, String errorMsg) {
            if (!WorkflowInstanceStatusEnum.RUNNING.name().equals(this.status)) {
                return false;       // 已有终态：CAS 失败，与真实 impl 的 WHERE status='RUNNING' 同语义
            }
            this.status = status.name();
            this.output = output;
            this.errorMsg = errorMsg;
            finishCount.incrementAndGet();
            return true;
        }

        long finishCount() {
            return finishCount.get();
        }

        @Override
        public long countRunning() {
            return 0;
        }

        @Override
        public void recoverOrphans() {
        }

        @Override
        public PageResult<WorkflowInstanceVO> pageInstances(WorkflowInstanceQuery query) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkflowInstanceDetailVO getDetail(Long id) {
            throw new UnsupportedOperationException();
        }
    }

    /** 按调用顺序记录事件，用来验证「监听器与 SSE 同源同序」 */
    private static class RecordingRunListener implements WorkflowRunListener {

        private final List<String> calls = new CopyOnWriteArrayList<>();

        @Override
        public void onNodeStarted(WorkflowNodeEventVO event) {
            calls.add("started:" + event.nodeId());
        }

        @Override
        public void onNodeFinished(WorkflowNodeEventVO event) {
            calls.add("finished:" + event.nodeId());
        }

        @Override
        public void onInstanceFinished(WorkflowInstanceEventVO event) {
            calls.add("instance:" + event.status());
        }
    }

    private static class RecordingSseRegistry extends WorkflowSseRegistry {

        private final List<String> events = new CopyOnWriteArrayList<>();

        @Override
        public void broadcast(Long instanceId, SseEvent event) {
            events.add(event.event());
        }

        @Override
        public void finish(Long instanceId, WorkflowInstanceEventVO terminal) {
            events.add(WorkflowSseRegistry.EVENT_INSTANCE_FINISHED);
        }
    }
}
