package com.hify.system.enums;

/**
 * API Key 状态枚举（存 name() 字符串）。
 */
public enum ApiKeyStatusEnum {

    /** 启用（可认证） */
    ENABLED,

    /** 停用（立即失效，认证缓存同步清除） */
    DISABLED
}
