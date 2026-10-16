package com.hify.audit.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 操作审计日志（表 audit_operation_log，只增：不更新、不逻辑删除，见 db-standards §3.2.6）。
 *
 * <p>刻意不继承 BaseEntity：该表无 deleted / update_time / 审计人列，
 * create_time 由切面在写入时显式赋值（原生 insert 不走 MyMetaObjectHandler）。</p>
 */
@Data
@TableName("audit_operation_log")
public class AuditOperationLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 操作人 id（未登录为 null，如登录失败） */
    private Long userId;

    /** 操作人用户名（登录时取自 sa-token Token-Session；失败时取自请求参数） */
    private String username;

    /** 模块名（@Log value 的 . 前缀：system / llm / knowledge / workflow / auth） */
    private String module;

    /** 动作（@Log value 全量，如 user.create） */
    private String action;

    /** HTTP 方法 */
    private String method;

    /** 请求路径 */
    private String path;

    /** 请求参数（脱敏后，截断存储） */
    private String params;

    /** 结果摘要（脱敏后截断；失败时为异常消息） */
    private String result;

    /** 状态：SUCCESS / FAILED */
    private String status;

    /** 来源 IP */
    private String ip;

    /** User-Agent */
    private String userAgent;

    /** 耗时毫秒 */
    private Integer latencyMs;

    /** 全链路 trace_id（与结构化日志同值） */
    private String traceId;

    /** 发生时间 */
    private LocalDateTime createTime;
}
