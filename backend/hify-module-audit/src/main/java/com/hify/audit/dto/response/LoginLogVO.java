package com.hify.audit.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 登录日志出参。
 */
@Data
public class LoginLogVO {

    /** 日志 id */
    private Long id;

    /** 用户 id（失败为 null） */
    private Long userId;

    /** 用户名 */
    private String username;

    /** 登录方式：PASSWORD / SSO */
    private String loginType;

    /** 状态：SUCCESS / FAILED */
    private String status;

    /** 来源 IP */
    private String ip;

    /** User-Agent */
    private String userAgent;

    /** 结果消息（失败原因） */
    private String message;

    /** 发生时间 */
    private LocalDateTime createTime;
}
