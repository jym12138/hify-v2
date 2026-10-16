package com.hify.cost.dto.response;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 按模型的用量排行一行。
 *
 * <p>只回 {@code modelId}，模型名由前端解析（cost 模块不允许依赖 system / 不做跨模块调用）。
 * {@code modelId = 0} 表示调用记录里没有 model_id（历史数据 / 异常路径）。</p>
 */
@Data
public class CostModelStatVO {

    /** 模型 id；0 = 未知模型 */
    private Long modelId;

    /** 提示 token 合计 */
    private Long promptTokens;

    /** 补全 token 合计 */
    private Long completionTokens;

    /** 总 token 合计 */
    private Long totalTokens;

    /** 成本合计（元） */
    private BigDecimal totalCost;

    /** 调用次数（含失败） */
    private Long callCount;
}
