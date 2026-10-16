package com.hify.workflow.service;

import com.hify.workflow.dto.response.WorkflowNodeExecDetailVO;
import com.hify.workflow.dto.response.WorkflowNodeExecVO;
import com.hify.workflow.enums.WorkflowNodeExecStatusEnum;

import java.util.Collection;
import java.util.List;

/**
 * 工作流节点执行记录业务：对外查询 + 供执行引擎写入的落库方法。
 *
 * <p>表是「只增」日志表，但节点执行有<b>一次状态跃迁</b>：开始插 RUNNING 行，结束回写终态。
 * 除这一次 UPDATE 外不再改动任何字段（见 db-standards §3.2）。</p>
 */
public interface WorkflowNodeExecService {

    /** 某次运行下全部节点执行记录，按执行先后排序（列表不返回节点输入/输出大字段） */
    List<WorkflowNodeExecVO> listByInstance(Long instanceId);

    /** 单节点执行详情（含节点输入/输出） */
    WorkflowNodeExecDetailVO getDetail(Long id);

    /** 节点开始：插入一条 RUNNING 记录，返回记录 id（节点结束时按 id 回写） */
    Long startExec(Long instanceId, String nodeId, String nodeType);

    /**
     * 节点没有执行（条件分支未选中的路径，或取消时已激活但还没轮到）：直接落一条终态记录。
     *
     * <p>没跑也落库，是为了让「某次运行的每个节点到底跑了没跑」在历史里完整可读——
     * 否则未跑到的节点在节点列表里彻底消失，看起来像丢了记录。</p>
     *
     * @param status 只能是 {@link WorkflowNodeExecStatusEnum#SKIPPED}（本来就不该跑）或
     *               {@link WorkflowNodeExecStatusEnum#CANCELLED}（本来该跑，人喊停）
     */
    Long recordNotRun(Long instanceId, String nodeId, String nodeType, WorkflowNodeExecStatusEnum status);

    /**
     * 节点结束：把 RUNNING 记录更新为终态，并补上变量已解析后的入参与输出。
     *
     * @param input    变量解析后的实际入参；无入参传 null
     * @param output   节点输出；失败时传 null
     * @param errorMsg 失败原因；成功传 null
     */
    void finishExec(Long execId, WorkflowNodeExecStatusEnum status, Object input, Object output, String errorMsg);

    /** 把某批实例下仍为 RUNNING 的节点记录置为 CANCELLED，返回影响行数（实例异常收尾用） */
    int cancelRunningByInstanceIds(Collection<Long> instanceIds);
}
