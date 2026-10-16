package com.hify.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.audit.domain.AuditOperationLog;

/**
 * audit_operation_log 只增 mapper。
 *
 * <p>只增表仍继承 BaseMapper（分页查询需要），但代码评审约定：本表禁止
 * update/delete 调用——与 db-standards §3.2.6「只增日志表不更新、不逻辑删除」一致。</p>
 */
public interface AuditOperationLogMapper extends BaseMapper<AuditOperationLog> {
}
