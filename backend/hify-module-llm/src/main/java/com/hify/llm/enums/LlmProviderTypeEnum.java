package com.hify.llm.enums;

/**
 * 提供商协议类型枚举（存 name() 字符串）。
 *
 * <p>架构决策只支持 OpenAI 兼容协议（CLAUDE.md 原则 4）：一个适配器覆盖
 * DeepSeek/通义/Moonshot/内部网关，差异仅 baseUrl / apiKey / modelName。
 * 本枚举单值预留，将来若要接非兼容协议需先过架构评审。</p>
 */
public enum LlmProviderTypeEnum {

    /** OpenAI 兼容协议（唯一支持类型） */
    OPENAI_COMPATIBLE
}
