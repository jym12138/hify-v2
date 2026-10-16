package com.hify.cost.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.cost.domain.CostUsageStat;
import com.hify.cost.dto.response.CostAppStatVO;
import com.hify.cost.dto.response.CostModelStatVO;
import com.hify.cost.dto.response.CostTrendVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * 预聚合表 {@code cost_usage_stat} 的读写。
 *
 * <p>聚合读 SQL 走 XML 而不是 {@code QueryWrapper.select("sum(...)")}：PG 的 {@code sum(bigint)}
 * 返回 numeric，用 Map 接要手工判类型（knowledge 的 count 归并就有这段转型代码）；
 * 声明 {@code resultType} 交给 MyBatis 的 TypeHandler 转更稳，读起来也直白。</p>
 */
public interface CostUsageStatMapper extends BaseMapper<CostUsageStat> {

    /**
     * 批量写入归并行（单条多值 INSERT + {@code ON CONFLICT DO UPDATE}）。
     *
     * <p>幂等：同一 (stat_date, app_id, model_id) 重复执行只会覆盖，不会撞唯一键、不会翻倍。
     * 这是「窗口可重叠、任务可重跑」的前提。</p>
     *
     * @param rows 非空列表；调用方需自行分批（每批 ≤ 500）并补齐 id / createTime / updateTime
     */
    int upsertBatch(@Param("rows") List<CostUsageStat> rows);

    /** 聚合表里已有数据的最后一天；表为空时返回 null */
    LocalDate selectMaxStatDate();

    /** 每日趋势（按日期升序；区间内无数据的日子由 service 补 0 行） */
    List<CostTrendVO> selectTrend(@Param("startDate") LocalDate startDate,
                                  @Param("endDate") LocalDate endDate,
                                  @Param("appId") Long appId,
                                  @Param("modelId") Long modelId);

    /** 按应用排行（成本降序） */
    List<CostAppStatVO> selectAppBreakdown(@Param("startDate") LocalDate startDate,
                                           @Param("endDate") LocalDate endDate,
                                           @Param("appId") Long appId,
                                           @Param("modelId") Long modelId);

    /** 按模型排行（成本降序） */
    List<CostModelStatVO> selectModelBreakdown(@Param("startDate") LocalDate startDate,
                                               @Param("endDate") LocalDate endDate,
                                               @Param("appId") Long appId,
                                               @Param("modelId") Long modelId);
}
