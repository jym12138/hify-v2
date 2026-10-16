package com.hify.llm.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * LLM 调用日志（表 llm_call_log，只增：不更新、不逻辑删除）。
 *
 * <p>调用当下写入价格快照（单价 × token 数 = 成本），cost 模块只读本表聚合，
 * 禁止 cost → llm 反向依赖（见 CLAUDE.md「消除环」约定）。</p>
 */
@Data
@TableName("llm_call_log")
public class LlmCallLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 归属应用（sys_app.id，可空：工作流/后台调用） */
    private Long appId;

    /** 提供商 id（llm_provider.id） */
    private Long providerId;

    /** 模型 id（llm_model.id） */
    private Long modelId;

    /** 调用时模型名快照 */
    private String modelName;

    /** 提示 token 数 */
    private Long promptTokens;

    /** 补全 token 数 */
    private Long completionTokens;

    /** 总 token 数 */
    private Long totalTokens;

    /** 输入单价快照（元/token） */
    private BigDecimal inputUnitPrice;

    /** 输出单价快照（元/token） */
    private BigDecimal outputUnitPrice;

    /** 本次调用总成本 */
    private BigDecimal totalCost;

    /** 状态：SUCCESS / FAILED / TIMEOUT */
    private String status;

    /** 失败原因 */
    private String errorMsg;

    /** 耗时毫秒 */
    private Integer latencyMs;

    /** 全链路 trace_id */
    private String traceId;

    /** 创建时间（调用完成时刻） */
    private LocalDateTime createTime;
}
