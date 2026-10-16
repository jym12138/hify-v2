package com.hify.mcp.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * MCP 服务器出参。
 *
 * <p><b>绝不回传 authHeaderValue</b>（明文或密文都不行），只回 {@code hasAuth} 布尔与
 * {@code authHeaderName}（头名不是秘密，要显示出来让人确认配的是 X-Api-Key 还是 Authorization）。</p>
 */
@Data
public class McpServerVO {

    /** 服务器 id */
    private Long id;

    /** 名称 */
    private String name;

    /** 用途说明 */
    private String description;

    /** 端点地址 */
    private String endpointUrl;

    /** 传输方式：STREAMABLE_HTTP / HTTP_SSE */
    private String transport;

    /** 协议版本 */
    private String protocolVersion;

    /** 认证方式：NONE / HEADER */
    private String authType;

    /** 认证头名称 */
    private String authHeaderName;

    /** 是否已配置认证值（只回布尔，不回值） */
    private Boolean hasAuth;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 上次同步时间 */
    private LocalDateTime lastSyncTime;

    /** 上次同步结果：SUCCESS / FAILED */
    private String lastSyncStatus;

    /** 上次同步失败原因 */
    private String lastSyncError;

    /** 已缓存的工具总数 */
    private Long toolCount;

    /** 其中处于启用状态、可被画布选中的工具数 */
    private Long enabledToolCount;

    /** 创建时间 */
    private LocalDateTime createTime;
}
