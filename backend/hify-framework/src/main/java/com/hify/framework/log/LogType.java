package com.hify.framework.log;

/**
 * 审计日志类型：决定切面把记录写入哪张表。
 */
public enum LogType {

    /** 操作日志 → audit_operation_log */
    OPERATION,

    /** 登录日志 → audit_login_log */
    LOGIN
}
