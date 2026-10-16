package com.hify.llm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建模型提供商入参。
 */
@Data
public class ProviderCreateRequest {

    /** 名称（如 DeepSeek / 阿里百炼 / Moonshot） */
    @NotBlank(message = "名称不能为空")
    @Size(max = 128, message = "名称最长 128 字符")
    private String name;

    /** 接口地址（须含 /v1，如 https://api.deepseek.com/v1） */
    @NotBlank(message = "接口地址不能为空")
    @Size(max = 512, message = "接口地址最长 512 字符")
    private String baseUrl;

    /** API Key（服务端 AES-256-GCM 加密落库，此后任何接口只回掩码） */
    @NotBlank(message = "API Key 不能为空")
    private String apiKey;
}
