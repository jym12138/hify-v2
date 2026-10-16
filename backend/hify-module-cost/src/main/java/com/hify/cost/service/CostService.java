package com.hify.cost.service;

import com.hify.common.result.PageResult;
import com.hify.cost.dto.request.CostCallLogQuery;
import com.hify.cost.dto.request.CostDashboardQuery;
import com.hify.cost.dto.response.CostCallLogVO;
import com.hify.cost.dto.response.CostDashboardVO;

/**
 * 成本/用量查询。
 *
 * <p>两条数据源：聚合（总览 / 趋势 / 排行）走预聚合表 {@code cost_usage_stat}，
 * 明细走日志表 {@code llm_call_log}——见 db-standards §3.2.4 与 §3.2.5。</p>
 */
public interface CostService {

    /** 成本看板：总览 + 每日趋势 + 按应用/模型排行（一次请求返回，共用一组筛选） */
    CostDashboardVO getDashboard(CostDashboardQuery query);

    /** LLM 调用明细分页（时间范围必填） */
    PageResult<CostCallLogVO> pageCallLogs(CostCallLogQuery query);
}
