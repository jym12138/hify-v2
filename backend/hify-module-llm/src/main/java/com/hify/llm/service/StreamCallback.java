package com.hify.llm.service;

import com.hify.llm.dto.response.LlmUsage;

/**
 * 流式回调：由适配器逐 token 回调，调用方决定如何转发（如透传给前端 SSE）。
 *
 * <p>三个方法按序最多出现一次结束回调（onComplete / onError 二选一）。</p>
 */
public interface StreamCallback {

    /** 增量 token */
    void onToken(String deltaToken);

    /** 正常结束（携带 token 用量） */
    void onComplete(LlmUsage usage);

    /** 出错（连接失败 / 非 200 / 解析失败 / 中断等） */
    void onError(Throwable t);
}
