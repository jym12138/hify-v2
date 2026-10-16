package com.hify.audit.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志出参。
 */
@Data
public class OperationLogVO {

    /** 日志 id */
    private Long id;

    /** 操作人 id（未登录为 null） */
    private Long userId;

    /** 操作人用户名 */
    private String username;

    /** 模块名 */
    private String module;

    /** 动作（如 user.create） */
    private String action;

    /** HTTP 方法 */
    private String method;

    /** 请求路径 */
    private String path;

    /** 请求参数（脱敏后） */
    private String params;

    /** 结果摘要（失败为异常消息） */
    private String result;

    /** 状态：SUCCESS / FAILED */
    private String status;

    /** 来源 IP */
    private String ip;

    /** User-Agent */
    private String userAgent;

    /** 耗时毫秒 */
    private Integer latencyMs;

    /** trace_id */
    private String traceId;

    /** 发生时间 */
    private LocalDateTime createTime;
}
