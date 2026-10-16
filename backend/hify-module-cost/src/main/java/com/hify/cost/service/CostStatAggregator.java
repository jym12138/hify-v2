package com.hify.cost.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.hify.cost.domain.CostUsageStat;
import com.hify.cost.mapper.CostCallLogMapper;
import com.hify.cost.mapper.CostUsageStatMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 成本预聚合：把 {@code llm_call_log} 按「日期 + 应用 + 模型」归并进 {@code cost_usage_stat}。
 *
 * <p>调度入口是 {@link CostStatScheduler}——刻意分成两个 bean：{@code @Scheduled} 方法里
 * 直接调本类的 {@code this.aggregateRecent()} 会绕过 Spring 代理，让下面的
 * {@code @Transactional} 静默失效（分片之间失去原子性，前一批成功、后一批失败会留下半截结果）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CostStatAggregator {

    /** 单条 INSERT 的行数上限（首次全量回填时组合数可能上千，db-standards §6.4.3） */
    static final int BATCH_SIZE = 500;

    /**
     * 窗口起点往回多算的天数。
     *
     * <p>{@code LlmCallLogServiceImpl.record} 是 {@code @Async} 落库，调用完成与写库之间可能有延迟，
     * 跨零点时就落到「昨天」那一格。重叠 2 天把这个缝隙盖住。</p>
     */
    static final int WINDOW_OVERLAP_DAYS = 2;

    private final CostUsageStatMapper costUsageStatMapper;
    private final CostCallLogMapper costCallLogMapper;

    /**
     * 重算「最近一段」窗口（幂等，可重复执行）。
     *
     * <p>窗口起点不写死 {@code today - 2}，而是取聚合表已有数据的最后一天再往前推
     * （见 {@link #resolveWindowStart}）：停机 10 天后再启动，写死的窗口会让中间 8 天永久缺失，
     * 这样取则自然补齐。表为空时退化成全量回填，所以不需要额外的启动回填钩子。</p>
     *
     * @return 写入（含覆盖）的行数
     */
    @Transactional(rollbackFor = Exception.class)
    public int aggregateRecent() {
        LocalDate today = LocalDate.now();
        LocalDate startDate = resolveWindowStart(
                costUsageStatMapper.selectMaxStatDate(),
                costCallLogMapper.selectEarliestDate());
        if (startDate == null) {
            log.debug("llm_call_log 尚无记录，跳过成本预聚合");
            return 0;
        }
        if (startDate.isAfter(today)) {
            startDate = today;
        }
        return aggregate(startDate, today);
    }

    /**
     * 归并并写入 {@code [startDate, endDate]}（两端都含）的聚合结果。
     *
     * <p>包级可见是为了让单测能直接调（不经过 {@code @Scheduled}）。</p>
     */
    int aggregate(LocalDate startDate, LocalDate endDate) {
        LocalDateTime from = startDate.atStartOfDay();
        LocalDateTime to = endDate.plusDays(1).atStartOfDay();

        List<CostUsageStat> rows = costCallLogMapper.aggregateByDateAppModel(from, to);
        if (rows.isEmpty()) {
            log.debug("区间 {} ~ {} 无调用记录，无需写入聚合表", startDate, endDate);
            return 0;
        }

        // 自定义 XML 不走 MyBatis-Plus 的公共字段自动填充，这里显式补齐
        LocalDateTime now = LocalDateTime.now();
        for (CostUsageStat row : rows) {
            row.setId(IdWorker.getId());
            row.setCreateTime(now);
            row.setUpdateTime(now);
        }

        int affected = 0;
        for (int i = 0; i < rows.size(); i += BATCH_SIZE) {
            List<CostUsageStat> batch = rows.subList(i, Math.min(i + BATCH_SIZE, rows.size()));
            affected += costUsageStatMapper.upsertBatch(batch);
        }
        log.info("成本预聚合完成: 区间 {} ~ {}, 归并组合 {} 个, 写入 {} 行",
                startDate, endDate, rows.size(), affected);
        return affected;
    }

    /**
     * 推算本次重算的窗口起点。
     *
     * @param lastStatDate    聚合表已有数据的最后一天；表空为 null
     * @param earliestLogDate 源表最早的调用日期；表空为 null
     * @return 窗口起点；两个入参都为 null 时返回 null（无事可做）
     */
    static LocalDate resolveWindowStart(LocalDate lastStatDate, LocalDate earliestLogDate) {
        if (lastStatDate != null) {
            return lastStatDate.minusDays(WINDOW_OVERLAP_DAYS);
        }
        return earliestLogDate;
    }
}
