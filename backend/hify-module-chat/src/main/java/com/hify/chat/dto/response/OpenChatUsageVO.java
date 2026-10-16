package com.hify.chat.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 开放接口 token 用量（OpenAI 兼容 usage）。
 *
 * <p>三个字段刻意用 Integer 而非 Long：全局 Jackson 把 Long 序列化成字符串
 * （见 {@code JacksonConfig}），会破坏 OpenAI 客户端的数值解析。</p>
 */
@Data
public class OpenChatUsageVO {

    @JsonProperty("prompt_tokens")
    private Integer promptTokens;

    @JsonProperty("completion_tokens")
    private Integer completionTokens;

    @JsonProperty("total_tokens")
    private Integer totalTokens;
}
