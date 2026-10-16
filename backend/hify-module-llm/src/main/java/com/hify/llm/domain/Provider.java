package com.hify.llm.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 模型提供商实体（表 llm_provider，只做 OpenAI 兼容协议，一个适配器覆盖 DeepSeek/通义/Moonshot/内部网关）。
 *
 * <p>api_key 为 AES-256-GCM 密文（AesSecretCipher），需还原后调用上游；
 * 展示只允许掩码（****后 4 位），严禁入日志。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("llm_provider")
public class Provider extends BaseEntity {

    /** 提供商名称（如 DeepSeek / 阿里百炼 / Moonshot） */
    private String name;

    /** 协议类型（存枚举 name）：固定 OPENAI_COMPATIBLE，预留扩展 */
    private String providerType;

    /** 接口地址（须含 /v1，如 https://api.deepseek.com/v1） */
    private String baseUrl;

    /** API Key（AES-256-GCM 密文，严禁明文落库/入日志） */
    private String apiKey;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;
}
