package com.hify.cost.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * LLM 调用明细一行（源表 llm_call_log）。
 *
 * <p>口径与限制（页面文案别写反了）：
 * <ul>
 *   <li>不含 user_id / conversation_id / node_id —— 源表就没有这些列，
 *       所以做不出「谁调的 / 哪个对话 / 哪个节点」。</li>
 *   <li>不含 embedding 调用 —— 知识库向量化不写 llm_call_log，所以这不是「全部成本」。</li>
 *   <li>失败的调用 token 与成本为 0（上游没返回 usage），但次数照样计入。</li>
 * </ul>
 * </p>
 */
@Data
public class CostCallLogVO {

    /** 调用日志 id */
    private Long id;

    /** 归属应用 id；null = 未归属（工作流 / 后台调用） */
    private Long appId;

    /** 模型 id */
    private Long modelId;

    /** 调用时的模型名快照（模型被删也还能看到当时用的什么） */
    private String modelName;

    /** 提示 token 数 */
    private Long promptTokens;

    /** 补全 token 数 */
    private Long completionTokens;

    /** 总 token 数 */
    private Long totalTokens;

    /** 本次调用成本（元） */
    private BigDecimal totalCost;

    /** 状态：SUCCESS / FAILED / TIMEOUT */
    private String status;

    /** 失败原因（成功时为 null） */
    private String errorMsg;

    /** 耗时毫秒 */
    private Integer latencyMs;

    /** 全链路 trace_id（排查时与日志对得上） */
    private String traceId;

    /** 调用完成时刻 */
    private LocalDateTime createTime;
}
