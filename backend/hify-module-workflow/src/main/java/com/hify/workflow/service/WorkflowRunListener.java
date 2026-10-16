package com.hify.workflow.service;

import com.hify.workflow.dto.response.WorkflowInstanceEventVO;
import com.hify.workflow.dto.response.WorkflowNodeEventVO;

/**
 * 运行事件监听器：让「进程内调用方」也能实时看到运行进度，而不必去订阅 SSE。
 *
 * <p><b>与 SSE 广播同源同序</b>：事件先落库（{@code wf_node_exec}），再同时分发给
 * {@code WorkflowSseRegistry} 的订阅者与本监听器，所以「订阅者看到的顺序」与「监听器看到的顺序」
 * 一致：节点的 {@code node_finished} 一定先于实例的 {@code instance_finished}。</p>
 *
 * <h3>调用线程与义务</h3>
 * 回调跑在<b>引擎线程</b>上（节点任务线程 / 协调器线程），同步执行：
 * <ul>
 *   <li><b>必须快速返回</b>——阻塞监听器会直接拖住节点调度。要落库、要发网络请求的，自己转交线程池。</li>
 *   <li><b>不得抛异常</b>——引擎会兜住并记 WARN 日志，一次成功的运行不会因为监听器出错被判死，
 *       但出错那一刻的后续回调也不会再补发。</li>
 * </ul>
 *
 * <h3>必须在提交运行之前就位</h3>
 * 监听器随 {@link WorkflowRunService#run(Long, java.util.Map, WorkflowRunListener)} 传入、在
 * {@code asyncExecutor.execute()} 之前就挂在 {@link ExecutionRun} 上。若改成「跑起来之后再注册」，
 * 「run() 已返回、任务还没开跑」这个窗口里的节点事件会直接丢失（与 {@code WorkflowRunRegistry}
 * 「注册必须先于提交」是同一条竞态）。
 *
 * <h3>终态一定回调</h3>
 * 实例的每一条终态路径（成功 / 失败 / 取消 / 未到达结束节点 / 协调器异常兜底）都会走到
 * {@link ExecutionRun#run()} 的收尾，因此 {@link #onInstanceFinished} 一定被调用一次。
 * 唯一例外是「终态已被别的路径抢先写入」（取消兜底），那条路径没有 run 对象、也就没有监听器。
 */
public interface WorkflowRunListener {

    /** 节点开始执行（此时 {@code wf_node_exec} 记录已插入） */
    default void onNodeStarted(WorkflowNodeEventVO event) {
    }

    /** 节点结束：SUCCESS / FAILED / SKIPPED / CANCELLED（跳过与取消的节点也会回调，前端据此画全步骤） */
    default void onNodeFinished(WorkflowNodeEventVO event) {
    }

    /** 整次运行结束（SUCCESS / FAILED / CANCELLED），一次运行恰好回调一次 */
    default void onInstanceFinished(WorkflowInstanceEventVO event) {
    }
}
