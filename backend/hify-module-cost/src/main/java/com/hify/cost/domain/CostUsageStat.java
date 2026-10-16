package com.hify.cost.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 用量成本按天预聚合（表 cost_usage_stat）。
 *
 * <p>数据来自 {@code llm_call_log} 的按天归并，由 {@code CostStatAggregator} 每 10 分钟重算一个
 * 短窗口写入。db-standards §3.2.4 要求「成本查询永远走聚合表，不实时扫明细」，本表就是那个聚合表。</p>
 *
 * <p>唯一键 {@code uk_cost_usage_stat (stat_date, app_id, model_id)}，重建走
 * {@code INSERT ... ON CONFLICT DO UPDATE}（幂等，可重复执行）。</p>
 *
 * <p>口径提醒：{@code callCount} 是<b>调用次数</b>而非成功次数——失败的调用同样计入，
 * 只是它们的 token 与成本为 0。表里没有 status 维度，所以做不出成功率。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cost_usage_stat")
public class CostUsageStat extends BaseEntity {

    /** 统计日期（按 create_time 的日期切分，JVM 默认时区） */
    private LocalDate statDate;

    /** 归属应用 id；0 表示未归属（工作流/后台调用，app_id 为空的哨兵值） */
    private Long appId;

    /** 模型 id；0 表示未知模型 */
    private Long modelId;

    /** 提示 token 合计 */
    private Long promptTokens;

    /** 补全 token 合计 */
    private Long completionTokens;

    /** 总 token 合计 */
    private Long totalTokens;

    /** 成本合计（元，numeric(16,6)） */
    private BigDecimal totalCost;

    /** 调用次数（含 FAILED / TIMEOUT） */
    private Integer callCount;
}
