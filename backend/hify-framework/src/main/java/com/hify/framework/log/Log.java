package com.hify.framework.log;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 审计打点注解：打在 Controller 的写操作方法上，由 hify-module-audit 的切面代理记录。
 *
 * <p>注解本体放 framework 而非 audit——system / llm / knowledge / workflow 等叶子模块
 * 只依赖 framework 即可获得注解，audit 模块通过切点 {@code @annotation(Log)} 反向代理，
 * 避免「被审计方依赖审计方」的模块环（业务模块间不允许平级依赖，见 CLAUDE.md）。</p>
 *
 * <p>用法：{@code @Log("user.create")}；value 为 "module.action" 格式，module 取第一个
 * {@code .} 前缀（落 {@code audit_operation_log.module} 列），action 记全量。
 * 登录类方法用 {@code @Log(value = "auth.login", type = LogType.LOGIN)}，落 {@code audit_login_log}。</p>
 *
 * <p>只打在写操作（POST/PUT/DELETE）上，GET 查询不产生审计行；
 * 切面语义见 hify-module-audit 的 AuditLogAspect（同步写、失败不影响业务、参数脱敏）。</p>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Log {

    /**
     * 动作标识，"module.action" 格式，如 "user.create"、"llm.model.update"、"auth.login"。
     */
    String value();

    /**
     * 日志类型：{@link LogType#OPERATION} 落 audit_operation_log（默认），
     * {@link LogType#LOGIN} 落 audit_login_log（登录/登出）。
     */
    LogType type() default LogType.OPERATION;
}
