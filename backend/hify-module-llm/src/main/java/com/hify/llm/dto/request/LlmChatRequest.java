package com.hify.llm.dto.request;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * LLM 对话调用入参（OpenAI 兼容协议）。一个适配器覆盖 DeepSeek/通义/Moonshot/内部网关，
 * 差异仅 baseUrl / apiKey / model。
 */
@Data
@Builder
public class LlmChatRequest {

    /** 服务地址（如 https://api.deepseek.com/v1） */
    private String baseUrl;

    /** API Key */
    private String apiKey;

    /** 模型名（如 deepseek-chat） */
    private String model;

    /** 消息列表 */
    private List<LlmMessage> messages;

    /** 采样温度（可空，用提供商默认） */
    private Double temperature;

    /** 最大生成 token（可空） */
    private Integer maxTokens;
}
