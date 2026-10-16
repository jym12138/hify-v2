package com.hify.mcp.enums;

/**
 * MCP 工具清单同步结果（记录在 mcp_server.last_sync_status，供管理页直接展示）。
 */
public enum McpSyncStatusEnum {

    /** 同步成功 */
    SUCCESS,

    /** 同步失败（原因见 last_sync_error） */
    FAILED
}
