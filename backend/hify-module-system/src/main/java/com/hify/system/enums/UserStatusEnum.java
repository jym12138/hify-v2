package com.hify.system.enums;

/**
 * 用户状态：ENABLED 启用 / DISABLED 禁用。
 *
 * <p>存库用 {@code name()} 字符串；对外（UserVO.enabled）映射为布尔，映射在 service 层完成。</p>
 */
public enum UserStatusEnum {
    ENABLED, DISABLED;
}
