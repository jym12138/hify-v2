package com.hify.cost.dto.response;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 成本总览（区间合计）。
 *
 * <p>由趋势各行在 Java 侧累加得到，所以恒有「总览 = 趋势之和」——同一次请求里的几个部分
 * 必然自洽，不会因为多查一条 SQL 而出现口径漂移。</p>
 *
 * <p>金额用 {@link BigDecimal}（JSON 数字），token 与次数用 {@link Long}
 * （项目把 Long 序列化成字符串防精度丢失，前端需归一化后再运算）。</p>
 */
@Data
public class CostOverviewVO {

    /** 成本合计（元） */
    private BigDecimal totalCost;

    /** 提示 token 合计 */
    private Long promptTokens;

    /** 补全 token 合计 */
    private Long completionTokens;

    /** 总 token 合计 */
    private Long totalTokens;

    /** 调用次数（含 FAILED / TIMEOUT，不是成功次数） */
    private Long callCount;

    /** 区间内有调用记录的天数 */
    private Long activeDays;

    public static CostOverviewVO zero() {
        CostOverviewVO vo = new CostOverviewVO();
        vo.setTotalCost(BigDecimal.ZERO);
        vo.setPromptTokens(0L);
        vo.setCompletionTokens(0L);
        vo.setTotalTokens(0L);
        vo.setCallCount(0L);
        vo.setActiveDays(0L);
        return vo;
    }
}
