package com.hify.cost.service.impl;

import com.hify.cost.dto.response.CostOverviewVO;
import com.hify.cost.dto.response.CostTrendVO;
import com.hify.cost.enums.CostErrorCode;
import com.hify.cost.exception.CostException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 成本查询里三段纯逻辑的单元测试：区间校验、趋势补空缺、总览汇总。
 * 都是静态方法，不需要 Spring 与数据库。
 */
class CostServiceImplTest {

    private static final int MAX_DAYS = CostServiceImpl.MAX_CALL_LOG_RANGE_DAYS;

    // ---------------- 区间校验 ----------------

    @Test
    @DisplayName("时间范围缺失时报 7003（日志查询禁止不带时间范围）")
    void rejectsMissingRange() {
        assertThatThrownBy(() -> CostServiceImpl.validateRange(null, LocalDate.of(2026, 10, 14), MAX_DAYS))
                .isInstanceOf(CostException.class)
                .hasFieldOrPropertyWithValue("errorCode", CostErrorCode.DATE_RANGE_REQUIRED.getCode());

        assertThatThrownBy(() -> CostServiceImpl.validateRange(LocalDate.of(2026, 10, 14), null, MAX_DAYS))
                .isInstanceOf(CostException.class)
                .hasFieldOrPropertyWithValue("errorCode", CostErrorCode.DATE_RANGE_REQUIRED.getCode());
    }

    @Test
    @DisplayName("起止倒置时报 7001")
    void rejectsReversedRange() {
        assertThatThrownBy(() -> CostServiceImpl.validateRange(
                LocalDate.of(2026, 10, 14), LocalDate.of(2026, 10, 1), MAX_DAYS))
                .isInstanceOf(CostException.class)
                .hasFieldOrPropertyWithValue("errorCode", CostErrorCode.INVALID_DATE_RANGE.getCode());
    }

    @Test
    @DisplayName("跨度超上限时报 7002，恰好等于上限则放行")
    void rejectsRangeOverLimit() {
        LocalDate start = LocalDate.of(2026, 1, 1);

        assertThatThrownBy(() -> CostServiceImpl.validateRange(start, start.plusDays(MAX_DAYS), MAX_DAYS))
                .isInstanceOf(CostException.class)
                .hasFieldOrPropertyWithValue("errorCode", CostErrorCode.RANGE_TOO_LARGE.getCode());

        // 两端都含，所以 MAX_DAYS 天 = start + (MAX_DAYS - 1)
        assertThatCode(() -> CostServiceImpl.validateRange(start, start.plusDays(MAX_DAYS - 1), MAX_DAYS))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("单日区间合法")
    void acceptsSingleDayRange() {
        LocalDate day = LocalDate.of(2026, 10, 14);
        assertThatCode(() -> CostServiceImpl.validateRange(day, day, MAX_DAYS)).doesNotThrowAnyException();
    }

    // ---------------- 趋势补空缺 ----------------

    @Test
    @DisplayName("区间内没有记录的日子补 0 行，且按日期升序")
    void fillsMissingDates() {
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 10, 4);
        // 只有 10-01 与 10-03 有数据
        List<CostTrendVO> rows = List.of(trend(LocalDate.of(2026, 10, 3), "2.5", 7L),
                trend(LocalDate.of(2026, 10, 1), "1.0", 3L));

        List<CostTrendVO> filled = CostServiceImpl.fillMissingDates(rows, start, end);

        assertThat(filled).extracting(CostTrendVO::getStatDate)
                .containsExactly(start, start.plusDays(1), start.plusDays(2), end);
        assertThat(filled.get(0).getTotalCost()).isEqualByComparingTo("1.0");
        assertThat(filled.get(0).getCallCount()).isEqualTo(3L);
        // 10-02 与 10-04 是补出来的空行
        assertThat(filled.get(1).getTotalCost()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(filled.get(1).getCallCount()).isZero();
        assertThat(filled.get(3).getTotalCost()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("全区间无数据时返回与区间等长的全 0 趋势")
    void fillsWholeEmptyRange() {
        LocalDate start = LocalDate.of(2026, 10, 1);
        List<CostTrendVO> filled = CostServiceImpl.fillMissingDates(List.of(), start, start.plusDays(2));

        assertThat(filled).hasSize(3);
        assertThat(filled).allSatisfy(row -> assertThat(row.getCallCount()).isZero());
    }

    // ---------------- 总览汇总 ----------------

    @Test
    @DisplayName("总览各项等于趋势各行之和，活跃天数只数有调用的日子")
    void summarizesTrend() {
        List<CostTrendVO> trend = List.of(
                trend(LocalDate.of(2026, 10, 1), "1.25", 10L),
                CostTrendVO.zero(LocalDate.of(2026, 10, 2)),
                trend(LocalDate.of(2026, 10, 3), "0.75", 5L));

        CostOverviewVO overview = CostServiceImpl.summarize(trend);

        // 10 次 + 0 次 + 5 次 = 15 次调用；prompt=2×calls、completion=calls、total=3×calls
        assertThat(overview.getTotalCost()).isEqualByComparingTo("2.00");
        assertThat(overview.getCallCount()).isEqualTo(15L);
        assertThat(overview.getPromptTokens()).isEqualTo(30L);
        assertThat(overview.getCompletionTokens()).isEqualTo(15L);
        assertThat(overview.getTotalTokens()).isEqualTo(45L);
        // 3 天里只有 2 天有调用
        assertThat(overview.getActiveDays()).isEqualTo(2L);
    }

    @Test
    @DisplayName("空趋势汇总成全 0 而不是 null")
    void summarizesEmptyTrend() {
        CostOverviewVO overview = CostServiceImpl.summarize(List.of());

        assertThat(overview.getTotalCost()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(overview.getCallCount()).isZero();
        assertThat(overview.getActiveDays()).isZero();
    }

    /** 造一行趋势：prompt=2×calls、completion=calls、total=3×calls，便于断言各项互不串味 */
    private static CostTrendVO trend(LocalDate statDate, String cost, long calls) {
        CostTrendVO vo = new CostTrendVO();
        vo.setStatDate(statDate);
        vo.setTotalCost(new BigDecimal(cost));
        vo.setCallCount(calls);
        vo.setPromptTokens(calls * 2);
        vo.setCompletionTokens(calls);
        vo.setTotalTokens(calls * 3);
        return vo;
    }
}
