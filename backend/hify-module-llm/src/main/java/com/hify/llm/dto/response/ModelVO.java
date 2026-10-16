package com.hify.llm.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 模型出参。
 */
@Data
public class ModelVO {

    /** 模型 id */
    private Long id;

    /** 归属提供商 id */
    private Long providerId;

    /** 展示名 */
    private String name;

    /** 实际调用名 */
    private String modelName;

    /** 模型类型：CHAT / EMBEDDING */
    private String modelType;

    /** 上下文窗口 token 数 */
    private Integer contextWindow;

    /** 输入单价（元/百万 token，对外展示口径；DB 存元/token） */
    private BigDecimal inputUnitPrice;

    /** 输出单价（元/百万 token，对外展示口径；DB 存元/token） */
    private BigDecimal outputUnitPrice;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 创建时间 */
    private LocalDateTime createTime;
}
