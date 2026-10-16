package com.hify.llm.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 创建模型入参。
 */
@Data
public class ModelCreateRequest {

    /** 归属提供商 id */
    @NotNull(message = "提供商不能为空")
    private Long providerId;

    /** 展示名（如「DeepSeek 对话」） */
    @NotBlank(message = "展示名不能为空")
    @Size(max = 128, message = "展示名最长 128 字符")
    private String name;

    /** 实际调用名（如 deepseek-chat / text-embedding-v3） */
    @NotBlank(message = "模型调用名不能为空")
    @Size(max = 128, message = "模型调用名最长 128 字符")
    private String modelName;

    /** 模型类型：CHAT / EMBEDDING */
    @NotBlank(message = "模型类型不能为空")
    @Pattern(regexp = "CHAT|EMBEDDING", message = "模型类型只能是 CHAT 或 EMBEDDING")
    private String modelType;

    /** 上下文窗口 token 数 */
    @Positive(message = "上下文窗口必须为正数")
    private Integer contextWindow;

    /** 输入单价（元/百万 token，与厂商报价单一致；落库时换算成元/token） */
    @NotNull(message = "输入单价不能为空")
    @DecimalMin(value = "0", message = "输入单价不能为负")
    @Digits(integer = 10, fraction = 6, message = "输入单价最多 10 位整数 6 位小数")
    private BigDecimal inputUnitPrice;

    /** 输出单价（元/百万 token；EMBEDDING 模型可填 0） */
    @NotNull(message = "输出单价不能为空")
    @DecimalMin(value = "0", message = "输出单价不能为负")
    @Digits(integer = 10, fraction = 6, message = "输出单价最多 10 位整数 6 位小数")
    private BigDecimal outputUnitPrice;
}
