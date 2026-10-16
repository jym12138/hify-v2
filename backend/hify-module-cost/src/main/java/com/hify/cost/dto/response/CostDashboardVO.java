package com.hify.cost.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 成本看板一次性返回的四个部分。
 *
 * <p>合成一个接口而不是拆三个：四部分共享同一组筛选与同一个时间窗口，拆开只会让前端多打三次请求，
 * 还可能出现「切页期间数据不一致」。</p>
 *
 * <p>全部取自预聚合表 {@code cost_usage_stat}（db-standards §3.2.4），不扫明细。</p>
 */
@Data
public class CostDashboardVO {

    /** 区间合计；恒等于 trend 各行之和 */
    private CostOverviewVO overview;

    /** 每日趋势（区间内空缺日期已补 0 行，按日期升序） */
    private List<CostTrendVO> trend;

    /** 按应用排行（成本降序，只回 id，名字前端解析） */
    private List<CostAppStatVO> byApp;

    /** 按模型排行（成本降序，只回 id，名字前端解析） */
    private List<CostModelStatVO> byModel;
}
