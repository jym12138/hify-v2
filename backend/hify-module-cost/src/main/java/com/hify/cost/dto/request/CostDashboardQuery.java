package com.hify.cost.dto.request;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 成本看板查询入参（总览 / 趋势 / 排行共用一组筛选）。
 *
 * <p>时间范围<b>必填</b>：不是格式校验，而是本模块的业务规则（见 {@code CostErrorCode#DATE_RANGE_REQUIRED}），
 * 所以校验放在 service 里统一做，DTO 上不加 jakarta 注解。</p>
 */
@Data
public class CostDashboardQuery {

    /** 开始日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate startDate;

    /** 结束日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate endDate;

    /** 按应用过滤（不传 = 全部） */
    private Long appId;

    /** 按模型过滤（不传 = 全部） */
    private Long modelId;
}
