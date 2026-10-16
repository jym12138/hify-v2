package com.hify.llm.dto.request;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 调用日志入参（调用方在 onComplete / onError 时传入，价格与用量快照由本对象携带）。
 */
@Data
@Builder
public class LlmCallLogRequest {

    /** 归属应用（可空） */
    private Long appId;

    /** 提供商 id */
    private Long providerId;

    /** 模型 id */
    private Long modelId;

    /** 调用时模型名快照 */
    private String modelName;

    /** 提示 token 数 */
    private Long promptTokens;

    /** 补全 token 数 */
    private Long completionTokens;

    /** 输入单价快照（元/token） */
    private BigDecimal inputUnitPrice;

    /** 输出单价快照（元/token） */
    private BigDecimal outputUnitPrice;

    /** 状态：SUCCESS / FAILED / TIMEOUT */
    private String status;

    /** 失败原因（成功为 null） */
    private String errorMsg;

    /** 耗时毫秒 */
    private Integer latencyMs;
}
