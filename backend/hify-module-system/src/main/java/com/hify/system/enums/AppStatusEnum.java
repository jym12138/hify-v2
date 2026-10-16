package com.hify.system.enums;

/**
 * 应用状态枚举（存 name() 字符串）。
 */
public enum AppStatusEnum {

    /** 启用（可对话 / 可被开放接口调用） */
    ENABLED,

    /** 停用（对话与开放接口均拒绝） */
    DISABLED
}
