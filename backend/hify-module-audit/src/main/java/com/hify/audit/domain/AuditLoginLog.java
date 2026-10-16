package com.hify.audit.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 登录日志（表 audit_login_log，只增，与 {@link AuditOperationLog} 同约束）。
 */
@Data
@TableName("audit_login_log")
public class AuditLoginLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 用户 id（登录失败为 null） */
    private Long userId;

    /** 用户名（失败时也尽力从请求参数回显，便于排查爆破尝试） */
    private String username;

    /** 登录方式：PASSWORD / SSO（SSO 为 P1，当前恒 PASSWORD） */
    private String loginType;

    /** 状态：SUCCESS / FAILED */
    private String status;

    /** 来源 IP */
    private String ip;

    /** User-Agent */
    private String userAgent;

    /** 结果消息（成功为 null；失败为异常消息，如「用户名或密码错误」） */
    private String message;

    /** 发生时间 */
    private LocalDateTime createTime;
}
