package com.hify.cost.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.cost.domain.CostUsageStat;
import com.hify.cost.dto.request.CostCallLogQuery;
import com.hify.cost.dto.request.CostDashboardQuery;
import com.hify.cost.dto.response.CostCallLogVO;
import com.hify.cost.dto.response.CostDashboardVO;
import com.hify.cost.dto.response.CostOverviewVO;
import com.hify.cost.dto.response.CostTrendVO;
import com.hify.cost.enums.CostErrorCode;
import com.hify.cost.exception.CostException;
import com.hify.cost.mapper.CostCallLogMapper;
import com.hify.cost.mapper.CostUsageStatMapper;
import com.hify.cost.service.CostService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 成本/用量查询实现。
 *
 * <p>时间范围的校验（必填 / 起止倒置 / 超上限）统一放在这里而不是 DTO 的 jakarta 注解上：
 * 「必须带时间范围」是本模块的业务规则（db-standards §3.2.5），而且「起 ≤ 止」是跨字段约束，
 * 注解表达不了。放一处，两个接口口径一致。</p>
 */
@Service
@RequiredArgsConstructor
public class CostServiceImpl extends ServiceImpl<CostUsageStatMapper, CostUsageStat> implements CostService {

    /** 看板跨度上限：聚合表按天存，一年多的行数仍很小 */
    static final int MAX_DASHBOARD_RANGE_DAYS = 366;

    /** 明细跨度上限：日志表是最高频的只增表，限制跨度避免大范围 COUNT(*) */
    static final int MAX_CALL_LOG_RANGE_DAYS = 90;

    /** offset 深分页上限（db-standards §4.2） */
    static final int MAX_OFFSET = 1000;

    private final CostCallLogMapper costCallLogMapper;

    @Override
    public CostDashboardVO getDashboard(CostDashboardQuery query) {
        LocalDate startDate = query.getStartDate();
        LocalDate endDate = query.getEndDate();
        validateRange(startDate, endDate, MAX_DASHBOARD_RANGE_DAYS);

        Long appId = query.getAppId();
        Long modelId = query.getModelId();
        List<CostTrendVO> trend = fillMissingDates(
                baseMapper.selectTrend(startDate, endDate, appId, modelId), startDate, endDate);

        CostDashboardVO vo = new CostDashboardVO();
        // 总览由趋势各行累加得出，而不是再查一条 SUM：这样「总览 = 趋势之和」是构造性成立的，
        // 不会因为两条 SQL 的口径差异而对不上。
        vo.setOverview(summarize(trend));
        vo.setTrend(trend);
        vo.setByApp(baseMapper.selectAppBreakdown(startDate, endDate, appId, modelId));
        vo.setByModel(baseMapper.selectModelBreakdown(startDate, endDate, appId, modelId));
        return vo;
    }

    @Override
    public PageResult<CostCallLogVO> pageCallLogs(CostCallLogQuery query) {
        LocalDate startDate = query.getStartDate();
        LocalDate endDate = query.getEndDate();
        validateRange(startDate, endDate, MAX_CALL_LOG_RANGE_DAYS);

        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();
        if ((long) page * pageSize > MAX_OFFSET) {
            throw new CostException(CostErrorCode.PAGE_TOO_DEEP,
                    CostErrorCode.PAGE_TOO_DEEP.getMessage() + "（当前翻到第 " + page + " 页）");
        }

        // 半开区间 [startDate 00:00, endDate+1 00:00)，配合 llm_call_log 的 create_time 索引
        LocalDateTime startTime = startDate.atStartOfDay();
        LocalDateTime endTime = endDate.plusDays(1).atStartOfDay();

        IPage<CostCallLogVO> result = costCallLogMapper.selectCallLogPage(
                new Page<>(page, pageSize),
                startTime,
                endTime,
                query.getAppId(),
                query.getModelId(),
                StringUtils.hasText(query.getStatus()) ? query.getStatus() : null);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 校验时间范围：必填、起不晚于止、跨度不超上限 */
    static void validateRange(LocalDate startDate, LocalDate endDate, int maxRangeDays) {
        if (startDate == null || endDate == null) {
            throw new CostException(CostErrorCode.DATE_RANGE_REQUIRED);
        }
        if (startDate.isAfter(endDate)) {
            throw new CostException(CostErrorCode.INVALID_DATE_RANGE,
                    CostErrorCode.INVALID_DATE_RANGE.getMessage() + ": " + startDate + " > " + endDate);
        }
        long days = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        if (days > maxRangeDays) {
            throw new CostException(CostErrorCode.RANGE_TOO_LARGE,
                    CostErrorCode.RANGE_TOO_LARGE.getMessage() + "（上限 " + maxRangeDays + " 天，当前 " + days + " 天）");
        }
    }

    /**
     * 补齐区间内空缺的日期（补全 0 行，按日期升序）。
     *
     * <p>聚合表只存「有调用的日子」，直接返回会让「近 7 天」只回来 3 行，看起来像丢数据。</p>
     */
    static List<CostTrendVO> fillMissingDates(List<CostTrendVO> rows, LocalDate startDate, LocalDate endDate) {
        Map<LocalDate, CostTrendVO> byDate = new HashMap<>();
        for (CostTrendVO row : rows) {
            if (row.getStatDate() != null) {
                byDate.put(row.getStatDate(), row);
            }
        }
        List<CostTrendVO> filled = new ArrayList<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            filled.add(byDate.getOrDefault(date, CostTrendVO.zero(date)));
        }
        return filled;
    }

    /** 汇总趋势各行 → 总览（保证与趋势自洽） */
    static CostOverviewVO summarize(List<CostTrendVO> trend) {
        CostOverviewVO overview = CostOverviewVO.zero();
        long activeDays = 0;
        for (CostTrendVO row : trend) {
            overview.setTotalCost(overview.getTotalCost().add(nvl(row.getTotalCost())));
            overview.setPromptTokens(overview.getPromptTokens() + nvl(row.getPromptTokens()));
            overview.setCompletionTokens(overview.getCompletionTokens() + nvl(row.getCompletionTokens()));
            overview.setTotalTokens(overview.getTotalTokens() + nvl(row.getTotalTokens()));
            overview.setCallCount(overview.getCallCount() + nvl(row.getCallCount()));
            if (nvl(row.getCallCount()) > 0) {
                activeDays++;
            }
        }
        overview.setActiveDays(activeDays);
        return overview;
    }

    private static BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static long nvl(Long value) {
        return value == null ? 0L : value;
    }
}
