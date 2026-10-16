package com.hify.mcp.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * MCP 服务器配置实体（表 mcp_server）。
 *
 * <p>{@code authHeaderValue} 为 AES-256-GCM 密文（{@code AesSecretCipher}），与
 * {@code llm_provider.api_key} 同规矩：需要发起调用时解密还原，出参<b>只回 hasAuth 布尔</b>，
 * 严禁明文/密文回传前端，也严禁入日志。</p>
 *
 * <p>{@code lastSync*} 三列是同步工具清单的结果留痕，供管理页直接展示「上次同步什么时候、成功没有」，
 * 免得失败原因只存在于服务端日志里。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mcp_server")
public class McpServer extends BaseEntity {

    /** 服务器名称（全局唯一，deleted = 0 范围内） */
    private String name;

    /** 用途说明 */
    private String description;

    /** MCP 端点地址（Streamable HTTP 下 POST 与 GET 同址） */
    private String endpointUrl;

    /** 传输方式（存枚举 name）：STREAMABLE_HTTP / HTTP_SSE */
    private String transport;

    /** initialize 时上报的协议版本（协商失败时作为兜底） */
    private String protocolVersion;

    /** 认证方式（存枚举 name）：NONE / HEADER */
    private String authType;

    /** 认证头名称（如 X-Api-Key / Authorization） */
    private String authHeaderName;

    /** 认证头取值（AES-256-GCM 密文，严禁明文落库/入日志） */
    private String authHeaderValue;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;

    /** 上次同步工具清单的时间 */
    private LocalDateTime lastSyncTime;

    /** 上次同步结果（存枚举 name）：SUCCESS / FAILED */
    private String lastSyncStatus;

    /** 上次同步失败的描述（成功时清空） */
    private String lastSyncError;
}
