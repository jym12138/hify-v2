package com.hify.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.audit.domain.AuditLoginLog;

/**
 * audit_login_log 只增 mapper，约束同 {@link AuditOperationLogMapper}。
 */
public interface AuditLoginLogMapper extends BaseMapper<AuditLoginLog> {
}
