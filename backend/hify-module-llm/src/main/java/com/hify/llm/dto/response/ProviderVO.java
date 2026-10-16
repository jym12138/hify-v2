package com.hify.llm.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 模型提供商出参。
 *
 * <p>apiKey 永不回显明文/密文，只回掩码 keyHint（****后 4 位）。</p>
 */
@Data
public class ProviderVO {

    /** 提供商 id */
    private Long id;

    /** 名称 */
    private String name;

    /** 协议类型（固定 OPENAI_COMPATIBLE） */
    private String providerType;

    /** 接口地址 */
    private String baseUrl;

    /** Key 掩码（****后 4 位；未配置过 Key 为空串） */
    private String keyHint;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 名下模型数量 */
    private Long modelCount;

    /** 创建时间 */
    private LocalDateTime createTime;
}
