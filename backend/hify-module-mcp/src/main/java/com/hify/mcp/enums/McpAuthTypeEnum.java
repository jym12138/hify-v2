package com.hify.mcp.enums;

/**
 * MCP 服务器的认证方式。
 *
 * <p>本期只支持静态请求头（如 {@code Authorization: Bearer xxx}、{@code X-Api-Key: xxx}）。
 * OAuth 2.1 动态注册/授权码流程留待后续。</p>
 */
public enum McpAuthTypeEnum {

    /** 无认证 */
    NONE,

    /** 固定请求头：由 authHeaderName + authHeaderValue 组成一个请求头 */
    HEADER;

    /** 解析枚举名（忽略大小写与首尾空白）；无法识别返回 null，由调用方兜底 */
    public static McpAuthTypeEnum of(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (McpAuthTypeEnum value : values()) {
            if (value.name().equalsIgnoreCase(name.trim())) {
                return value;
            }
        }
        return null;
    }
}
