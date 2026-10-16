package com.hify.workflow.service;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 一次运行的调度状态（引擎内部，不落库）。
 *
 * <p>字段分工：</p>
 * <ul>
 *   <li>{@code statuses} —— 每个节点的调度状态（PENDING/RUNNING/SUCCESS/FAILED/SKIPPED）</li>
 *   <li>{@code outputs} —— 节点 id → 输出，变量求值与 {@code upstreamOutputs} 都读它</li>
 *   <li>{@code undecidedIn} —— 每个节点<b>还没被裁决的入边数</b>，初值 = 静态入度（见 {@link ExecutionRun} 的边裁决计数）</li>
 *   <li>{@code activatedNodes} —— 是否有过任意一条入边被 ACTIVATE</li>
 *   <li>{@code inFlight} —— 已提交但尚未上报完成事件的节点数，归零即本次运行结束</li>
 * </ul>
 *
 * <p>{@code outputs} 会被多个节点线程并发写、被别的节点线程并发读，因此必须是并发 Map。
 * {@code undecidedIn} / {@code activatedNodes} 只有协调器线程碰，但仍用并发实现以防将来误用。</p>
 */
class ExecutionState {

    private final Map<String, NodeRuntimeStatus> statuses = new ConcurrentHashMap<>();
    private final Map<String, Object> outputs = new ConcurrentHashMap<>();
    private final Map<String, Integer> undecidedIn = new ConcurrentHashMap<>();
    private final Set<String> activatedNodes = ConcurrentHashMap.newKeySet();
    private final AtomicInteger inFlight = new AtomicInteger();

    private volatile boolean aborted;
    private volatile String abortReason;

    ExecutionState(WorkflowGraph graph) {
        for (NodeDef node : graph.nodes().values()) {
            statuses.put(node.id(), NodeRuntimeStatus.PENDING);
            undecidedIn.put(node.id(), graph.indegree(node.id()));
        }
    }

    // ---------------- 节点状态 ----------------

    NodeRuntimeStatus status(String nodeId) {
        return statuses.getOrDefault(nodeId, NodeRuntimeStatus.PENDING);
    }

    void markRunning(String nodeId) {
        statuses.put(nodeId, NodeRuntimeStatus.RUNNING);
    }

    void markSuccess(String nodeId) {
        statuses.put(nodeId, NodeRuntimeStatus.SUCCESS);
    }

    void markFailed(String nodeId) {
        statuses.put(nodeId, NodeRuntimeStatus.FAILED);
    }

    void markSkipped(String nodeId) {
        statuses.put(nodeId, NodeRuntimeStatus.SKIPPED);
    }

    void markCancelled(String nodeId) {
        statuses.put(nodeId, NodeRuntimeStatus.CANCELLED);
    }

    /** 该节点是否已到终态（终态节点不再接受重复裁决） */
    boolean isTerminal(String nodeId) {
        return status(nodeId).isTerminal();
    }

    // ---------------- 输出 ----------------

    Map<String, Object> outputs() {
        return outputs;
    }

    Object output(String nodeId) {
        return outputs.get(nodeId);
    }

    void putOutput(String nodeId, Object output) {
        outputs.put(nodeId, output);
    }

    // ---------------- 边裁决 ----------------

    boolean isActivated(String nodeId) {
        return activatedNodes.contains(nodeId);
    }

    void markActivated(String nodeId) {
        activatedNodes.add(nodeId);
    }

    /**
     * 该节点又有一条入边被裁决完了，返回剩余未裁决入边数。
     *
     * @return 0 表示入边全部裁决完毕，可以决定这个节点跑还是不跑
     */
    int decrementUndecidedIn(String nodeId) {
        return undecidedIn.compute(nodeId, (key, remaining) -> remaining == null ? 0 : remaining - 1);
    }

    // ---------------- 在途计数 ----------------

    void enterInFlight() {
        inFlight.incrementAndGet();
    }

    void leaveInFlight() {
        inFlight.decrementAndGet();
    }

    int inFlight() {
        return inFlight.get();
    }

    // ---------------- 中止 ----------------

    boolean isAborted() {
        return aborted;
    }

    String abortReason() {
        return abortReason;
    }

    /** 标记中止；只记第一个原因（后续失败是同一个中止的余波，不该覆盖现场） */
    void abort(String reason) {
        if (aborted) {
            return;
        }
        aborted = true;
        abortReason = reason;
    }
}
