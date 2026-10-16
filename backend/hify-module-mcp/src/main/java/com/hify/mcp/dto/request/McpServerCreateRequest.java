package com.hify.mcp.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建 MCP 服务器入参。
 */
@Data
public class McpServerCreateRequest {

    /** 服务器名称（全局唯一） */
    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最长 64 字符")
    private String name;

    /** 用途说明 */
    @Size(max = 512, message = "说明最长 512 字符")
    private String description;

    /** MCP 端点地址，如 http://10.0.0.8:8000/mcp */
    @NotBlank(message = "端点地址不能为空")
    @Size(max = 512, message = "端点地址最长 512 字符")
    private String endpointUrl;

    /** 传输方式（存枚举 name）：留空默认 STREAMABLE_HTTP */
    private String transport;

    /** initialize 时上报的协议版本：留空默认 2025-06-18 */
    @Size(max = 32, message = "协议版本最长 32 字符")
    private String protocolVersion;

    /** 认证方式（存枚举 name）：留空默认 NONE */
    private String authType;

    /** 认证头名称，authType=HEADER 时必填（如 X-Api-Key / Authorization） */
    @Size(max = 128, message = "认证头名称最长 128 字符")
    private String authHeaderName;

    /** 认证头取值：服务端 AES-256-GCM 加密落库，此后任何接口只回 hasAuth 布尔 */
    @Size(max = 1024, message = "认证头取值最长 1024 字符")
    private String authHeaderValue;

    /** 状态（存枚举 name）：留空默认 ENABLED */
    private String status;
}
