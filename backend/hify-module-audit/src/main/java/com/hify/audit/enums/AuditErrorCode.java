package com.hify.audit.enums;

import lombok.Getter;

/**
 * 审计模块错误码（8000-8999 段，见 code-organization §8.5）。
 *
 * <p>查询类错误码与 cost 模块同构（7001-7004）：日志查询强制时间范围是 db-standards §3.2.5 硬规，
 * 各日志模块各自声明，口径一致。</p>
 */
@Getter
public enum AuditErrorCode {

    /** 开始日期晚于结束日期 */
    INVALID_DATE_RANGE(8001, "开始日期不能晚于结束日期"),

    /** 查询跨度超过上限（见 AuditLogServiceImpl） */
    RANGE_TOO_LARGE(8002, "查询时间跨度过大"),

    /**
     * 未指定时间范围。
     *
     * <p>db-standards §3.2.5 硬规：日志类查询禁止不带时间范围（否则退化成全表扫描）。
     * 本模块把这条规则做成显式错误码，而不是让它悄悄跑一次慢查询。</p>
     */
    DATE_RANGE_REQUIRED(8003, "必须指定查询时间范围"),

    /** offset 深分页（db-standards §4.2） */
    PAGE_TOO_DEEP(8004, "分页过深，请缩小时间范围后重试");

    private final int code;
    private final String message;

    AuditErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
