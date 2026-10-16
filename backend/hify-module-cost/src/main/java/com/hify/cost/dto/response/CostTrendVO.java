package com.hify.cost.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 成本趋势的一行（一天）。
 *
 * <p>区间内没有调用记录的日子会由后端补 0 行返回——否则「近 7 天」只回来 3 行，
 * 前端画表格看起来像丢了数据。</p>
 */
@Data
public class CostTrendVO {

    /** 统计日期 */
    private LocalDate statDate;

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

    /** 补空缺用的全 0 行 */
    public static CostTrendVO zero(LocalDate statDate) {
        CostTrendVO vo = new CostTrendVO();
        vo.setStatDate(statDate);
        vo.setPromptTokens(0L);
        vo.setCompletionTokens(0L);
        vo.setTotalTokens(0L);
        vo.setTotalCost(BigDecimal.ZERO);
        vo.setCallCount(0L);
        return vo;
    }
}
