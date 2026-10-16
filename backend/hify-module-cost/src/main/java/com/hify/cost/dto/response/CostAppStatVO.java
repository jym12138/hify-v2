package com.hify.cost.dto.response;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 按应用的用量排行一行。
 *
 * <p>只回 {@code appId}，应用名由前端解析（cost 模块不允许依赖 system，见 CLAUDE.md 依赖图）。
 * {@code appId = 0} 是「未归属」哨兵（工作流 / 后台调用没有 app_id），前端要映射成「未归属」
 * 而不是渲染成「已删除(0)」。</p>
 */
@Data
public class CostAppStatVO {

    /** 应用 id；0 = 未归属 */
    private Long appId;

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
