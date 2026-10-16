package com.hify.audit.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hify.audit.domain.AuditLoginLog;
import com.hify.audit.domain.AuditOperationLog;
import com.hify.audit.dto.request.LoginLogQuery;
import com.hify.audit.dto.request.OperationLogQuery;
import com.hify.audit.dto.response.LoginLogVO;
import com.hify.audit.dto.response.OperationLogVO;
import com.hify.audit.enums.AuditErrorCode;
import com.hify.audit.exception.AuditException;
import com.hify.audit.mapper.AuditLoginLogMapper;
import com.hify.audit.mapper.AuditOperationLogMapper;
import com.hify.audit.service.AuditLogService;
import com.hify.common.result.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 审计日志实现。
 *
 * <p>时间范围校验（必填 / 起止倒置 / 超上限）集中在此处而非 DTO 注解：
 * 「必须带时间范围」是本模块的业务规则（db-standards §3.2.5），且「起 ≤ 止」是跨字段约束。
 * 口径与 cost 模块一致。</p>
 */
@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    /** 查询跨度上限：审计表只增，限制跨度避免大范围 COUNT(*) */
    static final int MAX_RANGE_DAYS = 90;

    /** offset 深分页上限（db-standards §4.2） */
    static final int MAX_OFFSET = 1000;

    private final AuditOperationLogMapper operationLogMapper;
    private final AuditLoginLogMapper loginLogMapper;

    @Override
    public void recordOperation(AuditOperationLog log) {
        operationLogMapper.insert(log);
    }

    @Override
    public void recordLogin(AuditLoginLog log) {
        loginLogMapper.insert(log);
    }

    @Override
    public PageResult<OperationLogVO> pageOperationLogs(OperationLogQuery query) {
        Range range = validateRange(query.getStartDate(), query.getEndDate());
        Page<AuditOperationLog> page = pageOf(query.getPage(), query.getPageSize());

        LambdaQueryWrapper<AuditOperationLog> wrapper = new LambdaQueryWrapper<AuditOperationLog>()
                .ge(AuditOperationLog::getCreateTime, range.start())
                .lt(AuditOperationLog::getCreateTime, range.end())
                .eq(query.getUserId() != null, AuditOperationLog::getUserId, query.getUserId())
                .eq(StringUtils.hasText(query.getModule()), AuditOperationLog::getModule, query.getModule())
                .eq(StringUtils.hasText(query.getStatus()), AuditOperationLog::getStatus, query.getStatus())
                // 同毫秒记录按 id 决胜，保证分页稳定（db-standards §4.4）
                .orderByDesc(AuditOperationLog::getCreateTime)
                .orderByDesc(AuditOperationLog::getId);

        IPage<AuditOperationLog> result = operationLogMapper.selectPage(page, wrapper);
        List<OperationLogVO> records = result.getRecords().stream().map(this::toOperationVO).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public PageResult<LoginLogVO> pageLoginLogs(LoginLogQuery query) {
        Range range = validateRange(query.getStartDate(), query.getEndDate());
        Page<AuditLoginLog> page = pageOf(query.getPage(), query.getPageSize());

        LambdaQueryWrapper<AuditLoginLog> wrapper = new LambdaQueryWrapper<AuditLoginLog>()
                .ge(AuditLoginLog::getCreateTime, range.start())
                .lt(AuditLoginLog::getCreateTime, range.end())
                .like(StringUtils.hasText(query.getUsername()), AuditLoginLog::getUsername,
                        query.getUsername())
                .eq(StringUtils.hasText(query.getStatus()), AuditLoginLog::getStatus, query.getStatus())
                .orderByDesc(AuditLoginLog::getCreateTime)
                .orderByDesc(AuditLoginLog::getId);

        IPage<AuditLoginLog> result = loginLogMapper.selectPage(page, wrapper);
        List<LoginLogVO> records = result.getRecords().stream().map(this::toLoginVO).toList();
        return PageResult.of(records, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 半开区间 [startDate 00:00, endDate+1 00:00)，配合 create_time 索引 */
    private record Range(LocalDateTime start, LocalDateTime end) {
    }

    private Range validateRange(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new AuditException(AuditErrorCode.DATE_RANGE_REQUIRED);
        }
        if (startDate.isAfter(endDate)) {
            throw new AuditException(AuditErrorCode.INVALID_DATE_RANGE,
                    AuditErrorCode.INVALID_DATE_RANGE.getMessage() + ": " + startDate + " > " + endDate);
        }
        long days = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        if (days > MAX_RANGE_DAYS) {
            throw new AuditException(AuditErrorCode.RANGE_TOO_LARGE,
                    AuditErrorCode.RANGE_TOO_LARGE.getMessage() + "（上限 " + MAX_RANGE_DAYS + " 天，当前 " + days + " 天）");
        }
        return new Range(startDate.atStartOfDay(), endDate.plusDays(1).atStartOfDay());
    }

    private <T> Page<T> pageOf(Integer page, Integer pageSize) {
        int p = (page == null || page < 1) ? 1 : page;
        int ps = (pageSize == null || pageSize < 1) ? 20 : pageSize;
        if ((long) p * ps > MAX_OFFSET) {
            throw new AuditException(AuditErrorCode.PAGE_TOO_DEEP,
                    AuditErrorCode.PAGE_TOO_DEEP.getMessage() + "（当前翻到第 " + p + " 页）");
        }
        return new Page<>(p, ps);
    }

    private OperationLogVO toOperationVO(AuditOperationLog e) {
        OperationLogVO vo = new OperationLogVO();
        vo.setId(e.getId());
        vo.setUserId(e.getUserId());
        vo.setUsername(e.getUsername());
        vo.setModule(e.getModule());
        vo.setAction(e.getAction());
        vo.setMethod(e.getMethod());
        vo.setPath(e.getPath());
        vo.setParams(e.getParams());
        vo.setResult(e.getResult());
        vo.setStatus(e.getStatus());
        vo.setIp(e.getIp());
        vo.setUserAgent(e.getUserAgent());
        vo.setLatencyMs(e.getLatencyMs());
        vo.setTraceId(e.getTraceId());
        vo.setCreateTime(e.getCreateTime());
        return vo;
    }

    private LoginLogVO toLoginVO(AuditLoginLog e) {
        LoginLogVO vo = new LoginLogVO();
        vo.setId(e.getId());
        vo.setUserId(e.getUserId());
        vo.setUsername(e.getUsername());
        vo.setLoginType(e.getLoginType());
        vo.setStatus(e.getStatus());
        vo.setIp(e.getIp());
        vo.setUserAgent(e.getUserAgent());
        vo.setMessage(e.getMessage());
        vo.setCreateTime(e.getCreateTime());
        return vo;
    }
}
