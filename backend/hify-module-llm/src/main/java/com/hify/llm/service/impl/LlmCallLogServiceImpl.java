package com.hify.llm.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.framework.log.TraceIdFilter;
import com.hify.llm.domain.LlmCallLog;
import com.hify.llm.dto.request.LlmCallLogRequest;
import com.hify.llm.mapper.LlmCallLogMapper;
import com.hify.llm.service.LlmCallLogService;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 调用日志实现：只增，价格快照随调用写入；trace_id 从 MDC 继承（异步线程已由 MdcTaskDecorator 传播）。
 */
@Slf4j
@Service
public class LlmCallLogServiceImpl extends ServiceImpl<LlmCallLogMapper, LlmCallLog> implements LlmCallLogService {

    @Override
    @Async("asyncExecutor")
    public void record(LlmCallLogRequest request) {
        LlmCallLog entity = new LlmCallLog();
        entity.setAppId(request.getAppId());
        entity.setProviderId(request.getProviderId());
        entity.setModelId(request.getModelId());
        entity.setModelName(request.getModelName());
        entity.setPromptTokens(request.getPromptTokens() == null ? 0L : request.getPromptTokens());
        entity.setCompletionTokens(request.getCompletionTokens() == null ? 0L : request.getCompletionTokens());
        entity.setTotalTokens(entity.getPromptTokens() + entity.getCompletionTokens());
        entity.setInputUnitPrice(request.getInputUnitPrice());
        entity.setOutputUnitPrice(request.getOutputUnitPrice());
        entity.setTotalCost(calcCost(entity));
        entity.setStatus(request.getStatus());
        entity.setErrorMsg(truncate(request.getErrorMsg(), 2000));
        entity.setLatencyMs(request.getLatencyMs());
        entity.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        entity.setCreateTime(LocalDateTime.now());
        save(entity);
    }

    /** 成本 = 输入单价×prompt + 输出单价×completion（单价缺失按 0 计） */
    private BigDecimal calcCost(LlmCallLog entity) {
        BigDecimal cost = BigDecimal.ZERO;
        if (entity.getInputUnitPrice() != null) {
            cost = cost.add(entity.getInputUnitPrice()
                    .multiply(BigDecimal.valueOf(entity.getPromptTokens())));
        }
        if (entity.getOutputUnitPrice() != null) {
            cost = cost.add(entity.getOutputUnitPrice()
                    .multiply(BigDecimal.valueOf(entity.getCompletionTokens())));
        }
        return cost;
    }

    private String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max);
    }
}
