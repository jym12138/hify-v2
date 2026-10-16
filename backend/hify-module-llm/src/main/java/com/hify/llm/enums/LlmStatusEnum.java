package com.hify.llm.enums;

/**
 * llm 模块通用状态枚举（存 name() 字符串）：提供商 / 模型共用。
 */
public enum LlmStatusEnum {

    /** 启用 */
    ENABLED,

    /** 停用（不再出现在可选下拉中，已有调用报业务异常） */
    DISABLED
}
