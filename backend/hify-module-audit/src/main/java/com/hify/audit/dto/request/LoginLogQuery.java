package com.hify.audit.dto.request;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/**
 * 登录日志分页查询入参（时间范围必填，校验在 service）。
 */
@Data
public class LoginLogQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20） */
    private Integer pageSize = 20;

    /** 开始日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate startDate;

    /** 结束日期（含），格式 yyyy-MM-dd */
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate endDate;

    /** 用户名模糊过滤 */
    private String username;

    /** 状态过滤：SUCCESS / FAILED（不传 = 全部） */
    private String status;
}
