package com.hify.llm.dto.response;

import lombok.Builder;
import lombok.Data;

/**
 * 非流式对话结果。
 */
@Data
@Builder
public class LlmChatResponse {

    /** 完整回答内容 */
    private String content;

    /** 结束原因（stop / length / ...） */
    private String finishReason;

    /** token 用量 */
    private LlmUsage usage;
}
