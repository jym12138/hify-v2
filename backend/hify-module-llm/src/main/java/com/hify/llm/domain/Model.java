package com.hify.llm.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 模型实体（表 llm_model，某提供商下的具体模型）。
 *
 * <p>价格字段为单价快照（元/token），调用当下写入 llm_call_log 快照聚合成本，
 * cost 模块只读 llm_call_log，禁止 cost → llm 反向依赖（见 CLAUDE.md 约定）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("llm_model")
public class Model extends BaseEntity {

    /** 归属提供商（llm_provider.id，弱关联无物理外键） */
    private Long providerId;

    /** 展示名（如「DeepSeek 对话」） */
    private String name;

    /** 实际调用名（如 deepseek-chat / qwen-max / moonshot-v1-8k / text-embedding-v3） */
    private String modelName;

    /** 模型类型（存枚举 name）：CHAT / EMBEDDING */
    private String modelType;

    /** 上下文窗口 token 数 */
    private Integer contextWindow;

    /** 输入单价（元/token） */
    private BigDecimal inputUnitPrice;

    /** 输出单价（元/token；EMBEDDING 模型不填） */
    private BigDecimal outputUnitPrice;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;
}
