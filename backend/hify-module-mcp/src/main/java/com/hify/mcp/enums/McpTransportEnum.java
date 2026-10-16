package com.hify.mcp.enums;

/**
 * MCP 传输方式。
 *
 * <p>只支持远程 HTTP：stdio 需要在本平台部署机装 node/python 并做子进程生命周期管理，
 * 且「可配置命令」等于把 RCE 能力开放给配置者，本期不做。</p>
 */
public enum McpTransportEnum {

    /** Streamable HTTP（协议 2025-03-26 起）：单端点同时支持 POST 与 GET */
    STREAMABLE_HTTP,

    /** 老版 HTTP+SSE（协议 2024-11-05）：先 GET 建流、从 endpoint 事件拿到 POST 地址 */
    HTTP_SSE;

    /**
     * 解析枚举名（忽略大小写与首尾空白）。
     *
     * <p>null / 空白 / 无法识别一律返回 null，由调用方决定兜底值——比在这里内置一个默认值安全：
     * 调用方要能区分「没传」和「传了个不认识的值」。</p>
     */
    public static McpTransportEnum of(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (McpTransportEnum value : values()) {
            if (value.name().equalsIgnoreCase(name.trim())) {
                return value;
            }
        }
        return null;
    }
}
