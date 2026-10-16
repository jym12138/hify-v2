package com.hify.mcp.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 「测试连接」入参：支持两种用法。
 *
 * <ul>
 *   <li><b>新建时试连</b>：只填 endpointUrl / transport / auth*，不落库直接探。</li>
 *   <li><b>编辑时试连</b>：带上 {@code id}，且 {@code authHeaderValue} 留空 ——
 *       此时取该服务器已存的认证值。因为出参从不回传认证值，编辑表单里这个框是空的，
 *       若不复用已存值，编辑态下「测试连接」会必然失败（认证头没带上），是个很坑的假阴性。</li>
 * </ul>
 */
@Data
public class McpServerTestRequest {

    /** 已存在的服务器 id；为空表示这是一次未保存配置的试连 */
    private Long id;

    /** MCP 端点地址 */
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

    /** 认证头取值：留空且带了 id 时，复用该服务器已存的认证值 */
    @Size(max = 1024, message = "认证头取值最长 1024 字符")
    private String authHeaderValue;
}
