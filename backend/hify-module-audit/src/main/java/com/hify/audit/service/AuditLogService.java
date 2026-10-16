package com.hify.audit.service;

import com.hify.audit.domain.AuditLoginLog;
import com.hify.audit.domain.AuditOperationLog;
import com.hify.audit.dto.request.LoginLogQuery;
import com.hify.audit.dto.request.OperationLogQuery;
import com.hify.audit.dto.response.LoginLogVO;
import com.hify.audit.dto.response.OperationLogVO;
import com.hify.common.result.PageResult;

/**
 * 审计日志：切面写入 + 分页查询。
 */
public interface AuditLogService {

    /** 落一条操作日志（AuditLogAspect 调用） */
    void recordOperation(AuditOperationLog log);

    /** 落一条登录日志（AuditLogAspect 调用） */
    void recordLogin(AuditLoginLog log);

    /** 操作日志分页查询（强制时间范围，db-standards §3.2.5） */
    PageResult<OperationLogVO> pageOperationLogs(OperationLogQuery query);

    /** 登录日志分页查询（强制时间范围） */
    PageResult<LoginLogVO> pageLoginLogs(LoginLogQuery query);
}
