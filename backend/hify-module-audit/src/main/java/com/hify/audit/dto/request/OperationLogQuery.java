package com.hify.audit.dto.request;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 操作日志分页查询入参。
 *
 * <p>时间范围必填（db-standards §3.2.5：日志查询禁止不带时间范围），校验在 service 里做。</p>
 */
@Data
public class OperationLogQuery {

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

    /** 按操作人过滤 */
    private Long userId;

    /** 按模块过滤：system / llm / knowledge / workflow / auth */
    private String module;

    /** 状态过滤：SUCCESS / FAILED（不传 = 全部） */
    private String status;
}
