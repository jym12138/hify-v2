package com.hify.llm.service;

import com.hify.llm.dto.request.LlmCallLogRequest;

/**
 * LLM 调用日志：调用当下写入价格快照（只增），cost 模块只读聚合。
 * chat / workflow 等调用方在每次 LLM 调用结束（成功/失败）时调用。
 */
public interface LlmCallLogService {

    /** 记录一次调用（总成本 = 输入单价×promptTokens + 输出单价×completionTokens，自动计算） */
    void record(LlmCallLogRequest request);
}
