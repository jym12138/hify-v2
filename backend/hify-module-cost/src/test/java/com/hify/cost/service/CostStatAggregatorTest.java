package com.hify.cost.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 预聚合窗口起点推算的单元测试。
 *
 * <p>这是「停机后重启不会永久丢数据」的关键：起点取聚合表已有数据的最后一天再往前推，
 * 而不是写死 {@code today - 2}。</p>
 */
class CostStatAggregatorTest {

    @Test
    @DisplayName("聚合表为空时退化成全量回填：起点取源表最早调用日期")
    void usesEarliestLogDateWhenStatTableEmpty() {
        LocalDate earliest = LocalDate.of(2026, 3, 1);

        assertThat(CostStatAggregator.resolveWindowStart(null, earliest)).isEqualTo(earliest);
    }

    @Test
    @DisplayName("聚合表非空时从最后一天往回推重叠天数（覆盖跨零点迟到的异步落库）")
    void rewindsFromLastStatDate() {
        LocalDate lastStat = LocalDate.of(2026, 10, 10);

        assertThat(CostStatAggregator.resolveWindowStart(lastStat, LocalDate.of(2026, 3, 1)))
                .isEqualTo(lastStat.minusDays(CostStatAggregator.WINDOW_OVERLAP_DAYS));
    }

    @Test
    @DisplayName("停机 10 天后重启，窗口从断点续上而不是只看今天")
    void catchesUpAfterLongDowntime() {
        // 聚合表最后一天是 10-01，源表最早是 3-01 —— 起点必须是 9-29，中间的 10-02~10-11 才会被补齐
        LocalDate start = CostStatAggregator.resolveWindowStart(
                LocalDate.of(2026, 10, 1), LocalDate.of(2026, 3, 1));

        assertThat(start).isEqualTo(LocalDate.of(2026, 9, 29));
        assertThat(start).isBefore(LocalDate.of(2026, 10, 1));
    }

    @Test
    @DisplayName("两张表都为空时无事可做，返回 null")
    void returnsNullWhenNothingToAggregate() {
        assertThat(CostStatAggregator.resolveWindowStart(null, null)).isNull();
    }
}
