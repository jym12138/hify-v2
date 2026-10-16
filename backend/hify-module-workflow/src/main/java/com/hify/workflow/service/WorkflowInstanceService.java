package com.hify.workflow.service;

import com.hify.common.result.PageResult;
import com.hify.workflow.dto.request.WorkflowInstanceQuery;
import com.hify.workflow.dto.response.WorkflowInstanceDetailVO;
import com.hify.workflow.dto.response.WorkflowInstanceVO;
import com.hify.workflow.enums.WorkflowInstanceStatusEnum;

import java.util.Map;

/**
 * 工作流运行实例业务：对外查询 + 供执行引擎写入的落库方法。
 *
 * <p>查询走 controller（只读）；{@code createRunning} / {@code markFinished} 只由执行引擎调用，
 * 不对 controller 暴露。</p>
 */
public interface WorkflowInstanceService {

    /** 分页查询运行历史（列表不返回 inputJson / outputJson 大字段） */
    PageResult<WorkflowInstanceVO> pageInstances(WorkflowInstanceQuery query);

    /** 实例详情（含运行入参/输出） */
    WorkflowInstanceDetailVO getDetail(Long id);

    /** 统计运行中的实例数（触发运行前做并发上限判断） */
    long countRunning();

    /**
     * 创建一次运行实例（状态 RUNNING），返回实例 id。
     *
     * <p>刻意不加事务：单条 insert，且异步任务提交后要立刻能读到这一行。</p>
     */
    Long createRunning(Long definitionId, Map<String, Object> inputs);

    /**
     * 写入实例终态，<b>仅当实例仍是 RUNNING 时生效</b>（CAS）。
     *
     * <p>为什么要 CAS：终态有两个可能的写入方——跑完的执行线程，和「取消」接口在找不到在跑运行时
     * 的兜底。两者可能几乎同时写，不加条件就变成「谁后写谁赢」，落库状态和已广播的 SSE 事件还会
     * 对不上。加上条件后恰好一个赢家，输的一方从返回值知道该闭嘴。</p>
     *
     * @param status   SUCCESS / FAILED / CANCELLED
     * @param output   成功时为结束节点输出；失败/取消时传 null
     * @param errorMsg 失败原因或取消原因；成功传 null
     * @return true 表示本次写入生效（调用方据此决定是否广播终态事件）；false 表示实例已是终态
     */
    boolean markFinished(Long instanceId, WorkflowInstanceStatusEnum status, Object output, String errorMsg);

    /**
     * 应用启动时清理孤儿实例：上一次进程遗留的 RUNNING 实例一律置 FAILED，
     * 其仍在 RUNNING 的节点执行记录置 CANCELLED。
     *
     * <p>单机单应用，启动时不存在别人还在跑的情况，所以「遗留 RUNNING」等价于「孤儿」。
     * 不做自动续跑（需要节点幂等，超出 MVP）。</p>
     */
    void recoverOrphans();
}
