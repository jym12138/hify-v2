package com.hify.audit.controller;

import com.hify.audit.dto.request.LoginLogQuery;
import com.hify.audit.dto.request.OperationLogQuery;
import com.hify.audit.dto.response.LoginLogVO;
import com.hify.audit.dto.response.OperationLogVO;
import com.hify.audit.service.AuditLogService;
import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计日志查询接口：/api/v1/audit。
 *
 * <p>鉴权靠全局拦截器（WebMvcConfig 的 SaInterceptor），不加注解；
 * 按项目「权限从简」约定，所有登录用户可见（与 cost 模块一致）。</p>
 */
@RestController
@RequestMapping("/api/v1/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditLogService auditLogService;

    /**
     * 操作日志分页（强制时间范围，见 AuditLogServiceImpl 校验）。
     */
    @GetMapping("/operation-logs")
    public Result<PageResult<OperationLogVO>> operationLogs(OperationLogQuery query) {
        return Result.ok(auditLogService.pageOperationLogs(query));
    }

    /**
     * 登录日志分页（强制时间范围）。
     */
    @GetMapping("/login-logs")
    public Result<PageResult<LoginLogVO>> loginLogs(LoginLogQuery query) {
        return Result.ok(auditLogService.pageLoginLogs(query));
    }
}
