package com.hify.mcp.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 更新 MCP 服务器入参（全量更新语义，未提交的字段按默认值处理，见 code-organization）。
 */
@Data
public class McpServerUpdateRequest {

    /** 服务器名称（全局唯一） */
    @NotBlank(message = "名称不能为空")
    @Size(max = 64, message = "名称最长 64 字符")
    private String name;

    /** 用途说明 */
    @Size(max = 512, message = "说明最长 512 字符")
    private String description;

    /** MCP 端点地址 */
    @NotBlank(message = "端点地址不能为空")
    @Size(max = 512, message = "端点地址最长 512 字符")
    private String endpointUrl;

    /** 传输方式：留空默认 STREAMABLE_HTTP */
    private String transport;

    /** 协议版本：留空默认 2025-06-18 */
    @Size(max = 32, message = "协议版本最长 32 字符")
    private String protocolVersion;

    /** 认证方式：留空默认 NONE */
    private String authType;

    /** 认证头名称 */
    @Size(max = 128, message = "认证头名称最长 128 字符")
    private String authHeaderName;

    /**
     * 认证头取值：<b>留空 = 不修改</b>（沿用原密文），传值则重新加密落库。
     *
     * <p>这是不得已的约定：出参从不回传该值，所以编辑表单里这个框永远是空的，
     * 若把「空」当成「清空」会导致每次改名都把认证信息抹掉。要停用认证请把 authType 改成 NONE。</p>
     */
    @Size(max = 1024, message = "认证头取值最长 1024 字符")
    private String authHeaderValue;

    /** 状态（存枚举 name）：留空默认 ENABLED */
    private String status;
}
