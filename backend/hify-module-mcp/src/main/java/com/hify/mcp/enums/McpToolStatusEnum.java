package com.hify.mcp.enums;

/**
 * 单个 MCP 工具的状态。
 *
 * <p>服务器可能暴露几十个工具，其中一部分（删库、发通知之类）不该出现在画布上。
 * 管理员可逐个屏蔽；被屏蔽的工具调用时报 9010。同步工具清单时<b>不会</b>覆盖这个状态。</p>
 */
public enum McpToolStatusEnum {

    /** 启用（可被工作流节点选中） */
    ENABLED,

    /** 已屏蔽 */
    DISABLED;

    /** 解析枚举名（忽略大小写与首尾空白）；无法识别返回 null，由调用方兜底 */
    public static McpToolStatusEnum of(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (McpToolStatusEnum value : values()) {
            if (value.name().equalsIgnoreCase(name.trim())) {
                return value;
            }
        }
        return null;
    }
}
