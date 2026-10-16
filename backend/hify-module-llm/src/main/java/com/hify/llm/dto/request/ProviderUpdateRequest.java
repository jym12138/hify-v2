package com.hify.llm.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 更新模型提供商入参。
 */
@Data
public class ProviderUpdateRequest {

    /** 名称 */
    @NotBlank(message = "名称不能为空")
    @Size(max = 128, message = "名称最长 128 字符")
    private String name;

    /** 接口地址 */
    @NotBlank(message = "接口地址不能为空")
    @Size(max = 512, message = "接口地址最长 512 字符")
    private String baseUrl;

    /**
     * API Key：留空 = 不修改（沿用原密文）；传值则重新加密落库。
     */
    private String apiKey;
}
