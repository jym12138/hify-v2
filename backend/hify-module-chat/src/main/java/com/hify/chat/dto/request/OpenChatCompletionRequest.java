package com.hify.chat.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 开放对话接口入参（OpenAI 兼容：POST /v1/open/chat/completions）。
 *
 * <p>「用哪个应用」由 API Key 归属决定（key → sys_api_key.app_id），所以 {@code model}
 * 只是兼容占位字段：调用方照 OpenAI 习惯填，本平台一律以应用绑定的模型为准。
 * 未知字段（top_p / stop / user 等）按 Spring Boot 默认忽略，不报错。</p>
 */
@Data
public class OpenChatCompletionRequest {

    /** 模型名（OpenAI 兼容占位：本平台以 API Key 归属应用绑定的模型为准，此值被忽略） */
    private String model;

    /** 消息列表（最后一条为本次提问；历史由调用方自带，服务端不落会话） */
    @NotEmpty(message = "messages 不能为空")
    @Valid
    private List<OpenChatMessage> messages;

    /** 是否流式返回（缺省 false，同 OpenAI 语义） */
    private Boolean stream;

    /** 采样温度（可空 = 用提供商默认） */
    private Double temperature;

    /** 最大生成 token（可空）；兼容 snake_case 与 camelCase 两种写法 */
    @JsonAlias("max_tokens")
    private Integer maxTokens;
}
