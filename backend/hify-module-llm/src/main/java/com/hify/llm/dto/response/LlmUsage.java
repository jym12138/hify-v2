package com.hify.llm.dto.response;

import lombok.Data;

/**
 * token 用量（prompt / completion / total）。
 *
 * <p>字段默认 0，提供商未返回时保持 0，调用方据此写 llm_call_log 成本快照。</p>
 */
@Data
public class LlmUsage {

    /** 输入 token 数 */
    private Long promptTokens = 0L;

    /** 输出 token 数 */
    private Long completionTokens = 0L;

    /** 总 token 数 */
    private Long totalTokens = 0L;
}
