package com.hify.llm.enums;

import lombok.Getter;

/**
 * 模型接入错误码（3000-3999 段，见 code-organization §8.5）。
 */
@Getter
public enum LlmErrorCode {

    /** 连接失败 */
    CONNECTION_ERROR(3001, "模型连接失败"),

    /** 模型接口返回非 200 */
    HTTP_ERROR(3002, "模型接口返回错误"),

    /** 调用超时 */
    TIMEOUT(3003, "模型调用超时"),

    /** 响应解析失败 */
    RESPONSE_PARSE_ERROR(3004, "模型响应解析失败"),

    /** 流式输出中断 */
    STREAM_INTERRUPTED(3005, "模型流式输出中断"),

    /** 模型提供商不存在 */
    PROVIDER_NOT_FOUND(3011, "模型提供商不存在"),

    /** 模型不存在 */
    MODEL_NOT_FOUND(3012, "模型不存在"),

    /** 提供商下仍存在模型，不允许删除 */
    PROVIDER_HAS_MODELS(3013, "提供商下存在模型，请先删除其下所有模型"),

    /** 模型类型不符（如对对话应用绑定了 EMBEDDING 模型） */
    MODEL_TYPE_INVALID(3014, "模型类型不符，仅支持对话（CHAT）模型");

    private final int code;
    private final String message;

    LlmErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
