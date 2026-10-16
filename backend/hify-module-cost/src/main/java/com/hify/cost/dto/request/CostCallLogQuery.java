package com.hify.cost.dto.request;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * LLM 调用明细分页查询入参。
 *
 * <p>时间范围必填（db-standards §3.2.5：日志查询禁止不带时间范围），校验在 service 里做。</p>
 */
@Data
public class CostCallLogQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，上限 100 由分页插件 maxLimit 兜底） */
    private Integer pageSize = 20;

    /** 开始日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate startDate;

    /** 结束日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate endDate;

    /** 按应用过滤（不传 = 全部，含未归属） */
    private Long appId;

    /** 按模型过滤（不传 = 全部） */
    private Long modelId;

    /** 状态过滤：SUCCESS / FAILED / TIMEOUT（不传 = 全部） */
    private String status;
}
