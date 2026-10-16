package com.hify.mcp.enums;

/**
 * MCP 服务器状态。停用后其下所有工具都不可被工作流调用（报 9002）。
 */
public enum McpServerStatusEnum {

    /** 启用 */
    ENABLED,

    /** 停用 */
    DISABLED;

    /** 解析枚举名（忽略大小写与首尾空白）；无法识别返回 null，由调用方兜底 */
    public static McpServerStatusEnum of(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (McpServerStatusEnum value : values()) {
            if (value.name().equalsIgnoreCase(name.trim())) {
                return value;
            }
        }
        return null;
    }
}
