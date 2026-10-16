package com.hify.system.enums;

import lombok.Getter;

/**
 * 系统模块错误码（2000-2999 段，见 code-organization §8.5）。
 */
@Getter
public enum SystemErrorCode {

    /** 用户名已存在 */
    USERNAME_EXISTS(2001, "用户名已存在"),

    /** 用户不存在 */
    USER_NOT_FOUND(2002, "用户不存在"),

    /** 不能删除当前登录用户 */
    CANNOT_DELETE_SELF(2003, "不能删除当前登录用户"),

    /** 不能删除最后一个管理员 */
    CANNOT_DELETE_LAST_ADMIN(2004, "不能删除最后一个管理员"),

    /** 用户名或密码错误 */
    LOGIN_FAILED(2005, "用户名或密码错误"),

    /** 账号已禁用 */
    USER_DISABLED(2006, "账号已禁用"),

    /** 原密码错误 */
    OLD_PASSWORD_WRONG(2007, "原密码错误"),

    /** API Key 不存在 */
    API_KEY_NOT_FOUND(2011, "API Key 不存在"),

    /** API Key 已停用（管理端/日志用；对外认证统一返回 1005，不区分原因防枚举探测） */
    API_KEY_DISABLED(2012, "API Key 已停用"),

    /** API Key 已过期（同上，对外统一 1005） */
    API_KEY_EXPIRED(2013, "API Key 已过期"),

    /** 应用编码已存在 */
    APP_CODE_EXISTS(2015, "应用编码已存在"),

    /** 应用不存在 */
    APP_NOT_FOUND(2016, "应用不存在"),

    /** 绑定的模型不存在、已停用或类型不符 */
    APP_MODEL_INVALID(2017, "绑定的模型不存在、已停用或类型不符"),

    /** 应用类型非法（仅支持 CHAT / WORKFLOW） */
    APP_TYPE_INVALID(2018, "应用类型非法");

    private final int code;
    private final String message;

    SystemErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
